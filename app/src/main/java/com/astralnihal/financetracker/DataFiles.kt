package com.astralnihal.financetracker

import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.time.Instant
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class LedgerChanged : IllegalStateException()

@Serializable
data class LedgerData(
    val accounts: List<Account>,
    val categories: List<Category>,
    val entries: List<Entry>,
    val settings: SmsSettings?,
    val pending: List<SmsDraft>,
    val seen: List<SeenSms>
) {
    fun validate() {
        require(accounts.size == 2 && accounts.map { it.id }.toSet() == Wallet.entries.toSet())
        val start = accounts.first().openingAt
        require(Instant.ofEpochMilli(start).atZone(india).toLocalDate().startMillis() == start)
        require(start <= today().startMillis())
        require(accounts.all { it.openingAt == start && it.openingBalancePaise >= 0 })
        val names = categories.associateBy { it.id }
        require(names.size == categories.size && categories.all { it.name.isNotBlank() && it.id.isNotBlank() })
        Kind.entries.forEach { kind ->
            require(names["transfer_$kind"]?.let { it.type == kind && it.excludeFromTotals } == true)
            require(categories.any { it.type == kind && !it.excludeFromTotals })
        }
        require(entries.distinctBy { it.id }.size == entries.size)
        val refs = entries.mapNotNull { it.upiRef }
        require(refs.distinct().size == refs.size)
        entries.forEach { e ->
            require(e.id in 1 until Long.MAX_VALUE && e.timestamp >= start)
            require(e.source != Source.SMS || e.accountId == Wallet.BANK)
            if (e.categoryId != null) {
                val c = names.getValue(e.categoryId)
                require(c.type == e.type && c.excludeFromTotals == (e.transferKey != null))
            }
        }
        entries.filter { it.transferKey != null }.groupBy { it.transferKey }.forEach { (key, pair) ->
            require(!key.isNullOrBlank() && pair.size == 2)
            val (a, b) = pair
            require(a.accountId != b.accountId && a.type != b.type && a.amountPaise == b.amountPaise)
            require(a.timestamp == b.timestamp && pair.all {
                it.categoryId == "transfer_${it.type}" && !it.needsReview && it.source == Source.MANUAL
            })
        }
        val keys = seen.map { it.token }.toSet()
        require(keys.size == seen.size && pending.distinctBy { it.token }.size == pending.size)
        val used = refs.toSet()
        pending.forEach {
            require(it.token in keys && it.timestamp >= start && it.token !in used)
            require(it.ref == null || (it.ref == it.token && it.ref.matches(Regex("[0-9]{12}"))))
            require(it.amount == null || it.amount > 0)
        }
    }
}

enum class ExportRange { MONTH, YEAR, ALL }

private fun csvField(raw: String): String {
    val first = raw.dropWhile { it.isWhitespace() || it.isISOControl() || it == '\uFEFF' }.firstOrNull()
    val text = if (first != null && first in "=+-@") "'$raw" else raw
    return "\"" + text.replace("\"", "\"\"") + "\""
}

fun LedgerData.writeCsv(output: OutputStream, range: ExportRange, period: YearMonth): Int {
    val names = categories.associate { it.id to it.name }
    val clock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    var count = 0
    val writer = output.bufferedWriter(Charsets.UTF_8)
    // Excel uses the Windows code page on direct open unless UTF-8 is signalled.
    writer.write("\uFEFF")
    writer.write("date,time,type,amount,account,category,payee,note,source,upi_ref\r\n")
    for (e in entries) {
        if (e.needsReview) continue
        val time = Instant.ofEpochMilli(e.timestamp).atZone(india)
        if (range == ExportRange.MONTH && YearMonth.from(time) != period) continue
        if (range == ExportRange.YEAR && time.year != period.year) continue
        val row = listOf(time.toLocalDate().toString(), time.format(clock), e.type.name.lowercase(),
            rupees(e.amountPaise), e.accountId.label, names.getValue(requireNotNull(e.categoryId)),
            e.payee.orEmpty(), e.note.orEmpty(), e.source.name.lowercase(), e.upiRef.orEmpty())
        writer.write(row.joinToString(",", transform = ::csvField))
        writer.write("\r\n")
        count++
    }
    writer.flush()
    return count
}

@Serializable
data class Backup(val createdAt: Long, val data: LedgerData)

// Format 1: magic/version, 16-byte salt, 12-byte nonce, authenticated JSON and GCM tag.
object BackupFile {
    private val magic = "PFTB01".toByteArray()
    private const val LIMIT = 16 * 1024 * 1024
    private val random = SecureRandom()
    private val json = Json { encodeDefaults = true }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        val bytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(magic)
            }
        } finally { bytes.fill(0) }
    }

    fun encode(data: LedgerData, password: CharArray): ByteArray {
        require(password.size >= 12)
        data.validate()
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val plain = json.encodeToString(Backup(System.currentTimeMillis(), data)).encodeToByteArray()
        try {
            require(plain.size + magic.size + 44 <= LIMIT)
            return magic + salt + nonce + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce).doFinal(plain)
        } finally { plain.fill(0) }
    }

    fun decode(input: InputStream, password: CharArray): Backup {
        val file = java.io.DataInputStream(input.buffered())
        fun bytes(n: Int) = ByteArray(n).also { file.readFully(it) }
        require(bytes(magic.size).contentEquals(magic))
        val salt = bytes(16)
        val nonce = bytes(12)
        val encrypted = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = file.read(chunk)
            if (n == -1) break
            require(encrypted.size() + n + magic.size + 28 <= LIMIT)
            encrypted.write(chunk, 0, n)
        }
        require(encrypted.size() >= 16)
        val plain = cipher(Cipher.DECRYPT_MODE, password, salt, nonce).doFinal(encrypted.toByteArray())
        return try {
            json.decodeFromString<Backup>(plain.decodeToString(throwOnInvalidSequence = true))
                .also { it.data.validate() }
        } finally { plain.fill(0) }
    }
}

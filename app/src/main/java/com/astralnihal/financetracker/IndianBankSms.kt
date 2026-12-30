package com.astralnihal.financetracker

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

sealed interface SmsResult {
    object Ignore : SmsResult
    data class Review(val reason: Reason, val type: Kind, val timestamp: Long,
                      val amount: Long?, val payee: String?, val ref: String?) : SmsResult
    enum class Reason { FORMAT, AMOUNT, DATE, REFERENCE, BALANCE }

    data class Payment(
        val type: Kind,
        val amountPaise: Long,
        val payee: String,
        val timestamp: Long,
        val upiRef: String,
        val availablePaise: Long
    ) : SmsResult
}

/** Parse a single assembled message. No inbox access, logging or database writes. */
class IndianBankSms(private val lastFour: String, private val openingAt: Long) {
    init {
        require(lastFour.matches(Regex("[0-9]{4}")))
    }

    fun parse(sender: String, body: String, receivedAt: Long): SmsResult {
        if (!senderId.matches(sender.trim())) return SmsResult.Ignore
        val text = body.trim().replace(spaces, " ")
        if (excluded.containsMatchIn(text)) return SmsResult.Ignore
        val type = when {
            text.startsWith("Sent Rs", true) -> Kind.EXPENSE
            text.startsWith("Your A/c", true) && text.contains("credited with Rs", true) -> Kind.INCOME
            else -> return SmsResult.Ignore
        }
        val pattern = if (type == Kind.EXPENSE) debit else credit
        if (accountSuffix.find(text)?.groupValues?.get(1) != lastFour) return SmsResult.Ignore
        var time = receivedAt
        var amount: Long? = null
        var payee: String? = null
        val referenceNumber = standaloneRef.findAll(text).singleOrNull()?.groupValues?.get(1)
        fun review(reason: SmsResult.Reason) =
            SmsResult.Review(reason, type, time, amount, payee, referenceNumber)
        val fields = pattern.matchEntire(text)?.groups ?: return review(SmsResult.Reason.FORMAT)
        if (fields["account"]!!.value != lastFour) return SmsResult.Ignore

        val arrival = Instant.ofEpochMilli(receivedAt).atZone(india)
        val date = try {
            LocalDate.parse(fields["date"]!!.value, bankDate)
        } catch (_: DateTimeParseException) {
            return review(SmsResult.Reason.DATE)
        }
        if (date > arrival.toLocalDate()) return review(SmsResult.Reason.DATE)
        // A delayed SMS can arrive after midnight, including across the opening date.
        time = date.atTime(arrival.toLocalTime()).atZone(india).toInstant().toEpochMilli()
        if (time < openingAt) return SmsResult.Ignore

        amount = money(fields["amount"]!!.value)?.takeIf { it > 0 }
            ?: return review(SmsResult.Reason.AMOUNT)
        val tail = fields["tail"]!!.value
        val parts = reference.split(tail)
        if (parts.size != 2) return review(SmsResult.Reason.REFERENCE)
        payee = parts.first().trim().removeSuffix(".").trim()
        if (payee.isEmpty()) return review(SmsResult.Reason.FORMAT)
        val ref = rrn.find(parts.last()) ?: return review(SmsResult.Reason.REFERENCE)
        val rest = parts.last().substring(ref.range.last + 1)
        val balance = available.matchEntire(rest)?.groupValues?.get(1)?.let(::money)
            ?: return review(SmsResult.Reason.BALANCE)
        return SmsResult.Payment(type, amount, payee, time, ref.groupValues[1], balance)
    }

    private fun money(value: String): Long? =
        if (number.matches(value)) paise(value.replace(",", "")) else null

    companion object {
        private val accountSuffix = Regex("""A/c \*([0-9]{4})\b""", RegexOption.IGNORE_CASE)
        private val standaloneRef = Regex("""\bRRN +([0-9]{12})\b""", RegexOption.IGNORE_CASE)
        fun accepts(sender: String) = senderId.matches(sender.trim())
        val bankDate = DateTimeFormatter.ofPattern("dd-MM-uu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
        val spaces = Regex("""\s+""")
        val senderId = Regex("[A-Z]{2}-INDBNK-[A-Z]", RegexOption.IGNORE_CASE)
        val excluded = Regex(
            """\b(?:otp|one.time password|offers?|failed|failure|declined|unsuccessful|pending|cancelled|not (?:credited|debited|processed))\b""",
            RegexOption.IGNORE_CASE
        )
        val debit = Regex(
            """Sent Rs\. *(?<amount>\S+) from A/c \*(?<account>[0-9]{4}) on (?<date>\S+) to (?<tail>.+)""",
            RegexOption.IGNORE_CASE
        )
        val credit = Regex(
            """Your A/c \*(?<account>[0-9]{4}) is credited with Rs\. *(?<amount>\S+) on (?<date>\S+) by (?<tail>.+)""",
            RegexOption.IGNORE_CASE
        )
        val reference = Regex("""\bRRN\b""", RegexOption.IGNORE_CASE)
        val rrn = Regex("""^ *([0-9]{12}) *\. *""")
        val available = Regex(
            """(?:Avl Bal|Available balance is) Rs\. *([0-9,.]+?)(?:\.? *Not you\? *SMS BLOCK to [0-9]+)?\.?(?: *- *[a-z ]+)?""",
            RegexOption.IGNORE_CASE
        )
        val number = Regex("""(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{2})*,[0-9]{3}|[0-9]{1,3}(?:,[0-9]{3})+)(?:\.[0-9]{1,2})?""")
    }
}

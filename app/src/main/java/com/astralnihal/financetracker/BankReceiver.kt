package com.astralnihal.financetracker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import android.util.Log
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable

@Serializable
@Entity
data class SmsSettings(val suffix: String, val enabled: Boolean, @PrimaryKey val id: Int = 1) {
    init { require(suffix.matches(Regex("[0-9]{4}")) && id == 1) }
}

@Serializable
@Entity
data class SeenSms(@PrimaryKey val token: String)

@Serializable
@Entity
data class SmsDraft(
    @PrimaryKey val token: String,
    val type: Kind,
    val timestamp: Long,
    val amount: Long?,
    val payee: String?,
    val ref: String?,
    val balance: Long?,
    val reason: SmsResult.Reason?
) {
    companion object {
        fun from(result: SmsResult, body: String): SmsDraft? = when (result) {
            SmsResult.Ignore -> null
            is SmsResult.Payment -> SmsDraft(result.upiRef, result.type, result.timestamp,
                result.amountPaise, result.payee, result.upiRef, result.availablePaise, null)
            is SmsResult.Review -> SmsDraft(result.ref ?: fingerprint(body), result.type,
                result.timestamp, result.amount, result.payee, result.ref, null, result.reason)
        }

        private fun fingerprint(body: String): String {
            val normalized = body.trim().replace(Regex("""\s+"""), " ")
            return MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }
}

class BankReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.SMS_RECEIVED_ACTION) return
        val receivedAt = System.currentTimeMillis()
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val ledger = FinanceDb.open(context).ledger()
                val settings = ledger.currentSettings()?.takeIf { it.enabled } ?: return@launch
                val parts = Sms.Intents.getMessagesFromIntent(intent)
                val sender = parts.firstOrNull()?.originatingAddress ?: return@launch
                if (!IndianBankSms.accepts(sender) || parts.any { it.originatingAddress != sender }) return@launch
                val body = parts.joinToString("") { it.messageBody.orEmpty() }
                ledger.receive(sender, body, receivedAt, settings)
            } catch (_: Exception) {
                Log.w("BankReceiver", "SMS import failed. Retry using the inbox scan.")
            } finally {
                pending.finish()
            }
        }
    }
}

// Only called after a separate explicit inbox scan request.
suspend fun scanBankInbox(context: Context, ledger: Ledger, settings: SmsSettings, start: Long) =
    withContext(Dispatchers.IO) {
        val cursor = context.contentResolver.query(
            Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.DATE, Sms.BODY),
            "date >= ? AND address LIKE ?", arrayOf(start.toString(), "__-INDBNK-_"), "date ASC"
        ) ?: error("Inbox unavailable")
        cursor.use { importBankRows(it, ledger, settings) }
    }

internal suspend fun importBankRows(cursor: android.database.Cursor, ledger: Ledger, settings: SmsSettings): Int {
    var count = 0
    while (cursor.moveToNext()) {
        currentCoroutineContext().ensureActive()
        val sender = cursor.getString(0) ?: continue
        if (!IndianBankSms.accepts(sender)) continue
        if (ledger.receive(sender, cursor.getString(2) ?: continue, cursor.getLong(1), settings)) count++
    }
    return count
}

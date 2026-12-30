package com.astralnihal.financetracker

import com.astralnihal.financetracker.SmsResult.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class IndianBankSmsTest {
    private val parser = IndianBankSms("1234", LocalDate.of(2026, 12, 30).startMillis())
    private val arrival = LocalDate.of(2026, 12, 30).atTime(21, 15, 43).atZone(india).toInstant().toEpochMilli()
    private val credit = "Your A/c *1234 is credited with Rs.200.00 on 30-12-26 by Mrs Sender. RRN 123456789012. Available balance is Rs. 1017.96 - Bank"
    private val debit = "Sent Rs.200.00 from A/c *1234 on 30-12-26 to Ms recipient D.RRN 012345678901.Avl Bal Rs.815.96.Not you?SMS BLOCK to 1234567890-Bank"

    private fun parse(body: String, sender: String = "AD-INDBNK-S") = parser.parse(sender, body, arrival)

    @Test fun receivedSample() {
        assertEquals(Payment(Kind.INCOME, 20000, "Mrs Sender", arrival, "123456789012", 101796), parse(credit))
    }

    @Test fun sentSamplePreservesLeadingZero() {
        assertEquals(Payment(Kind.EXPENSE, 20000, "Ms recipient D", arrival, "012345678901", 81596),
            parse(debit, "VM-INDBNK-T"))
    }

    @Test fun senderAndAccountMustMatch() {
        for (id in listOf("INDBNK", "XX-INDBNK-ZZ", "123456", "AD-OTHERX-S", "FAKE-INDBNK-X")) {
            assertEquals(Ignore, parse(credit, id))
        }
        assertEquals(Ignore, parse(debit.replace("*1234", "*1235")))
        assertTrue(parse(credit, "jd-indbnk-p") is Payment)
    }

    @Test fun malformedOrMissingReferencesNeedReview() {
        for (replacement in listOf("", "RRN 12345678901", "RRN 1234567890123", "RRN 12345678901X",
            "RRN 123456789012. RRN 999999999999")) {
            assertEquals(Reason.REFERENCE, (parse(credit.replace("RRN 123456789012", replacement)) as Review).reason)
        }
    }

    @Test fun rejectsUnrelatedAndUnsuccessfulMessages() {
        for (text in listOf("Your OTP is 123456", "Special offer", "Your balance is Rs.99",
            "$debit Payment failed", "$credit Payment pending", "$debit Declined", "$credit OTP 456789")) {
            assertEquals(Ignore, parse(text))
        }
    }

    @Test fun handlesWhitespaceAndIndianGrouping() {
        val text = credit.replace("Rs.200.00", "Rs. 1,23,456.78")
            .replace("1017.96", "2,34,567.89").replace(". RRN", ".\nRRN")
        val payment = parse(text) as Payment
        assertEquals(12345678L, payment.amountPaise)
        assertEquals(23456789L, payment.availablePaise)
        assertEquals(1L, (parse(debit.replace("200.00", "0.01")) as Payment).amountPaise)
    }

    @Test fun invalidMoneyNeedsReview() {
        for (amount in listOf("0", "1,2", "-1", "1.001", "9".repeat(24))) {
            assertEquals(Reason.AMOUNT, (parse(debit.replace("200.00", amount)) as Review).reason)
        }
        assertEquals(Reason.BALANCE, (parse(credit.replace("1017.96", "1.234")) as Review).reason)
        assertEquals(Reason.BALANCE, (parse(debit.substringBefore("Avl Bal")) as Review).reason)
    }

    @Test fun invalidAndFutureDatesNeedReview() {
        for (date in listOf("31-02-26", "31-12-26", "30-13-26", "30/12/26")) {
            assertEquals(Reason.DATE, (parse(credit.replace("30-12-26", date)) as Review).reason)
        }
    }

    @Test fun delayedSmsUsesBankDateAndArrivalClockInIndia() {
        val jan1 = LocalDate.of(2027, 1, 1).startMillis()
        val tracking = IndianBankSms("1234", jan1)
        val yesterday = debit.replace("30-12-26", "31-12-26")
        val now = jan1 + 60_000
        val sender = "XX-INDBNK-X"
        assertEquals(Ignore, tracking.parse(sender, yesterday, now))
        assertEquals(now, (tracking.parse(sender, debit.replace("30-12-26", "01-01-27"), now) as Payment).timestamp)
        assertEquals(now - 86_400_000, (parser.parse(sender, yesterday, now) as Payment).timestamp)
    }
}

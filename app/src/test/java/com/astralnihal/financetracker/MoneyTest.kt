package com.astralnihal.financetracker

import org.junit.Assert.*
import org.junit.Test

class MoneyTest {
    @Test fun exactAmounts() {
        assertEquals(0L, paise("0"))
        assertEquals(1L, paise("0.01"))
        assertEquals(101796L, paise("1017.96"))
        assertEquals(120L, paise("1.2"))
        assertEquals("200.00", rupees(20000))
        assertEquals(Long.MAX_VALUE, paise(rupees(Long.MAX_VALUE)))
    }

    @Test fun rejectsInvalidInput() {
        for (value in listOf("", "-1", "1.234", "1e6", "1,2", "92233720368547758.08")) {
            assertNull(value, paise(value))
        }
    }
}

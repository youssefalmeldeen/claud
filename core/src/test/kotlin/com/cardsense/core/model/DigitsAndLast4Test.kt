package com.cardsense.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DigitsAndLast4Test {

    @Test fun `arabic-indic and persian digits become ascii`() {
        assertEquals("0123456789", Digits.toAscii("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("0123456789", Digits.toAscii("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("EGP 1,250.75", Digits.toAscii("EGP ١٬٢٥٠٫٧٥"))
    }

    @Test fun `amount input is normalized`() {
        assertEquals("20000", Digits.normalizeAmountInput("20,000"))
        assertEquals("20000", Digits.normalizeAmountInput("٢٠٬٠٠٠"))
        assertEquals("1500.5", Digits.normalizeAmountInput(" 1500.5 "))
        assertNull(Digits.normalizeAmountInput("abc"))
        assertNull(Digits.normalizeAmountInput("-100"))
        assertNull(Digits.normalizeAmountInput(""))
    }

    @Test fun `last4 accepts exactly four digits`() {
        assertEquals("1234", Last4("1234").value)
        assertEquals("1234", Last4.parseOrNull("١٢٣٤")?.value)
    }

    @Test fun `last4 rejects full card numbers and junk`() {
        assertThrows(IllegalArgumentException::class.java) { Last4("4111111111111111") }
        assertNull(Last4.parseOrNull("12345"))
        assertNull(Last4.parseOrNull("12a4"))
        assertNull(Last4.parseOrNull("123"))
    }
}

class MerchantsKeyTest {
    @org.junit.Test fun `keys ignore case, punctuation and Arabic letter forms`() {
        org.junit.Assert.assertEquals("amazon eg", com.cardsense.core.parse.Merchants.key(" AMAZON.EG  "))
        org.junit.Assert.assertEquals(
            com.cardsense.core.parse.Merchants.key("أسواق"),
            com.cardsense.core.parse.Merchants.key("اسواق"),
        )
    }
}

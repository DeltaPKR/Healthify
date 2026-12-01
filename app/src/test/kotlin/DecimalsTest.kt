package com.healthify.app.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecimalsTest {

    @Test fun commaAndDotBothWork() {
        assertEquals("7.5", Decimals.clean("7,5", 6))
        assertEquals("7.5", Decimals.clean("7.5", 6))
        assertEquals(7.5f, Decimals.parse("7,5")!!, 0.0001f)
        assertEquals(8f, Decimals.parse("8,")!!, 0.0001f)
    }

    /** The old filter dropped the comma: "8,0" became "80" and was saved as 14 hours. */
    @Test fun commaIsNeverDropped() {
        assertEquals("8.0", Decimals.clean("8,0", 4))
        assertEquals(8f, Decimals.parse("8,0")!!, 0.0001f)
    }

    @Test fun onlyOneSeparatorAndOnlyDigits() {
        assertEquals("1.25", Decimals.clean("1,2.5", 6))
        assertEquals("12", Decimals.clean("a1b2", 6))
        assertEquals("70", Decimals.clean("70 kg", 6))
        assertEquals("", Decimals.clean("", 6))
    }

    @Test fun lengthIsCapped() {
        assertEquals("123.4", Decimals.clean("123.456", 5))
        assertEquals("12345", Decimals.digits("1234567", 5))
    }

    @Test fun digitsIgnoreSeparators() {
        assertEquals("12345", Decimals.digits("12,345", 6))
        assertEquals("10000", Decimals.digits("10.000", 6))
    }

    @Test fun otherDigitSystemsCount() {
        assertEquals("7.5", Decimals.clean("٧٫٥", 6))
    }

    @Test fun nothingToParse() {
        assertNull(Decimals.parse(""))
        assertNull(Decimals.parse(","))
        assertNull(Decimals.parse("abc"))
    }
}

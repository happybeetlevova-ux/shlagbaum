package ru.vladimir.shlagbaum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DialNumberTest {
    @Test
    fun keepsExistingPhoneNumberFormats() {
        assertEquals("+12025550138", DialNumber.normalize("+1 (202) 555-0138"))
        assertEquals("2025550138", DialNumber.normalize("202\u00A0555\u202F0138"))
        assertEquals("123", DialNumber.normalize("123"))
    }

    @Test
    fun rejectsServiceCodesPostDialCommandsAndAmbiguousInput() {
        for (invalid in listOf("", "12", "*123#", "2025550138,12", "2025550138;12",
            "2025550138\n", "2025550138%23", "tel:12345", "12+345", "++12345", "١٢٣",
            "1".repeat(21), "1 2 " + " ".repeat(64) + "3")) {
            assertNull(invalid, DialNumber.normalize(invalid))
        }
    }
}

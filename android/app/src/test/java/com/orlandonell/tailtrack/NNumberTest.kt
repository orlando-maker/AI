package com.orlandonell.tailtrack

import com.orlandonell.tailtrack.domain.NNumber
import org.junit.Assert.*
import org.junit.Test

class NNumberTest {
    /** FAA sequential allocation, including the documented block anchors (N1 = A00001, N99999 = ADF7C7). */
    @Test fun knownMappings() {
        val expected = mapOf("N1" to "a00001", "N1A" to "a00002", "N1AA" to "a00003", "N12" to "a05158", "N123" to "a05ed6",
            "N1234" to "a061bb", "N12345" to "a061d9", "N1234C" to "a061be", "N152TT" to "a0d358", "N5AB" to "a63540",
            "N747" to "aa0c8a", "N800BW" to "aae20b", "N99999" to "adf7c7")
        for ((tail, hex) in expected) {
            assertEquals("wrong hex for $tail", hex, NNumber.icaoHex(tail))
            assertEquals("wrong tail for $hex", tail, NNumber.tailNumber(hex))
        }
    }

    @Test fun normalization() {
        assertEquals("a061be", NNumber.icaoHex("n1234c"))
        assertEquals("a061be", NNumber.icaoHex(" 1234C "))
        assertEquals("N12", NNumber.normalize("n12"))
        assertEquals("N1234C", NNumber.normalize("1234C"))
    }

    @Test fun nonUsRegistrationsPassThrough() {
        assertEquals("G-ABCD", NNumber.normalize("G-ABCD"))
        assertEquals("D-EABC", NNumber.normalize("d-eabc"))
        assertEquals("VH-XYZ", NNumber.normalize("VH-XYZ"))
        assertNull(NNumber.icaoHex("G-ABCD"))
        assertFalse(NNumber.isValid("G-ABCD"))
    }

    @Test fun invalidInputs() {
        assertNull(NNumber.icaoHex("")); assertNull(NNumber.icaoHex("N"))
        assertNull(NNumber.icaoHex("N0123"))   // leading 0 not allowed
        assertNull(NNumber.icaoHex("NI23"))    // I not allowed
        assertNull(NNumber.icaoHex("N12O4"))   // O not allowed
    }
}

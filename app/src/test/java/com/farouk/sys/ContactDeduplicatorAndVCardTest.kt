package com.farouk.sys

import com.farouk.sys.modules.contacts.ContactDeduplicator
import com.farouk.sys.modules.contacts.ContactRecord
import com.farouk.sys.modules.contacts.EmailEntry
import com.farouk.sys.modules.contacts.PhoneEntry
import com.farouk.sys.modules.contacts.VCardCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactDeduplicatorAndVCardTest {

    @Test
    fun `vcard encode and decode preserves fields`() {
        val original = ContactRecord(
            sourceId = "1",
            lookupKey = "k1",
            displayName = "Farouk Sadi",
            givenName = "Farouk",
            familyName = "Sadi",
            phones = listOf(PhoneEntry("+33 6 12 34 56 78", 2)),
            emails = listOf(EmailEntry("farouk@example.com", 1)),
            organization = "SysLab",
            note = "Test; note, with escapes"
        )
        val vcf = VCardCodec.encodeAll(listOf(original))
        val decoded = VCardCodec.decodeAll(vcf)
        assertEquals(1, decoded.size)
        assertEquals("Farouk Sadi", decoded[0].displayName)
        assertEquals("+33 6 12 34 56 78", decoded[0].phones.first().number)
        assertEquals("farouk@example.com", decoded[0].emails.first().address)
        assertEquals("SysLab", decoded[0].organization)
        assertEquals("Test; note, with escapes", decoded[0].note)
    }

    @Test
    fun `deduplicator matches local and international phone formats`() {
        val existing = listOf(
            ContactRecord(
                sourceId = "1",
                lookupKey = "k1",
                displayName = "Alice",
                phones = listOf(PhoneEntry("+33 6 98 76 54 32"))
            )
        )
        val index = ContactDeduplicator.buildIndex(existing)

        val sameLocal = ContactRecord(
            sourceId = "2",
            lookupKey = "k2",
            displayName = "Alice Mobile",
            phones = listOf(PhoneEntry("0698765432"))
        )
        val distinct = ContactRecord(
            sourceId = "3",
            lookupKey = "k3",
            displayName = "Bob",
            phones = listOf(PhoneEntry("0611223344"))
        )

        assertTrue(ContactDeduplicator.isDuplicate(sameLocal, index))
        assertFalse(ContactDeduplicator.isDuplicate(distinct, index))
    }
}

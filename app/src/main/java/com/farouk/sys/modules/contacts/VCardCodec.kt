package com.farouk.sys.modules.contacts

object VCardCodec {

    fun encodeAll(contacts: List<ContactRecord>): String = buildString {
        for (c in contacts) {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            appendLine("FN:${escape(c.displayName)}")
            val family = escape(c.familyName.orEmpty())
            val given = escape(c.givenName.orEmpty())
            appendLine("N:$family;$given;;;")
            for (phone in c.phones) {
                appendLine("TEL;TYPE=${phoneTypeLabel(phone.type)}:${phone.number}")
            }
            for (email in c.emails) {
                appendLine("EMAIL;TYPE=${emailTypeLabel(email.type)}:${email.address}")
            }
            for (addr in c.addresses) {
                appendLine("ADR;TYPE=HOME:;;${escape(addr.formatted)};;;;")
            }
            if (!c.organization.isNullOrBlank()) {
                appendLine("ORG:${escape(c.organization)}")
            }
            if (!c.jobTitle.isNullOrBlank()) {
                appendLine("TITLE:${escape(c.jobTitle)}")
            }
            if (!c.note.isNullOrBlank()) {
                appendLine("NOTE:${escape(c.note)}")
            }
            if (!c.photoBase64.isNullOrBlank()) {
                appendLine("PHOTO;ENCODING=b;TYPE=JPEG:${c.photoBase64}")
            }
            appendLine("END:VCARD")
        }
    }

    fun decodeAll(vcardText: String): List<ContactRecord> {
        val unfolded = vcardText.replace("\r\n ", "").replace("\n ", "")
        val result = mutableListOf<ContactRecord>()
        var inCard = false
        var fn = ""
        var given: String? = null
        var family: String? = null
        val phones = mutableListOf<PhoneEntry>()
        val emails = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<AddressEntry>()
        var org: String? = null
        var title: String? = null
        var note: String? = null
        var photo: String? = null

        for (rawLine in unfolded.lines()) {
            val line = rawLine.trim()
            when {
                line.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    inCard = true
                    fn = ""
                    given = null
                    family = null
                    phones.clear()
                    emails.clear()
                    addresses.clear()
                    org = null
                    title = null
                    note = null
                    photo = null
                }
                line.equals("END:VCARD", ignoreCase = true) -> {
                    if (inCard) {
                        val name = fn.ifBlank { listOfNotNull(given, family).joinToString(" ").ifBlank { "Contact" } }
                        result += ContactRecord(
                            sourceId = "vcf_${result.size}",
                            lookupKey = "vcf_${result.size}",
                            displayName = name,
                            givenName = given,
                            familyName = family,
                            phones = phones.toList(),
                            emails = emails.toList(),
                            addresses = addresses.toList(),
                            organization = org,
                            jobTitle = title,
                            note = note,
                            photoBase64 = photo
                        )
                    }
                    inCard = false
                }
                inCard -> {
                    val colonIdx = line.indexOf(':')
                    if (colonIdx <= 0) continue
                    val prop = line.substring(0, colonIdx).uppercase()
                    val value = unescape(line.substring(colonIdx + 1))
                    when {
                        prop.startsWith("FN") -> fn = value
                        prop.startsWith("N") && !prop.startsWith("NOTE") -> {
                            val parts = value.split(';')
                            family = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
                            given = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                        }
                        prop.startsWith("TEL") -> if (value.isNotBlank()) phones += PhoneEntry(value)
                        prop.startsWith("EMAIL") -> if (value.isNotBlank()) emails += EmailEntry(value)
                        prop.startsWith("ADR") -> {
                            val cleaned = value.split(';').filter { it.isNotBlank() }.joinToString(", ")
                            if (cleaned.isNotBlank()) addresses += AddressEntry(cleaned)
                        }
                        prop.startsWith("ORG") -> org = value.takeIf { it.isNotBlank() }
                        prop.startsWith("TITLE") -> title = value.takeIf { it.isNotBlank() }
                        prop.startsWith("NOTE") -> note = value.takeIf { it.isNotBlank() }
                        prop.startsWith("PHOTO") -> photo = value.takeIf { it.isNotBlank() }
                    }
                }
            }
        }
        return result
    }

    private fun escape(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")

    private fun unescape(text: String): String =
        text.replace("\\n", "\n")
            .replace("\\;", ";")
            .replace("\\,", ",")
            .replace("\\\\", "\\")

    private fun phoneTypeLabel(type: Int): String = when (type) {
        1 -> "HOME"
        3 -> "WORK"
        else -> "CELL"
    }

    private fun emailTypeLabel(type: Int): String = when (type) {
        2 -> "WORK"
        else -> "HOME"
    }
}

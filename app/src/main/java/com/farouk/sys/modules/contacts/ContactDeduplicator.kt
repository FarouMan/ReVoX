package com.farouk.sys.modules.contacts

object ContactDeduplicator {

    data class ExistingContactIndex(
        val normalizedPhones: Set<String>,
        val normalizedEmails: Set<String>,
        val normalizedNames: Set<String>
    )

    fun buildIndex(existing: List<ContactRecord>): ExistingContactIndex {
        val phones = mutableSetOf<String>()
        val emails = mutableSetOf<String>()
        val names = mutableSetOf<String>()
        for (c in existing) {
            c.phones.forEach { normalizePhone(it.number)?.let(phones::add) }
            c.emails.forEach { normalizeEmail(it.address)?.let(emails::add) }
            normalizeName(c.displayName)?.let(names::add)
        }
        return ExistingContactIndex(phones, emails, names)
    }

    fun isDuplicate(candidate: ContactRecord, index: ExistingContactIndex): Boolean {
        val phoneHit = candidate.phones.any { p ->
            normalizePhone(p.number)?.let { it in index.normalizedPhones } == true
        }
        if (phoneHit) return true

        val emailHit = candidate.emails.any { e ->
            normalizeEmail(e.address)?.let { it in index.normalizedEmails } == true
        }
        if (emailHit) return true

        if (candidate.phones.isEmpty() && candidate.emails.isEmpty()) {
            val nameHit = normalizeName(candidate.displayName)?.let { it in index.normalizedNames } == true
            if (nameHit) return true
        }
        return false
    }

    fun deduplicateList(records: List<ContactRecord>): List<ContactRecord> {
        val seenPhones = mutableSetOf<String>()
        val seenEmails = mutableSetOf<String>()
        val seenNames = mutableSetOf<String>()
        val out = mutableListOf<ContactRecord>()

        for (c in records) {
            val index = ExistingContactIndex(seenPhones, seenEmails, seenNames)
            if (!isDuplicate(c, index)) {
                out += c
                c.phones.forEach { normalizePhone(it.number)?.let(seenPhones::add) }
                c.emails.forEach { normalizeEmail(it.address)?.let(seenEmails::add) }
                normalizeName(c.displayName)?.let(seenNames::add)
            }
        }
        return out
    }

    fun normalizePhone(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        if (digits.length < 6) return null
        // Compare trailing 9 significant digits to unify local (06...) and E.164 (+336...) formats
        return if (digits.length > 9) digits.takeLast(9) else digits
    }

    fun normalizeEmail(raw: String): String? =
        raw.trim().lowercase().takeIf { it.contains("@") }

    fun normalizeName(raw: String): String? =
        raw.trim().lowercase().replace(Regex("\\s+"), " ").takeIf { it.isNotBlank() }
}

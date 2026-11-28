package com.farouk.sys.modules.contacts

import kotlinx.serialization.Serializable

@Serializable
data class PhoneEntry(
    val number: String,
    val type: Int = 2,
    val label: String? = null
)

@Serializable
data class EmailEntry(
    val address: String,
    val type: Int = 1,
    val label: String? = null
)

@Serializable
data class AddressEntry(
    val formatted: String,
    val type: Int = 1
)

@Serializable
data class ContactRecord(
    val sourceId: String,
    val lookupKey: String,
    val displayName: String,
    val givenName: String? = null,
    val familyName: String? = null,
    val phones: List<PhoneEntry> = emptyList(),
    val emails: List<EmailEntry> = emptyList(),
    val addresses: List<AddressEntry> = emptyList(),
    val organization: String? = null,
    val jobTitle: String? = null,
    val note: String? = null,
    val photoBase64: String? = null
)

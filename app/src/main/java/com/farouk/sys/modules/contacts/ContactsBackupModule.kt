package com.farouk.sys.modules.contacts

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.Context
import android.provider.ContactsContract
import android.util.Base64
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.contract.ExportContext
import com.farouk.sys.core.contract.RestoreContext
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleExportResult
import com.farouk.sys.core.model.ModuleProgress
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.local.db.RestoreCheckpointEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactsBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.CONTACTS

    override val requiredRuntimePermissions: List<String> = listOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS
    )

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val missing = privilegeDetector.hasPermissions(requiredRuntimePermissions)
        val rootCanAutoGrant = priv.effectiveMode == PrivilegeMode.ROOT_SU
        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = if (rootCanAutoGrant) emptyList() else missing,
            specialAccessMissing = emptyList(),
            canBackup = rootCanAutoGrant || Manifest.permission.READ_CONTACTS !in missing,
            canRestore = rootCanAutoGrant || Manifest.permission.WRITE_CONTACTS !in missing,
            rootEnhancements = listOf("Octroi automatique READ/WRITE_CONTACTS via `su` sans invite bloquante"),
            limitations = emptyList()
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = withContext(Dispatchers.IO) {
        val missing = privilegeDetector.hasPermissions(listOf(Manifest.permission.READ_CONTACTS))
        if (missing.isNotEmpty()) return@withContext 0L
        var count = 0
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            null,
            null,
            null
        )?.use { count = it.count }
        count * 2048L
    }

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }
        val records = queryAllContacts(context.appContext.contentResolver) { idx, total, name ->
            onProgress(ModuleProgress(type, idx, total, idx * 1024L, name))
        }

        context.writer.resetModuleChecksum()
        val jsonPath = "${type.folderName}/contacts.json"
        val vcfPath = "${type.folderName}/contacts.vcf"

        val jsonBytes = json.encodeToString(ListSerializer(ContactRecord.serializer()), records)
            .toByteArray(Charsets.UTF_8)
        val vcfBytes = VCardCodec.encodeAll(records).toByteArray(Charsets.UTF_8)

        val writtenJson = context.writer.writeEntry(jsonPath, jsonBytes)
        val writtenVcf = context.writer.writeEntry(vcfPath, vcfBytes)
        val checksum = context.writer.finishModuleChecksum()

        ModuleExportResult(
            moduleType = type,
            itemCount = records.size,
            totalBytes = writtenJson + writtenVcf,
            entryPaths = listOf(jsonPath, vcfPath),
            sha256Checksum = checksum,
            includesRootData = false
        )
    }

    override suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult = withContext(Dispatchers.IO) {
        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            rootShell.grantAllModulePermissions(context.appContext.packageName, requiredRuntimePermissions)
        }
        val decryptKey = context.manifest.encryption.let { enc ->
            if (enc.enabled && context.password != null) {
                cryptoManager.unlockSession(context.password, enc)
            } else null
        }

        val entry = context.manifest.modules.firstOrNull { it.type == type }
            ?: return@withContext ModuleRestoreResult(type, 0, 0, 0, listOf("Module absent de l'archive"))

        val contacts: List<ContactRecord> = when {
            entry.entryPaths.any { it.endsWith("contacts.json") } -> {
                val bytes = context.reader.readEntryBytes("${type.folderName}/contacts.json", decryptKey)
                json.decodeFromString(ListSerializer(ContactRecord.serializer()), bytes.decodeToString())
            }
            entry.entryPaths.any { it.endsWith("contacts.vcf") } -> {
                val bytes = context.reader.readEntryBytes("${type.folderName}/contacts.vcf", decryptKey)
                VCardCodec.decodeAll(bytes.decodeToString())
            }
            else -> emptyList()
        }

        val existing = queryAllContacts(context.appContext.contentResolver) { _, _, _ -> }
        val existingIndex = ContactDeduplicator.buildIndex(existing)

        var startIdx = 0
        if (context.resumeFromKey != null) {
            val found = contacts.indexOfFirst { it.sourceId == context.resumeFromKey }
            if (found >= 0) startIdx = found + 1
        }

        var restored = 0
        var skipped = 0
        var failed = 0

        for (i in startIdx until contacts.size) {
            if (context.isCancelled()) break
            val contact = contacts[i]
            onProgress(ModuleProgress(type, i + 1, contacts.size, 0L, contact.displayName))

            val duplicate = ContactDeduplicator.isDuplicate(contact, existingIndex)
            if (duplicate && context.strategy == RestoreConflictStrategy.SKIP_DUPLICATES) {
                skipped++
            } else {
                val ok = insertContact(context.appContext.contentResolver, contact)
                if (ok) restored++ else failed++
            }

            if ((i + 1) % 20 == 0 || i == contacts.lastIndex) {
                context.dao.upsertRestoreCheckpoint(
                    RestoreCheckpointEntity(
                        backupId = context.backupId,
                        moduleType = type,
                        lastProcessedKey = contact.sourceId,
                        processedCount = i + 1,
                        totalCount = contacts.size,
                        updatedAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }

        if (!context.isCancelled() && failed == 0) {
            context.dao.clearRestoreCheckpoint(context.backupId, type)
        }

        ModuleRestoreResult(
            moduleType = type,
            restoredCount = restored,
            skippedDuplicates = skipped,
            failedCount = failed
        )
    }

    private suspend fun queryAllContacts(
        resolver: ContentResolver,
        onItem: suspend (Int, Int, String) -> Unit
    ): List<ContactRecord> {
        val list = mutableListOf<ContactRecord>()
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
        )
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
            val keyCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.LOOKUP_KEY)
            val nameCol = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            val total = cursor.count
            var idx = 0
            while (cursor.moveToNext()) {
                idx++
                val contactId = cursor.getLong(idCol)
                val lookupKey = cursor.getString(keyCol) ?: contactId.toString()
                val displayName = cursor.getString(nameCol) ?: "Contact $contactId"
                onItem(idx, total, displayName)

                val phones = queryPhones(resolver, contactId)
                val emails = queryEmails(resolver, contactId)
                val addresses = queryAddresses(resolver, contactId)
                val (given, family) = queryStructuredName(resolver, contactId)
                val (org, title) = queryOrganization(resolver, contactId)
                val note = queryNote(resolver, contactId)
                val photo = queryPhotoBase64(resolver, contactId)

                list += ContactRecord(
                    sourceId = contactId.toString(),
                    lookupKey = lookupKey,
                    displayName = displayName,
                    givenName = given,
                    familyName = family,
                    phones = phones,
                    emails = emails,
                    addresses = addresses,
                    organization = org,
                    jobTitle = title,
                    note = note,
                    photoBase64 = photo
                )
            }
        }
        return list
    }

    private fun queryPhones(resolver: ContentResolver, contactId: Long): List<PhoneEntry> {
        val out = mutableListOf<PhoneEntry>()
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            ),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            null
        )?.use { c ->
            val numCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val typeCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
            val lblCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)
            while (c.moveToNext()) {
                val number = c.getString(numCol)?.trim() ?: continue
                out += PhoneEntry(number, c.getInt(typeCol), c.getString(lblCol))
            }
        }
        return out
    }

    private fun queryEmails(resolver: ContentResolver, contactId: Long): List<EmailEntry> {
        val out = mutableListOf<EmailEntry>()
        resolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Email.ADDRESS,
                ContactsContract.CommonDataKinds.Email.TYPE,
                ContactsContract.CommonDataKinds.Email.LABEL
            ),
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            null
        )?.use { c ->
            val addrCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS)
            val typeCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.TYPE)
            val lblCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.LABEL)
            while (c.moveToNext()) {
                val addr = c.getString(addrCol)?.trim() ?: continue
                out += EmailEntry(addr, c.getInt(typeCol), c.getString(lblCol))
            }
        }
        return out
    }

    private fun queryAddresses(resolver: ContentResolver, contactId: Long): List<AddressEntry> {
        val out = mutableListOf<AddressEntry>()
        resolver.query(
            ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS,
                ContactsContract.CommonDataKinds.StructuredPostal.TYPE
            ),
            "${ContactsContract.CommonDataKinds.StructuredPostal.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            null
        )?.use { c ->
            val addrCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS)
            val typeCol = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.StructuredPostal.TYPE)
            while (c.moveToNext()) {
                val formatted = c.getString(addrCol)?.trim() ?: continue
                out += AddressEntry(formatted, c.getInt(typeCol))
            }
        }
        return out
    }

    private fun queryStructuredName(resolver: ContentResolver, contactId: Long): Pair<String?, String?> {
        resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
                ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME
            ),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                return c.getString(0) to c.getString(1)
            }
        }
        return null to null
    }

    private fun queryOrganization(resolver: ContentResolver, contactId: Long): Pair<String?, String?> {
        resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Organization.COMPANY,
                ContactsContract.CommonDataKinds.Organization.TITLE
            ),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                return c.getString(0) to c.getString(1)
            }
        }
        return null to null
    }

    private fun queryNote(resolver: ContentResolver, contactId: Long): String? {
        resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Note.NOTE),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    private fun queryPhotoBase64(resolver: ContentResolver, contactId: Long): String? {
        resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Photo.PHOTO),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                val bytes = c.getBlob(0)
                if (bytes != null && bytes.isNotEmpty()) {
                    return Base64.encodeToString(bytes, Base64.NO_WRAP)
                }
            }
        }
        return null
    }

    private fun insertContact(resolver: ContentResolver, contact: ContactRecord): Boolean = runCatching {
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
            .build()

        ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
            .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.displayName)
            .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, contact.givenName)
            .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, contact.familyName)
            .build()

        for (phone in contact.phones) {
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.number)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phone.type)
                .build()
        }

        for (email in contact.emails) {
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.address)
                .withValue(ContactsContract.CommonDataKinds.Email.TYPE, email.type)
                .build()
        }

        if (!contact.organization.isNullOrBlank() || !contact.jobTitle.isNullOrBlank()) {
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, contact.organization)
                .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, contact.jobTitle)
                .build()
        }

        if (!contact.note.isNullOrBlank()) {
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Note.NOTE, contact.note)
                .build()
        }

        if (!contact.photoBase64.isNullOrBlank()) {
            val bytes = Base64.decode(contact.photoBase64, Base64.NO_WRAP)
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Photo.PHOTO, bytes)
                .build()
        }

        resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        true
    }.getOrDefault(false)
}

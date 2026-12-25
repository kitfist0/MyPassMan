package my.passman.data.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import my.passman.data.crypto.CryptoUtils
import my.passman.data.record.Record
import my.passman.data.record.RecordDao
import my.passman.data.tag.Tag
import my.passman.data.tag.TagDao
import my.passman.sync.VaultChangeTracker
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupManager @Inject constructor(
    private val recordDao: RecordDao,
    private val tagDao: TagDao,
    private val changeTracker: VaultChangeTracker,
) {
    /**
     * What a backup holds, in both the exported file and the cloud copy. [version] is the format it
     * was written in ([FORMAT_VERSION] at the time): an app finding a newer one stops rather than
     * misread it, or merge it and upload a copy without what it did not understand.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class BackupPayload(
        val records: List<Record>,
        val tags: List<Tag> = emptyList(),
        // Written even at its default value, so the field is always in the file. Backups made
        // before the field existed are version 1, which is why the default is 1 and not
        // FORMAT_VERSION.
        @EncodeDefault val version: Int = 1,
    )

    suspend fun exportPayload(): BackupPayload =
        BackupPayload(records = recordDao.getRecordsList(), tags = tagDao.getTagsList(), version = FORMAT_VERSION)

    // Key derivation (Argon2id) is deliberately slow, so keep it off the caller's thread.
    suspend fun encryptPayload(
        payload: BackupPayload,
        password: CharArray,
    ): ByteArray =
        withContext(Dispatchers.Default) {
            val json = Json.encodeToString(BackupPayload.serializer(), payload)
            CryptoUtils.encrypt(json.toByteArray(Charsets.UTF_8), password)
        }

    suspend fun decryptPayload(
        encryptedData: ByteArray,
        password: CharArray,
    ): BackupPayload =
        withContext(Dispatchers.Default) {
            val json = CryptoUtils.decrypt(encryptedData, password).toString(Charsets.UTF_8)
            // Read the version on its own first: a newer format may hold fields this app would
            // reject as unknown, and it should say why it cannot read the backup instead.
            val versionField = Json.parseToJsonElement(json).jsonObject["version"]
            val version = versionField?.jsonPrimitive?.intOrNull ?: 1
            if (version > FORMAT_VERSION) throw NewerBackupFormatException(version)
            Json.decodeFromString(BackupPayload.serializer(), json)
        }

    /** The whole vault as a backup file holds it: encrypted with [password]. */
    suspend fun exportDatabase(password: CharArray): ByteArray = encryptPayload(exportPayload(), password)

    suspend fun importDatabase(
        encryptedData: ByteArray,
        password: CharArray,
    ) {
        mergeVault(decryptPayload(encryptedData, password))
    }

    /** Merges [payload] into the vault as a local edit — see [mergeIntoVault]. */
    suspend fun mergeVault(payload: BackupPayload) {
        changeTracker.recordChange { mergeIntoVault(payload) }
    }

    /**
     * Merges a backup into the vault. Row ids only mean something on the device that made them, so
     * nothing is matched by id. A tag is matched by [Tag.uuid], then by name ([Tag.hasName]), and an
     * existing tag keeps its local name and color (tags carry no edit time to pick a winner by).
     * Records are matched by [Record.uuid], where the newer [Record.modified] wins, and point at
     * the local uuids of their tags.
     */
    private suspend fun mergeIntoVault(payload: BackupPayload) {
        val localTagUuids = mergeTags(payload.tags)
        payload.records.forEach { record ->
            val existing = recordDao.getRecordByUuid(record.uuid)
            if (existing != null && record.modified <= existing.modified) return@forEach
            recordDao.upsertRecord(
                record.copy(id = existing?.id ?: 0, tagUuid = record.tagUuid?.let(localTagUuids::get)),
            )
        }
    }

    /**
     * Adds the records of [payload] the vault does not have yet, by [Record.uuid], leaving those it
     * has as they are, however old: for imports whose uuids only stand for the record's content, and
     * whose times say nothing about edits made since. Returns how many records were added.
     */
    suspend fun addMissing(payload: BackupPayload): Int {
        var added = 0
        changeTracker.recordChange {
            val missing = payload.records.filter { recordDao.getRecordByUuid(it.uuid) == null }
            val localTagUuids = mergeTags(payload.tags.filter { tag -> missing.any { it.tagUuid == tag.uuid } })
            missing.forEach { record ->
                recordDao.upsertRecord(record.copy(id = 0, tagUuid = record.tagUuid?.let(localTagUuids::get)))
            }
            added = missing.size
        }
        return added
    }

    /**
     * Finds or adds a local tag for each of [tags], by uuid then by name, and returns the local uuid
     * each one's uuid stands for.
     */
    private suspend fun mergeTags(tags: List<Tag>): Map<String, String> {
        val localTags = tagDao.getTagsList().toMutableList()
        return tags.associate { tag ->
            val local =
                localTags.find { it.uuid == tag.uuid }
                    ?: localTags.find { it.hasName(tag.name) }
                    ?: tag.copy(id = tagDao.insertTag(tag.copy(id = 0))).also(localTags::add)
            tag.uuid to local.uuid
        }
    }

    /**
     * Replaces the whole vault with a synced copy. Unlike [importDatabase] nothing is merged, and the
     * vault takes [changedAt] from the copy rather than counting as a fresh local edit.
     * Throws, changing nothing, if the vault changed since [expectedChangedAt].
     */
    suspend fun replaceVault(
        payload: BackupPayload,
        changedAt: Long,
        expectedChangedAt: Long,
    ) {
        changeTracker.applySyncedChange(changedAt, expectedChangedAt) {
            recordDao.deleteAllRecords()
            tagDao.deleteAllTags()
            tagDao.upsertTags(payload.tags)
            recordDao.upsertRecords(payload.records)
        }
    }

    companion object {
        /**
         * The backup format this app writes, and the newest it reads. Raise it when a change to
         * [BackupPayload], [Record] or [Tag] would lose data in an app that reads the new format
         * as the old one: a new field, say. Fields the old format had keep their JSON names
         * (@SerialName, if the Kotlin name changes) and new ones get defaults, so that older
         * backups still read.
         */
        const val FORMAT_VERSION = 1
    }
}

/** The backup was written by a newer version of the app, in a format this one cannot read. */
class NewerBackupFormatException(
    val version: Int,
) : Exception("Backup format $version is newer than this app reads (${BackupManager.FORMAT_VERSION})")

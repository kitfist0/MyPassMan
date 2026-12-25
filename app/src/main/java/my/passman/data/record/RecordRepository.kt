package my.passman.data.record

import kotlinx.coroutines.flow.Flow
import my.passman.data.asResult
import my.passman.data.db.VaultChangeTracker
import my.passman.data.resultOf
import my.passman.data.tag.TagDao
import javax.inject.Inject
import javax.inject.Singleton

/** Database errors come back as a failed [Result] rather than being thrown. */
@Singleton
class RecordRepository @Inject constructor(
    private val recordDao: RecordDao,
    private val tagDao: TagDao,
    private val changeTracker: VaultChangeTracker,
) {
    fun hasRecords(): Flow<Result<Boolean>> = recordDao.hasRecords().asResult()

    fun getAllRecords(): Flow<Result<List<RecordWithTag>>> = recordDao.getAllRecords().asResult()

    suspend fun getRecordsList(): Result<List<Record>> = resultOf { recordDao.getRecordsList() }

    suspend fun getRecordById(id: Long): Result<Record?> = resultOf { recordDao.getRecordById(id) }

    /**
     * Saves [record], found by its uuid rather than its id. Sync may replace the whole vault while
     * the record is open for editing, renumbering rows or deleting the record or its tag, so the
     * record keeps whatever id it has now (a deleted one is added back), and a tag that no longer
     * exists is dropped rather than failing the foreign key.
     */
    suspend fun saveRecord(record: Record): Result<Unit> =
        resultOf {
            changeTracker.recordChange {
                val id = recordDao.getRecordByUuid(record.uuid)?.id ?: 0
                val tagUuid = record.tagUuid?.takeIf { tagDao.getTagByUuid(it) != null }
                recordDao.upsertRecord(record.copy(id = id, tagUuid = tagUuid))
            }
        }

    /** Deletes by uuid, since sync may have given the record's old id to another record. */
    suspend fun deleteRecord(uuid: String): Result<Unit> =
        resultOf {
            if (recordDao.getRecordByUuid(uuid) == null) return@resultOf
            changeTracker.recordChange { recordDao.deleteRecordByUuid(uuid) }
        }
}

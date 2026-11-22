package my.passman.data

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecordRepositoryTest {
    private val record =
        Record(
            id = 7,
            uuid = "uuid-7",
            created = 1L,
            modified = 2L,
            name = "bank",
            login = "me",
            secret = "s",
            comment = "",
            tagUuid = "tag-3",
        )

    private val recordDao =
        mockk<RecordDao>(relaxUnitFun = true) {
            coEvery { getRecordById(any()) } returns null
            coEvery { getRecordById(record.id) } returns record
            coEvery { getRecordByUuid(any()) } returns null
            coEvery { getRecordByUuid(record.uuid) } returns record
        }
    private val tagDao =
        mockk<TagDao> {
            coEvery { getTagByUuid(any()) } returns null
            coEvery { getTagByUuid("tag-3") } returns Tag(id = 3, uuid = "tag-3", name = "work")
        }
    private val changeTracker =
        mockk<VaultChangeTracker> {
            coEvery { recordChange(any<suspend () -> Any?>()) } coAnswers { firstArg<suspend () -> Any?>().invoke() }
        }

    private val repository = RecordRepository(recordDao, tagDao, changeTracker)

    @Test
    fun reads_delegateToDao() =
        runTest {
            val all = listOf(RecordWithTag(record, null))
            val found = emptyList<RecordWithTag>()
            every { recordDao.getAllRecords() } returns flowOf(all)
            every { recordDao.searchRecords("ba") } returns flowOf(found)
            every { recordDao.hasRecords() } returns flowOf(true)

            assertEquals(Result.success(all), repository.getAllRecords().first())
            assertEquals(Result.success(found), repository.searchRecords("ba").first())
            assertEquals(Result.success(true), repository.hasRecords().first())
            assertEquals(Result.success(record), repository.getRecordById(record.id))
        }

    @Test
    fun readFailure_comesBackAsResult() =
        runTest {
            every { recordDao.getAllRecords() } returns flow { throw DB_ERROR }
            coEvery { recordDao.getRecordById(record.id) } throws DB_ERROR

            assertSame(DB_ERROR, repository.getAllRecords().first().exceptionOrNull())
            assertSame(DB_ERROR, repository.getRecordById(record.id).exceptionOrNull())
        }

    @Test
    fun writeFailure_comesBackAsResult() =
        runTest {
            coEvery { recordDao.upsertRecord(any()) } throws DB_ERROR
            coEvery { recordDao.deleteRecordByUuid(any()) } throws DB_ERROR

            assertSame(DB_ERROR, repository.saveRecord(record).exceptionOrNull())
            assertSame(DB_ERROR, repository.deleteRecord(record.uuid).exceptionOrNull())
        }

    @Test
    fun saveRecord_isTrackedAsChange() =
        runTest {
            assertTrue(repository.saveRecord(record).isSuccess)

            coVerifyOrder {
                changeTracker.recordChange(any<suspend () -> Any?>())
                recordDao.upsertRecord(record)
            }
        }

    @Test
    fun saveRecord_newRecord_isInserted() =
        runTest {
            repository.saveRecord(record.copy(id = 0, uuid = "new"))

            coVerify(exactly = 1) { recordDao.upsertRecord(record.copy(id = 0, uuid = "new")) }
        }

    @Test
    fun saveRecord_renumberedBySync_keepsItsCurrentId() =
        runTest {
            // Sync replaced the vault while the record was open: it is now row 12, and row 7 is another record.
            coEvery { recordDao.getRecordByUuid(record.uuid) } returns record.copy(id = 12)

            repository.saveRecord(record.copy(name = "edited"))

            coVerify(exactly = 1) { recordDao.upsertRecord(record.copy(id = 12, name = "edited")) }
        }

    @Test
    fun saveRecord_deletedBySync_isAddedBack() =
        runTest {
            coEvery { recordDao.getRecordByUuid(record.uuid) } returns null

            repository.saveRecord(record)

            coVerify(exactly = 1) { recordDao.upsertRecord(record.copy(id = 0)) }
        }

    @Test
    fun saveRecord_withTagThatNoLongerExists_dropsTheTag() =
        runTest {
            repository.saveRecord(record.copy(tagUuid = "gone"))

            coVerify(exactly = 1) { recordDao.upsertRecord(record.copy(tagUuid = null)) }
        }

    @Test
    fun deleteRecord_isTrackedAsChange() =
        runTest {
            assertTrue(repository.deleteRecord(record.uuid).isSuccess)

            coVerifyOrder {
                changeTracker.recordChange(any<suspend () -> Any?>())
                recordDao.deleteRecordByUuid(record.uuid)
            }
        }

    @Test
    fun deleteRecord_missing_changesNothing() =
        runTest {
            assertTrue(repository.deleteRecord("missing").isSuccess)

            coVerify(exactly = 0) { recordDao.deleteRecordByUuid(any()) }
            coVerify(exactly = 0) { changeTracker.recordChange(any<suspend () -> Any?>()) }
        }

    private companion object {
        val DB_ERROR = IllegalStateException("disk full")
    }
}

package my.passman.data.tag

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import my.passman.data.db.VaultChangeTracker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TagRepositoryTest {
    private val tag = Tag(id = 3, uuid = "tag-3", name = "work")

    private val tagDao =
        mockk<TagDao>(relaxUnitFun = true) {
            coEvery { upsertTag(any()) } returns tag.id
            coEvery { getTagsList() } returns listOf(tag)
        }
    private val changeTracker =
        mockk<VaultChangeTracker> {
            coEvery { recordChange(any<suspend () -> Any?>()) } coAnswers { firstArg<suspend () -> Any?>().invoke() }
        }

    private val repository = TagRepository(tagDao, changeTracker)

    @Test
    fun getAllTags_delegatesToDao() =
        runTest {
            every { tagDao.getAllTags() } returns flowOf(listOf(tag))

            assertEquals(Result.success(listOf(tag)), repository.getAllTags().first())
        }

    @Test
    fun failures_comeBackAsResult() =
        runTest {
            val error = IllegalStateException("disk full")
            every { tagDao.getAllTags() } returns flow { throw error }
            coEvery { tagDao.upsertTag(any()) } throws error
            coEvery { tagDao.deleteTag(any()) } throws error

            assertSame(error, repository.getAllTags().first().exceptionOrNull())
            assertSame(error, repository.saveTag(tag).exceptionOrNull())
            assertSame(error, repository.deleteTag(tag).exceptionOrNull())
        }

    @Test
    fun saveTag_isTrackedAsChange() =
        runTest {
            assertEquals(Result.success(SaveTagResult.Saved), repository.saveTag(tag))

            coVerifyOrder {
                changeTracker.recordChange(any<suspend () -> Any?>())
                tagDao.upsertTag(tag)
            }
        }

    @Test
    fun saveTag_keepingItsOwnName_saves() =
        runTest {
            assertEquals(Result.success(SaveTagResult.Saved), repository.saveTag(tag.copy(color = TagColor.RED)))

            coVerify(exactly = 1) { tagDao.upsertTag(tag.copy(color = TagColor.RED)) }
        }

    @Test
    fun saveTag_changingOnlyTheCaseOfItsOwnName_saves() =
        runTest {
            assertEquals(Result.success(SaveTagResult.Saved), repository.saveTag(tag.copy(name = "Work")))

            coVerify(exactly = 1) { tagDao.upsertTag(tag.copy(name = "Work")) }
        }

    @Test
    fun saveTag_withNameOfAnotherTag_isRejectedWithoutWriting() =
        runTest {
            assertEquals(Result.success(SaveTagResult.NameTaken), repository.saveTag(Tag(uuid = "tag-new", name = "work")))
            assertEquals(Result.success(SaveTagResult.NameTaken), repository.saveTag(Tag(id = 4, uuid = "tag-4", name = "work")))

            coVerify(exactly = 0) { tagDao.upsertTag(any()) }
            coVerify(exactly = 0) { changeTracker.recordChange(any<suspend () -> Any?>()) }
        }

    @Test
    fun saveTag_withNameOfAnotherTagInAnotherCase_isRejected() =
        runTest {
            coEvery { tagDao.getTagsList() } returns listOf(tag, Tag(id = 5, uuid = "tag-5", name = "Работа"))

            assertEquals(Result.success(SaveTagResult.NameTaken), repository.saveTag(Tag(uuid = "tag-new", name = "WORK")))
            assertEquals(Result.success(SaveTagResult.NameTaken), repository.saveTag(Tag(uuid = "tag-new", name = "работа")))

            coVerify(exactly = 0) { tagDao.upsertTag(any()) }
        }

    @Test
    fun deleteTag_isTrackedAsChange() =
        runTest {
            assertTrue(repository.deleteTag(tag).isSuccess)

            coVerifyOrder {
                changeTracker.recordChange(any<suspend () -> Any?>())
                tagDao.deleteTag(tag)
            }
        }
}

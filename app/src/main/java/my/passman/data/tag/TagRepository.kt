package my.passman.data.tag

import kotlinx.coroutines.flow.Flow
import my.passman.data.asResult
import my.passman.data.db.VaultChangeTracker
import my.passman.data.resultOf
import javax.inject.Inject
import javax.inject.Singleton

/** Database errors come back as a failed [Result] rather than being thrown. */
@Singleton
class TagRepository @Inject constructor(
    private val tagDao: TagDao,
    private val changeTracker: VaultChangeTracker,
) {
    fun getAllTags(): Flow<Result<List<Tag>>> = tagDao.getAllTags().asResult()

    /**
     * Saves [tag] unless another tag already has its name, ignoring case (see [Tag.hasName]).
     * The database only enforces exact uniqueness, and an upsert hitting that constraint either
     * silently does nothing (new tag) or throws (rename), so the name is checked up front.
     */
    suspend fun saveTag(tag: Tag): Result<SaveTagResult> =
        resultOf {
            if (tagDao.getTagsList().any { it.hasName(tag.name) && it.id != tag.id }) return@resultOf SaveTagResult.NameTaken
            changeTracker.recordChange { tagDao.upsertTag(tag) }
            SaveTagResult.Saved
        }

    /** Records using the tag lose it (the foreign key sets their tag to null). */
    suspend fun deleteTag(tag: Tag): Result<Unit> = resultOf { changeTracker.recordChange { tagDao.deleteTag(tag) } }
}

sealed interface SaveTagResult {
    data object Saved : SaveTagResult

    data object NameTaken : SaveTagResult
}

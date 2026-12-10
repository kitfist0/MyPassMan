package my.passman.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One sync pass at a time, process-wide. Passes start from several places — app start, the
 * periodic [SyncWorker], "Sync now" and sync setup in Settings — and two running at once would
 * read the same stale state: both create a Drive backup file (leaving duplicates), or one
 * replaces the vault while the other uploads it. A waiting pass runs once the first is done and
 * then sees its result.
 */
@Singleton
class SyncLock @Inject constructor() {
    private val mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
}

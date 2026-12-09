package my.passman.util

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] for suspend code. If the calling coroutine has been cancelled, the
 * cancellation is rethrown instead of being turned into an ordinary failure, so
 * structured concurrency keeps working. A [CancellationException] raised while the
 * coroutine is still active (e.g. a cancelled Play Services `Task`) stays a failure.
 */
suspend inline fun <T> runSuspendCatching(block: () -> T): Result<T> =
    runCatching(block).onFailure { e ->
        if (e is CancellationException) currentCoroutineContext().ensureActive()
    }

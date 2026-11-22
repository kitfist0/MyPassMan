package my.passman.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlin.coroutines.cancellation.CancellationException

/** Wraps each value in a success; an error ends the flow with a single failure instead of throwing. */
fun <T> Flow<T>.asResult(): Flow<Result<T>> = map { Result.success(it) }.catch { emit(Result.failure(it)) }

/** Like [runCatching], but lets coroutine cancellation through and leaves [Error]s alone. */
suspend fun <T> resultOf(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

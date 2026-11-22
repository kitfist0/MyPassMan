package my.passman.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import my.passman.R

/** Tells the user a vault read or write failed. */
suspend fun AppEventBus.reportVaultError(error: Throwable) {
    send(AppEvent.ShowToast(textOf(R.string.vault_error, error.message ?: error.javaClass.simpleName)))
}

/** Unwraps repository results, reporting a failure through [eventBus] and showing [fallback] instead. */
fun <T> Flow<Result<T>>.valuesOrReport(
    eventBus: AppEventBus,
    fallback: T,
): Flow<T> =
    map { result ->
        result.getOrElse {
            eventBus.reportVaultError(it)
            fallback
        }
    }

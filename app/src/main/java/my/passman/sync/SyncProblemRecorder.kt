package my.passman.sync

import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SyncProblem

/**
 * Keeps [SettingsRepository.syncProblem] in step with each pass's outcome, wherever the pass ran
 * (background work included), so Settings can show sync that is stuck. A transient failure leaves
 * the recorded problem as it was: it says nothing about whether the problem is gone.
 */
internal suspend fun SettingsRepository.recordSyncOutcome(result: SyncResult) {
    when (result) {
        SyncResult.Uploaded, SyncResult.Downloaded, SyncResult.Merged, SyncResult.UpToDate, SyncResult.BackupDeleted ->
            setSyncProblem(null)
        SyncResult.InvalidPassphrase -> setSyncProblem(SyncProblem.INVALID_PASSPHRASE)
        SyncResult.AppUpdateRequired -> setSyncProblem(SyncProblem.APP_UPDATE_REQUIRED)
        is SyncResult.ConsentRequired, SyncResult.LoginRequired -> setSyncProblem(SyncProblem.AUTH_REQUIRED)
        SyncResult.Disabled, is SyncResult.Failed -> Unit
    }
}

package my.passman.sync

import android.app.PendingIntent

/** Shared outcome contract for every cloud sync backend (Google Drive, Yandex Disk, ...). */
sealed class SyncResult {
    data object UpToDate : SyncResult()

    data object Uploaded : SyncResult()

    data object Downloaded : SyncResult()

    // Both sides held changes the other lacked (or this device had never synced with the backup):
    // they were merged and the result uploaded.
    data object Merged : SyncResult()

    // The cloud backup was deleted on request; nothing was synced.
    data object BackupDeleted : SyncResult()

    data object Disabled : SyncResult()

    data class ConsentRequired(
        val pendingIntent: PendingIntent,
    ) : SyncResult()

    // The remote backup couldn't be decrypted — the stored sync passphrase doesn't
    // match the one it was encrypted with (e.g. it was set up from another device).
    data object InvalidPassphrase : SyncResult()

    // The remote backup was written by a newer version of the app, in a format this one cannot
    // read: nothing was merged or uploaded, so the backup keeps what this version would drop.
    data object AppUpdateRequired : SyncResult()

    // No cached provider credential — the caller must show its own interactive login
    // (e.g. Yandex Login SDK) before a sync can proceed.
    data object LoginRequired : SyncResult()

    data class Failed(
        val message: String?,
    ) : SyncResult()
}

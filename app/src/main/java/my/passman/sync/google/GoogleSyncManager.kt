package my.passman.sync.google

import my.passman.data.settings.SyncProvider
import my.passman.sync.BackupStore
import my.passman.sync.CloudAccess
import my.passman.sync.CloudBackend
import my.passman.sync.CloudSync
import my.passman.sync.SyncResult
import javax.inject.Inject

/** Syncs with the backup file in the app's Drive `appDataFolder`; the sync itself is [CloudSync]'s. */
class GoogleSyncManager @Inject constructor(
    private val cloudSync: CloudSync,
    private val driveAuthManager: GoogleDriveAuthManager,
    private val driveApiClient: GoogleDriveApiClient,
) {
    private val backend =
        object : CloudBackend<RemoteBackupFile> {
            override val provider = SyncProvider.GOOGLE_DRIVE

            override suspend fun open(): CloudAccess<RemoteBackupFile> =
                when (val authResult = driveAuthManager.authorize()) {
                    is GoogleDriveAuthResult.Authorized -> CloudAccess.Granted(DriveBackupStore(driveApiClient, authResult.accessToken))
                    is GoogleDriveAuthResult.ConsentRequired -> CloudAccess.Refused(SyncResult.ConsentRequired(authResult.pendingIntent))
                    is GoogleDriveAuthResult.Failed -> CloudAccess.Refused(SyncResult.Failed(authResult.message))
                }
        }

    suspend fun signOut() {
        driveAuthManager.signOut()
    }

    /** Requests just the account/consent step, with no data transfer — used to pick an account before setup. */
    suspend fun authorize(): GoogleDriveAuthResult = driveAuthManager.authorize()

    suspend fun getAccountEmail(accessToken: String): String? = driveApiClient.getAccountEmail(accessToken)

    /** Whether the account already holds a backup — decides how setup asks for the passphrase. */
    suspend fun hasRemoteBackup(accessToken: String): Boolean = driveApiClient.findBackupFile(accessToken) != null

    suspend fun sync(): SyncResult = cloudSync.sync(backend)

    /** See [CloudSync.resetRemoteBackup]. */
    suspend fun resetRemoteBackup(): SyncResult = cloudSync.resetRemoteBackup(backend)

    /** See [CloudSync.deleteRemoteBackup]. */
    suspend fun deleteRemoteBackup(): SyncResult = cloudSync.deleteRemoteBackup(backend)
}

/**
 * The backup in Drive. Drive allows several files of one name, so a backup can end up with
 * duplicates: the newest is the backup, and all of them go when it is deleted.
 */
private class DriveBackupStore(
    private val api: GoogleDriveApiClient,
    private val accessToken: String,
) : BackupStore<RemoteBackupFile> {
    override suspend fun find(): RemoteBackupFile? = api.findBackupFile(accessToken)

    override suspend fun download(file: RemoteBackupFile): ByteArray = api.downloadBackup(accessToken, file.id)

    override suspend fun upload(
        replacing: RemoteBackupFile?,
        encrypted: ByteArray,
        contentTimestamp: Long,
    ): RemoteBackupFile = api.uploadBackup(accessToken, replacing?.id, encrypted, contentTimestamp)

    override suspend fun deleteAll() {
        api.findBackupFiles(accessToken).forEach { api.deleteBackup(accessToken, it.id) }
    }
}

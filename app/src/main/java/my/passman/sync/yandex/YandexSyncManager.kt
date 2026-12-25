package my.passman.sync.yandex

import my.passman.data.settings.SyncProvider
import my.passman.sync.BackupStore
import my.passman.sync.CloudAccess
import my.passman.sync.CloudBackend
import my.passman.sync.CloudSync
import my.passman.sync.SyncResult
import javax.inject.Inject

/** Syncs with the backup file in the app's Yandex Disk App Folder; the sync itself is [CloudSync]'s. */
class YandexSyncManager @Inject constructor(
    private val cloudSync: CloudSync,
    private val yandexAuthManager: YandexAuthManager,
    private val yandexDiskApiClient: YandexDiskApiClient,
) {
    private val backend =
        object : CloudBackend<RemoteYandexFile> {
            override val provider = SyncProvider.YANDEX_DISK

            override suspend fun open(): CloudAccess<RemoteYandexFile> =
                when (val authResult = yandexAuthManager.authorize()) {
                    is YandexAuthResult.Authorized -> CloudAccess.Granted(YandexBackupStore(yandexDiskApiClient, authResult.accessToken))
                    YandexAuthResult.LoginRequired -> CloudAccess.Refused(SyncResult.LoginRequired)
                }

            // The cached token was expired or revoked: the user has to log in again, not retry.
            override fun resultFor(error: Throwable): SyncResult? = SyncResult.LoginRequired.takeIf { error is YandexUnauthorizedException }
        }

    suspend fun getAccountEmail(accessToken: String): String? = yandexDiskApiClient.getAccountEmail(accessToken)

    /** Whether the account already holds a backup — decides how setup asks for the passphrase. */
    suspend fun hasRemoteBackup(accessToken: String): Boolean = yandexDiskApiClient.findBackupFile(accessToken) != null

    suspend fun sync(): SyncResult = cloudSync.sync(backend)

    /** See [CloudSync.resetRemoteBackup]. */
    suspend fun resetRemoteBackup(): SyncResult = cloudSync.resetRemoteBackup(backend)

    /** See [CloudSync.deleteRemoteBackup]. */
    suspend fun deleteRemoteBackup(): SyncResult = cloudSync.deleteRemoteBackup(backend)
}

/** The backup on Yandex Disk: one file at a fixed path, which every upload overwrites. */
private class YandexBackupStore(
    private val api: YandexDiskApiClient,
    private val accessToken: String,
) : BackupStore<RemoteYandexFile> {
    override suspend fun find(): RemoteYandexFile? = api.findBackupFile(accessToken)

    override suspend fun download(file: RemoteYandexFile): ByteArray = api.downloadBackup(accessToken)

    override suspend fun upload(
        replacing: RemoteYandexFile?,
        encrypted: ByteArray,
        contentTimestamp: Long,
    ): RemoteYandexFile = api.uploadBackup(accessToken, encrypted, contentTimestamp)

    // The client treats a missing file as already deleted.
    override suspend fun deleteAll() = api.deleteBackup(accessToken)
}

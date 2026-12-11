package my.passman.sync.yandex

import kotlinx.coroutines.flow.first
import my.passman.data.SettingsRepository
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
import my.passman.data.VaultChangeTracker
import my.passman.sync.SyncLock
import my.passman.sync.SyncResult
import my.passman.sync.recordSyncOutcome
import my.passman.util.BackupManager
import my.passman.util.runSuspendCatching
import javax.crypto.BadPaddingException
import javax.inject.Inject

/**
 * Yandex Disk counterpart to [my.passman.sync.google.GoogleSyncManager] — same "newer content wins"
 * conflict policy and [SyncResult] contract, just talking to Yandex's App Folder
 * instead of Drive's `appDataFolder`. See that class for the policy rationale.
 */
class YandexSyncManager @Inject constructor(
    private val changeTracker: VaultChangeTracker,
    private val backupManager: BackupManager,
    private val settingsRepository: SettingsRepository,
    private val yandexAuthManager: YandexAuthManager,
    private val yandexDiskApiClient: YandexDiskApiClient,
    private val syncLock: SyncLock,
) {
    suspend fun getAccountEmail(accessToken: String): String? = yandexDiskApiClient.getAccountEmail(accessToken)

    /** Whether the account already holds a backup — decides how setup asks for the passphrase. */
    suspend fun hasRemoteBackup(accessToken: String): Boolean = yandexDiskApiClient.findBackupFile(accessToken) != null

    suspend fun sync(): SyncResult = syncLock.withLock { syncLocked().also { settingsRepository.recordSyncOutcome(it) } }

    private suspend fun syncLocked(): SyncResult {
        if (settingsRepository.syncProvider.first() != SyncProvider.YANDEX_DISK) return SyncResult.Disabled
        val passphrase =
            settingsRepository.getSyncPassphrase() ?: run {
                settingsRepository.setSyncProblem(SyncProblem.PASSPHRASE_UNAVAILABLE)
                return SyncResult.Disabled
            }

        // runSuspendCatching, not runCatching: the latter would turn coroutine cancellation
        // into SyncResult.Failed. The passphrase is wiped in `finally` (not `.also`) so it
        // is cleared even when cancellation propagates out of this block.
        return try {
            runSuspendCatching {
                when (val authResult = yandexAuthManager.authorize()) {
                    is YandexAuthResult.Authorized -> performSync(authResult.accessToken, passphrase)
                    YandexAuthResult.LoginRequired -> SyncResult.LoginRequired
                }
            }.getOrElse { e ->
                when (e) {
                    is BadPaddingException -> SyncResult.InvalidPassphrase
                    is YandexUnauthorizedException -> SyncResult.LoginRequired
                    else -> SyncResult.Failed(e.message)
                }
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /**
     * Deletes the existing remote backup (if any) and uploads a fresh copy encrypted
     * with the currently stored passphrase. Intended for when the user can no longer
     * remember the passphrase the remote backup was originally encrypted with.
     */
    suspend fun resetRemoteBackup(): SyncResult =
        syncLock.withLock { resetRemoteBackupLocked().also { settingsRepository.recordSyncOutcome(it) } }

    private suspend fun resetRemoteBackupLocked(): SyncResult {
        if (settingsRepository.syncProvider.first() != SyncProvider.YANDEX_DISK) return SyncResult.Disabled
        val passphrase = settingsRepository.getSyncPassphrase() ?: return SyncResult.Disabled

        // runSuspendCatching, not runCatching: the latter would turn coroutine cancellation
        // into SyncResult.Failed. The passphrase is wiped in `finally` (not `.also`) so it
        // is cleared even when cancellation propagates out of this block.
        return try {
            runSuspendCatching {
                when (val authResult = yandexAuthManager.authorize()) {
                    is YandexAuthResult.Authorized -> {
                        val accessToken = authResult.accessToken
                        if (yandexDiskApiClient.findBackupFile(accessToken) != null) {
                            yandexDiskApiClient.deleteBackup(accessToken)
                        }
                        // A reset starts a new backup, possibly under a new passphrase: stamp it as new
                        // content, so every other device sees the backup changed (and has to open it)
                        // even if this vault's last change is the very state they last synced.
                        changeTracker.recordChange {}
                        val localChangedAt = changeTracker.changedAt()
                        uploadLocal(accessToken, localChangedAt, passphrase)
                        SyncResult.Uploaded
                    }
                    YandexAuthResult.LoginRequired -> SyncResult.LoginRequired
                }
            }.getOrElse { e ->
                if (e is YandexUnauthorizedException) SyncResult.LoginRequired else SyncResult.Failed(e.message)
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    private suspend fun performSync(
        accessToken: String,
        passphrase: CharArray,
    ): SyncResult {
        val localChangedAt = changeTracker.changedAt()
        val lastSyncedLocal = settingsRepository.lastSyncedLocalChangedAt.first() ?: -1L
        val lastSyncedRemote = settingsRepository.lastSyncedContentTimestamp.first()

        val remoteFile = yandexDiskApiClient.findBackupFile(accessToken)
        val localChanged = localChangedAt != lastSyncedLocal
        val remoteChanged = remoteFile != null && remoteFile.contentTimestamp != lastSyncedRemote

        if (remoteFile != null && lastSyncedRemote == null) {
            return linkExistingBackup(accessToken, remoteFile, localChangedAt, passphrase)
        }

        return when {
            remoteFile == null -> {
                uploadLocal(accessToken, localChangedAt, passphrase)
                SyncResult.Uploaded
            }

            localChanged && remoteChanged -> {
                if (localChangedAt >= remoteFile.contentTimestamp) {
                    // Another device wrote the backup since this one last synced — possibly under a
                    // new passphrase, after a reset. Make sure ours still opens it before replacing
                    // it, or the two devices would keep overwriting each other's encryption.
                    fetchRemote(accessToken, remoteFile, passphrase)
                    uploadLocal(accessToken, localChangedAt, passphrase)
                    SyncResult.Uploaded
                } else {
                    downloadRemote(accessToken, remoteFile, localChangedAt, passphrase)
                    SyncResult.Downloaded
                }
            }

            remoteChanged -> {
                downloadRemote(accessToken, remoteFile, localChangedAt, passphrase)
                SyncResult.Downloaded
            }

            localChanged -> {
                uploadLocal(accessToken, localChangedAt, passphrase)
                SyncResult.Uploaded
            }

            else -> SyncResult.UpToDate
        }
    }

    private suspend fun uploadLocal(
        accessToken: String,
        localChangedAt: Long,
        passphrase: CharArray,
    ) {
        val payload = backupManager.exportPayload()
        val encrypted = backupManager.encryptPayload(payload, passphrase)
        val remote = yandexDiskApiClient.uploadBackup(accessToken, encrypted, localChangedAt)
        settingsRepository.recordSyncSuccess(
            localChangedAt = localChangedAt,
            contentTimestamp = remote.contentTimestamp,
        )
    }

    /**
     * First sync against a backup this device has never synced with (a new link, or a backup made
     * on another device). The two sides are unrelated, so "newer wins" would silently throw one of
     * them away; the backup is decrypted first instead — which also proves the passphrase before
     * anything is uploaded under it — then adopted as is if the vault is empty, or merged into the
     * vault (see [BackupManager.mergeVault]) and the result uploaded.
     */
    private suspend fun linkExistingBackup(
        accessToken: String,
        remoteFile: RemoteYandexFile,
        localChangedAt: Long,
        passphrase: CharArray,
    ): SyncResult {
        val remotePayload = fetchRemote(accessToken, remoteFile, passphrase)
        val localPayload = backupManager.exportPayload()
        if (localPayload.records.isEmpty() && localPayload.tags.isEmpty()) {
            applyRemote(remoteFile, remotePayload, localChangedAt)
            return SyncResult.Downloaded
        }
        backupManager.mergeVault(remotePayload)
        uploadLocal(accessToken, changeTracker.changedAt(), passphrase)
        return SyncResult.Merged
    }

    private suspend fun downloadRemote(
        accessToken: String,
        remoteFile: RemoteYandexFile,
        localChangedAt: Long,
        passphrase: CharArray,
    ) {
        applyRemote(remoteFile, fetchRemote(accessToken, remoteFile, passphrase), localChangedAt)
    }

    private suspend fun fetchRemote(
        accessToken: String,
        remoteFile: RemoteYandexFile,
        passphrase: CharArray,
    ): BackupManager.BackupPayload {
        val encrypted = yandexDiskApiClient.downloadBackup(accessToken)
        return backupManager.decryptPayload(encrypted, passphrase)
    }

    private suspend fun applyRemote(
        remoteFile: RemoteYandexFile,
        payload: BackupManager.BackupPayload,
        localChangedAt: Long,
    ) {
        // Throws if the vault was edited while the backup was on its way in, so the edit is kept
        // and goes up with the next sync.
        backupManager.replaceVault(payload, changedAt = remoteFile.contentTimestamp, expectedChangedAt = localChangedAt)
        settingsRepository.recordSyncSuccess(
            localChangedAt = remoteFile.contentTimestamp,
            contentTimestamp = remoteFile.contentTimestamp,
        )
    }
}

package my.passman.sync

import kotlinx.coroutines.flow.first
import my.passman.data.backup.BackupManager
import my.passman.data.backup.NewerBackupFormatException
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SyncProblem
import my.passman.data.db.VaultChangeTracker
import my.passman.util.runSuspendCatching
import javax.crypto.BadPaddingException
import javax.inject.Inject

/**
 * Syncs the vault with a backup file in whichever cloud a [CloudBackend] reaches. Each side's
 * changes are spotted by its recency: locally [VaultChangeTracker.changedAt], which every record and
 * tag edit (deletions included) moves; remotely the [RemoteBackup.contentTimestamp] the uploading
 * device stamped on the file. When only one side changed, it replaces the other whole, so deletions
 * carry over. When both did, the backup is merged into the vault per record
 * ([BackupManager.mergeVault]) and the result uploaded.
 */
class CloudSync @Inject constructor(
    private val changeTracker: VaultChangeTracker,
    private val backupManager: BackupManager,
    private val settingsRepository: SettingsRepository,
    private val syncLock: SyncLock,
) {
    suspend fun <F : RemoteBackup> sync(backend: CloudBackend<F>): SyncResult =
        syncLock.withLock { syncLocked(backend).also { settingsRepository.recordSyncOutcome(it) } }

    private suspend fun <F : RemoteBackup> syncLocked(backend: CloudBackend<F>): SyncResult {
        if (settingsRepository.syncProvider.first() != backend.provider) return SyncResult.Disabled
        val passphrase =
            settingsRepository.getSyncPassphrase() ?: run {
                settingsRepository.setSyncProblem(SyncProblem.PASSPHRASE_UNAVAILABLE)
                return SyncResult.Disabled
            }
        return withPassphrase(passphrase) {
            runSuspendCatching {
                when (val access = backend.open()) {
                    is CloudAccess.Granted -> performSync(access.store, passphrase)
                    is CloudAccess.Refused -> access.result
                }
            }.getOrElse { e ->
                backend.resultFor(e) ?: when (e) {
                    is BadPaddingException -> SyncResult.InvalidPassphrase
                    is NewerBackupFormatException -> SyncResult.AppUpdateRequired
                    else -> SyncResult.Failed(e.message)
                }
            }
        }
    }

    /**
     * Deletes the existing remote backup (if any) and uploads a fresh copy encrypted
     * with the currently stored passphrase. Intended for when the user can no longer
     * remember the passphrase the remote backup was originally encrypted with.
     */
    suspend fun <F : RemoteBackup> resetRemoteBackup(backend: CloudBackend<F>): SyncResult =
        syncLock.withLock { resetRemoteBackupLocked(backend).also { settingsRepository.recordSyncOutcome(it) } }

    private suspend fun <F : RemoteBackup> resetRemoteBackupLocked(backend: CloudBackend<F>): SyncResult {
        if (settingsRepository.syncProvider.first() != backend.provider) return SyncResult.Disabled
        val passphrase = settingsRepository.getSyncPassphrase() ?: return SyncResult.Disabled
        return withPassphrase(passphrase) {
            runSuspendCatching {
                when (val access = backend.open()) {
                    is CloudAccess.Granted -> {
                        access.store.deleteAll()
                        // A reset starts a new backup, possibly under a new passphrase: stamp it as new
                        // content, so every other device sees the backup changed (and has to open it)
                        // even if this vault's last change is the very state they last synced.
                        changeTracker.recordChange {}
                        uploadLocal(access.store, null, changeTracker.changedAt(), passphrase)
                        SyncResult.Uploaded
                    }
                    is CloudAccess.Refused -> access.result
                }
            }.getOrElse { e -> backend.resultFor(e) ?: SyncResult.Failed(e.message) }
        }
    }

    /**
     * Deletes the remote backup, duplicates included, without touching the vault. Needs no
     * passphrase. Sync stays linked: the caller unlinks it, or the next pass uploads a new backup.
     */
    suspend fun <F : RemoteBackup> deleteRemoteBackup(backend: CloudBackend<F>): SyncResult =
        syncLock.withLock {
            if (settingsRepository.syncProvider.first() != backend.provider) return@withLock SyncResult.Disabled
            runSuspendCatching {
                when (val access = backend.open()) {
                    is CloudAccess.Granted -> {
                        access.store.deleteAll()
                        SyncResult.BackupDeleted
                    }
                    is CloudAccess.Refused -> access.result
                }
            }.getOrElse { e -> backend.resultFor(e) ?: SyncResult.Failed(e.message) }
        }

    /**
     * Runs [block], then wipes [passphrase]. In `finally`, not `.also`, so it is wiped even when
     * cancellation propagates out: the blocks catch with runSuspendCatching, not runCatching, which
     * would turn cancellation into SyncResult.Failed.
     */
    private inline fun withPassphrase(
        passphrase: CharArray,
        block: () -> SyncResult,
    ): SyncResult =
        try {
            block()
        } finally {
            passphrase.fill('\u0000')
        }

    private suspend fun <F : RemoteBackup> performSync(
        store: BackupStore<F>,
        passphrase: CharArray,
    ): SyncResult {
        val localChangedAt = changeTracker.changedAt()
        val lastSyncedLocal = settingsRepository.lastSyncedLocalChangedAt.first() ?: -1L
        val lastSyncedRemote = settingsRepository.lastSyncedContentTimestamp.first()

        val remoteFile = store.find()
        val localChanged = localChangedAt != lastSyncedLocal
        val remoteChanged = remoteFile != null && remoteFile.contentTimestamp != lastSyncedRemote

        if (remoteFile != null && lastSyncedRemote == null) {
            return linkExistingBackup(store, remoteFile, localChangedAt, passphrase)
        }

        return when {
            remoteFile == null -> {
                uploadLocal(store, null, localChangedAt, passphrase)
                SyncResult.Uploaded
            }

            // Each side holds edits the other lacks: merge rather than let one side win, or the
            // edits on the other side would be lost.
            localChanged && remoteChanged ->
                mergeRemote(store, remoteFile, fetchRemote(store, remoteFile, passphrase), passphrase)

            remoteChanged -> {
                applyRemote(remoteFile, fetchRemote(store, remoteFile, passphrase), localChangedAt)
                SyncResult.Downloaded
            }

            localChanged -> {
                uploadLocal(store, remoteFile, localChangedAt, passphrase)
                SyncResult.Uploaded
            }

            else -> SyncResult.UpToDate
        }
    }

    private suspend fun <F : RemoteBackup> uploadLocal(
        store: BackupStore<F>,
        replacing: F?,
        localChangedAt: Long,
        passphrase: CharArray,
    ) {
        val payload = backupManager.exportPayload()
        val encrypted = backupManager.encryptPayload(payload, passphrase)
        val remote = store.upload(replacing, encrypted, localChangedAt)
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
    private suspend fun <F : RemoteBackup> linkExistingBackup(
        store: BackupStore<F>,
        remoteFile: F,
        localChangedAt: Long,
        passphrase: CharArray,
    ): SyncResult {
        val remotePayload = fetchRemote(store, remoteFile, passphrase)
        val localPayload = backupManager.exportPayload()
        if (localPayload.records.isEmpty() && localPayload.tags.isEmpty()) {
            applyRemote(remoteFile, remotePayload, localChangedAt)
            return SyncResult.Downloaded
        }
        return mergeRemote(store, remoteFile, remotePayload, passphrase)
    }

    /**
     * Merges a fetched backup into the vault (see [BackupManager.mergeVault]) and uploads the
     * result. Nothing edited on either side is lost, but deletions are not tracked: a record or tag
     * deleted on one side comes back if the other side still has it.
     */
    private suspend fun <F : RemoteBackup> mergeRemote(
        store: BackupStore<F>,
        remoteFile: F,
        remotePayload: BackupManager.BackupPayload,
        passphrase: CharArray,
    ): SyncResult {
        backupManager.mergeVault(remotePayload)
        uploadLocal(store, remoteFile, changeTracker.changedAt(), passphrase)
        return SyncResult.Merged
    }

    private suspend fun <F : RemoteBackup> fetchRemote(
        store: BackupStore<F>,
        remoteFile: F,
        passphrase: CharArray,
    ): BackupManager.BackupPayload = backupManager.decryptPayload(store.download(remoteFile), passphrase)

    private suspend fun applyRemote(
        remoteFile: RemoteBackup,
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

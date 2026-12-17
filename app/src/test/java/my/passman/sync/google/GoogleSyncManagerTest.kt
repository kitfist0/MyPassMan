package my.passman.sync.google

import android.app.PendingIntent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import my.passman.data.Record
import my.passman.data.SettingsRepository
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
import my.passman.data.Tag
import my.passman.data.VaultChangeTracker
import my.passman.sync.SyncLock
import my.passman.sync.SyncResult
import my.passman.util.BackupManager
import my.passman.util.NewerBackupFormatException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.IOException
import javax.crypto.AEADBadTagException

class GoogleSyncManagerTest {
    private val syncProvider = MutableStateFlow(SyncProvider.GOOGLE_DRIVE)
    private val lastSyncedLocal = MutableStateFlow<Long?>(LAST_LOCAL)
    private val lastSyncedRemote = MutableStateFlow<Long?>(LAST_REMOTE)
    private val passphrase = "passphrase".toCharArray()
    private val pendingIntent = mockk<PendingIntent>()

    private val changeTracker = mockk<VaultChangeTracker>()
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { syncProvider } returns this@GoogleSyncManagerTest.syncProvider
            every { lastSyncedLocalChangedAt } returns lastSyncedLocal
            every { lastSyncedContentTimestamp } returns lastSyncedRemote
            coEvery { getSyncPassphrase() } returns passphrase
        }
    private val authManager =
        mockk<GoogleDriveAuthManager>(relaxUnitFun = true) {
            coEvery { authorize() } returns GoogleDriveAuthResult.Authorized(TOKEN)
        }
    private val apiClient = mockk<GoogleDriveApiClient>(relaxUnitFun = true)

    private val manager =
        GoogleSyncManager(
            changeTracker = changeTracker,
            backupManager = backupManager,
            settingsRepository = settingsRepository,
            driveAuthManager = authManager,
            driveApiClient = apiClient,
            syncLock = SyncLock(),
        )

    @BeforeEach
    fun setUp() {
        coEvery { changeTracker.changedAt() } returns LAST_LOCAL
        coEvery { changeTracker.recordChange(any<suspend () -> Unit>()) } returns Unit
        coEvery { backupManager.exportPayload() } returns localPayload
        coEvery { backupManager.encryptPayload(localPayload, any()) } returns ENCRYPTED_LOCAL
        coEvery { backupManager.decryptPayload(ENCRYPTED_REMOTE, any()) } returns remotePayload
        coEvery { apiClient.uploadBackup(TOKEN, any(), ENCRYPTED_LOCAL, any()) } answers {
            RemoteBackupFile(id = secondArg<String?>() ?: NEW_FILE_ID, contentTimestamp = arg(3))
        }
        coEvery { apiClient.downloadBackup(TOKEN, FILE_ID) } returns ENCRYPTED_REMOTE
    }

    private fun givenRemote(contentTimestamp: Long?) {
        val remote = contentTimestamp?.let { RemoteBackupFile(FILE_ID, it) }
        coEvery { apiClient.findBackupFile(TOKEN) } returns remote
        coEvery { apiClient.findBackupFiles(TOKEN) } returns listOfNotNull(remote)
    }

    private fun assertPassphraseWiped() = assertTrue(passphrase.all { it == '\u0000' })

    private fun verifyUploaded(
        existingFileId: String?,
        localChangedAt: Long,
    ) {
        coVerify(exactly = 1) { apiClient.uploadBackup(TOKEN, existingFileId, ENCRYPTED_LOCAL, localChangedAt) }
        coVerify(exactly = 0) { apiClient.downloadBackup(any(), any()) }
        coVerify { settingsRepository.recordSyncSuccess(localChangedAt = localChangedAt, contentTimestamp = localChangedAt) }
    }

    private fun verifyDownloaded(remoteTimestamp: Long) {
        coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
        coVerifyOrder {
            backupManager.replaceVault(remotePayload, changedAt = remoteTimestamp, expectedChangedAt = any())
            settingsRepository.recordSyncSuccess(localChangedAt = remoteTimestamp, contentTimestamp = remoteTimestamp)
        }
    }

    private fun verifyMerged() {
        coVerifyOrder {
            backupManager.decryptPayload(ENCRYPTED_REMOTE, any())
            backupManager.mergeVault(remotePayload)
            apiClient.uploadBackup(TOKEN, FILE_ID, ENCRYPTED_LOCAL, MERGED_AT)
            settingsRepository.recordSyncSuccess(localChangedAt = MERGED_AT, contentTimestamp = MERGED_AT)
        }
        coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
        assertPassphraseWiped()
    }

    @Nested
    inner class Sync {
        @Test
        fun disabled_whenAnotherProviderSelected() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK

                assertEquals(SyncResult.Disabled, manager.sync())
                coVerify(exactly = 0) { authManager.authorize() }
            }

        @Test
        fun disabled_withoutStoredPassphrase() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, manager.sync())
                coVerify(exactly = 0) { authManager.authorize() }
            }

        @Test
        fun consentRequired_isPassedThrough() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(pendingIntent)

                assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.sync())
                coVerify(exactly = 0) { apiClient.findBackupFile(any()) }
                assertPassphraseWiped()
            }

        @Test
        fun authFailure_reportsFailed() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.Failed("no account")

                assertEquals(SyncResult.Failed("no account"), manager.sync())
                coVerify(exactly = 0) { apiClient.findBackupFile(any()) }
                assertPassphraseWiped()
            }

        @Test
        fun noRemoteBackup_createsNewFile() =
            runTest {
                givenRemote(null)

                assertEquals(SyncResult.Uploaded, manager.sync())
                verifyUploaded(existingFileId = null, localChangedAt = LAST_LOCAL)
                assertPassphraseWiped()
            }

        @Test
        fun nothingChanged_isUpToDate() =
            runTest {
                givenRemote(LAST_REMOTE)

                assertEquals(SyncResult.UpToDate, manager.sync())
                coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
                coVerify(exactly = 0) { apiClient.downloadBackup(any(), any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun onlyLocalChanged_updatesExistingFile() =
            runTest {
                givenRemote(LAST_REMOTE)
                coEvery { changeTracker.changedAt() } returns LAST_LOCAL + 1

                assertEquals(SyncResult.Uploaded, manager.sync())
                verifyUploaded(existingFileId = FILE_ID, localChangedAt = LAST_LOCAL + 1)
            }

        @Test
        fun onlyRemoteChanged_replacesLocalData() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { changeTracker.changedAt() } returns LAST_LOCAL

                assertEquals(SyncResult.Downloaded, manager.sync())
                verifyDownloaded(LAST_REMOTE + 1)
                assertPassphraseWiped()
            }

        @Test
        fun bothChanged_localNewer_mergesBackupAndUploadsResult() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 2, MERGED_AT)

                assertEquals(SyncResult.Merged, manager.sync())
                verifyMerged()
            }

        @Test
        fun bothChanged_remoteNewer_mergesBackupAndUploadsResult() =
            runTest {
                givenRemote(LAST_REMOTE + 2)
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 1, MERGED_AT)

                assertEquals(SyncResult.Merged, manager.sync())
                verifyMerged()
            }

        @Test
        fun bothChanged_remoteUnderAnotherPassphrase_isNotOverwritten() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { changeTracker.changedAt() } returns LAST_REMOTE + 2
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, manager.sync())
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun editDuringDownload_isNotWiped() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery {
                    backupManager.replaceVault(remotePayload, changedAt = LAST_REMOTE + 1, expectedChangedAt = LAST_LOCAL)
                } throws IllegalStateException("The vault changed during sync")

                assertEquals(SyncResult.Failed("The vault changed during sync"), manager.sync())
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun freshInstall_downloadsExistingBackup() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(LAST_REMOTE)
                coEvery { changeTracker.changedAt() } returns 0L
                coEvery { backupManager.exportPayload() } returns BackupManager.BackupPayload(records = emptyList())

                assertEquals(SyncResult.Downloaded, manager.sync())
                verifyDownloaded(LAST_REMOTE)
            }

        @Test
        fun freshInstall_withoutRemoteBackup_uploadsEmptyVault() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(null)
                coEvery { changeTracker.changedAt() } returns 0L

                assertEquals(SyncResult.Uploaded, manager.sync())
                verifyUploaded(existingFileId = null, localChangedAt = 0L)
            }

        @Test
        fun firstLink_withLocalData_mergesBackupAndUploadsResult() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(LAST_REMOTE)
                // Local is "newer" — newer-wins would have overwritten the backup without reading it.
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 1, MERGED_AT)

                assertEquals(SyncResult.Merged, manager.sync())
                coVerifyOrder {
                    backupManager.decryptPayload(ENCRYPTED_REMOTE, any())
                    backupManager.mergeVault(remotePayload)
                    apiClient.uploadBackup(TOKEN, FILE_ID, ENCRYPTED_LOCAL, MERGED_AT)
                    settingsRepository.recordSyncSuccess(localChangedAt = MERGED_AT, contentTimestamp = MERGED_AT)
                }
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun firstLink_wrongPassphrase_leavesBackupUntouched() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(LAST_REMOTE)
                coEvery { changeTracker.changedAt() } returns LAST_REMOTE + 1
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, manager.sync())
                coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun wrongPassphrase_reportsInvalidPassphrase_andKeepsLocalData() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, manager.sync())
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun backupFromNewerApp_reportsAppUpdateRequired_andLeavesItAlone() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { changeTracker.changedAt() } returns LAST_REMOTE + 2
                coEvery { backupManager.decryptPayload(any(), any()) } throws NewerBackupFormatException(2)

                assertEquals(SyncResult.AppUpdateRequired, manager.sync())
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                coVerify { settingsRepository.setSyncProblem(SyncProblem.APP_UPDATE_REQUIRED) }
                assertPassphraseWiped()
            }

        @Test
        fun networkError_reportsFailed() =
            runTest {
                coEvery { apiClient.findBackupFile(TOKEN) } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), manager.sync())
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun uploadError_doesNotRecordSuccess() =
            runTest {
                givenRemote(null)
                coEvery { apiClient.uploadBackup(any(), any(), any(), any()) } throws IOException("quota")

                assertEquals(SyncResult.Failed("quota"), manager.sync())
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }
    }

    @Nested
    inner class SyncProblems {
        @Test
        fun success_clearsProblem() =
            runTest {
                givenRemote(null)

                manager.sync()

                coVerify { settingsRepository.setSyncProblem(null) }
            }

        @Test
        fun wrongPassphrase_isRecorded() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                manager.sync()

                coVerify { settingsRepository.setSyncProblem(SyncProblem.INVALID_PASSPHRASE) }
            }

        @Test
        fun unavailablePassphrase_isRecorded() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, manager.sync())
                coVerify { settingsRepository.setSyncProblem(SyncProblem.PASSPHRASE_UNAVAILABLE) }
            }

        @Test
        fun authRequired_isRecorded() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(pendingIntent)

                assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.sync())
                coVerify { settingsRepository.setSyncProblem(SyncProblem.AUTH_REQUIRED) }
            }

        @Test
        fun transientFailure_leavesProblemAsIs() =
            runTest {
                coEvery { apiClient.findBackupFile(TOKEN) } throws IOException("offline")

                manager.sync()

                coVerify(exactly = 0) { settingsRepository.setSyncProblem(any()) }
            }
    }

    @Nested
    inner class ResetRemoteBackup {
        @Test
        fun stampsUploadAsNewContent() =
            runTest {
                givenRemote(LAST_REMOTE)

                assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
                coVerifyOrder {
                    changeTracker.recordChange(any<suspend () -> Unit>())
                    apiClient.uploadBackup(TOKEN, null, ENCRYPTED_LOCAL, LAST_LOCAL)
                }
                coVerify { settingsRepository.setSyncProblem(null) }
            }

        @Test
        fun disabled_whenAnotherProviderSelected() =
            runTest {
                syncProvider.value = SyncProvider.NONE

                assertEquals(SyncResult.Disabled, manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
            }

        @Test
        fun disabled_withoutStoredPassphrase() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
            }

        @Test
        fun consentRequired_isPassedThrough() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(pendingIntent)

                assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun authFailure_reportsFailed() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.Failed("no account")

                assertEquals(SyncResult.Failed("no account"), manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun existingBackup_isDeletedThenRecreated() =
            runTest {
                givenRemote(LAST_REMOTE)

                assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
                coVerifyOrder {
                    apiClient.deleteBackup(TOKEN, FILE_ID)
                    apiClient.uploadBackup(TOKEN, null, ENCRYPTED_LOCAL, LAST_LOCAL)
                    settingsRepository.recordSyncSuccess(localChangedAt = LAST_LOCAL, contentTimestamp = LAST_LOCAL)
                }
                assertPassphraseWiped()
            }

        @Test
        fun duplicateBackups_areAllDeleted() =
            runTest {
                coEvery { apiClient.findBackupFiles(TOKEN) } returns
                    listOf(RemoteBackupFile(FILE_ID, LAST_REMOTE), RemoteBackupFile("duplicate-id", LAST_LOCAL))

                assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
                coVerify {
                    apiClient.deleteBackup(TOKEN, FILE_ID)
                    apiClient.deleteBackup(TOKEN, "duplicate-id")
                }
                verifyUploaded(existingFileId = null, localChangedAt = LAST_LOCAL)
            }

        @Test
        fun missingBackup_skipsDelete() =
            runTest {
                givenRemote(null)

                assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
                verifyUploaded(existingFileId = null, localChangedAt = LAST_LOCAL)
            }

        @Test
        fun error_reportsFailed() =
            runTest {
                givenRemote(LAST_REMOTE)
                coEvery { apiClient.deleteBackup(TOKEN, FILE_ID) } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), manager.resetRemoteBackup())
                coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
                assertPassphraseWiped()
            }
    }

    @Nested
    inner class DeleteRemoteBackup {
        @Test
        fun deletesEveryBackupFile_withoutTouchingTheVault() =
            runTest {
                coEvery { apiClient.findBackupFiles(TOKEN) } returns
                    listOf(RemoteBackupFile(FILE_ID, LAST_REMOTE), RemoteBackupFile("duplicate-id", LAST_LOCAL))

                assertEquals(SyncResult.BackupDeleted, manager.deleteRemoteBackup())
                coVerify {
                    apiClient.deleteBackup(TOKEN, FILE_ID)
                    apiClient.deleteBackup(TOKEN, "duplicate-id")
                }
                coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any(), any()) }
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.getSyncPassphrase() }
            }

        @Test
        fun disabled_whenAnotherProviderSelected() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK

                assertEquals(SyncResult.Disabled, manager.deleteRemoteBackup())
                coVerify(exactly = 0) { authManager.authorize() }
            }

        @Test
        fun consentRequired_isPassedThrough() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(pendingIntent)

                assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.deleteRemoteBackup())
                coVerify(exactly = 0) { apiClient.deleteBackup(any(), any()) }
            }

        @Test
        fun authFailure_reportsFailed() =
            runTest {
                coEvery { authManager.authorize() } returns GoogleDriveAuthResult.Failed("no account")

                assertEquals(SyncResult.Failed("no account"), manager.deleteRemoteBackup())
            }

        @Test
        fun error_reportsFailed() =
            runTest {
                givenRemote(LAST_REMOTE)
                coEvery { apiClient.deleteBackup(TOKEN, FILE_ID) } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), manager.deleteRemoteBackup())
            }
    }

    @Test
    fun signOut_delegatesToAuthManager() =
        runTest {
            manager.signOut()

            coVerify { authManager.signOut() }
        }

    @Test
    fun authorize_delegatesToAuthManager() =
        runTest {
            assertEquals(GoogleDriveAuthResult.Authorized(TOKEN), manager.authorize())
        }

    @Test
    fun hasRemoteBackup_reflectsBackupFile() =
        runTest {
            givenRemote(null)
            assertEquals(false, manager.hasRemoteBackup(TOKEN))

            givenRemote(LAST_REMOTE)
            assertEquals(true, manager.hasRemoteBackup(TOKEN))
        }

    private companion object {
        const val TOKEN = "token"
        const val FILE_ID = "file-id"
        const val NEW_FILE_ID = "new-file-id"
        const val LAST_LOCAL = 1_000L
        const val LAST_REMOTE = 2_000L
        const val MERGED_AT = 3_000L
        val ENCRYPTED_LOCAL = byteArrayOf(1, 2, 3)
        val ENCRYPTED_REMOTE = byteArrayOf(4, 5, 6)

        val localPayload =
            BackupManager.BackupPayload(
                records = listOf(record(id = 1, name = "local")),
                tags = listOf(Tag(id = 1, uuid = "tag-1", name = "work")),
            )
        val remotePayload =
            BackupManager.BackupPayload(
                records = listOf(record(id = 2, name = "remote")),
                tags = listOf(Tag(id = 2, uuid = "tag-2", name = "home")),
            )

        fun record(
            id: Long,
            name: String,
        ) = Record.ofLogin(
            id = id,
            uuid = "uuid-$id",
            created = 0L,
            modified = 0L,
            name = name,
            login = "login",
            secret = "secret",
            comment = "",
        )
    }
}

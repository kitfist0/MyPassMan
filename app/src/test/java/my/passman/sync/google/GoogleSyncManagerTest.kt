package my.passman.sync.google

import android.app.PendingIntent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import my.passman.data.backup.BackupManager
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SyncProvider
import my.passman.data.db.VaultChangeTracker
import my.passman.sync.CloudSync
import my.passman.sync.SyncLock
import my.passman.sync.SyncResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Drive's part of sync: signing in and its file calls. The sync policy itself is CloudSyncTest's. */
class GoogleSyncManagerTest {
    private val lastSyncedLocal = MutableStateFlow<Long?>(LAST_LOCAL)
    private val lastSyncedRemote = MutableStateFlow<Long?>(LAST_REMOTE)
    private val pendingIntent = mockk<PendingIntent>()

    private val changeTracker = mockk<VaultChangeTracker>()
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { syncProvider } returns MutableStateFlow(SyncProvider.GOOGLE_DRIVE)
            every { lastSyncedLocalChangedAt } returns lastSyncedLocal
            every { lastSyncedContentTimestamp } returns lastSyncedRemote
            coEvery { getSyncPassphrase() } answers { "passphrase".toCharArray() }
        }
    private val authManager =
        mockk<GoogleDriveAuthManager>(relaxUnitFun = true) {
            coEvery { authorize() } returns GoogleDriveAuthResult.Authorized(TOKEN)
        }
    private val apiClient = mockk<GoogleDriveApiClient>(relaxUnitFun = true)

    private val manager =
        GoogleSyncManager(
            cloudSync = CloudSync(changeTracker, backupManager, settingsRepository, SyncLock()),
            driveAuthManager = authManager,
            driveApiClient = apiClient,
        )

    @BeforeEach
    fun setUp() {
        coEvery { changeTracker.changedAt() } returns LAST_LOCAL
        coEvery { changeTracker.recordChange(any<suspend () -> Unit>()) } returns Unit
        coEvery { backupManager.exportPayload() } returns BackupManager.BackupPayload(records = emptyList())
        coEvery { backupManager.encryptPayload(any(), any()) } returns ENCRYPTED
        coEvery { backupManager.decryptPayload(ENCRYPTED, any()) } returns BackupManager.BackupPayload(records = emptyList())
        coEvery { apiClient.uploadBackup(TOKEN, any(), ENCRYPTED, any()) } answers {
            RemoteBackupFile(id = secondArg<String?>() ?: "new-file-id", contentTimestamp = arg(3))
        }
        coEvery { apiClient.downloadBackup(TOKEN, FILE_ID) } returns ENCRYPTED
    }

    private fun givenFiles(vararg files: RemoteBackupFile) {
        coEvery { apiClient.findBackupFile(TOKEN) } returns files.maxByOrNull { it.contentTimestamp }
        coEvery { apiClient.findBackupFiles(TOKEN) } returns files.toList()
    }

    @Test
    fun sync_withoutBackup_createsANewFile() =
        runTest {
            givenFiles()

            assertEquals(SyncResult.Uploaded, manager.sync())
            coVerify { apiClient.uploadBackup(TOKEN, null, ENCRYPTED, LAST_LOCAL) }
        }

    @Test
    fun sync_writesOverTheExistingFile() =
        runTest {
            givenFiles(RemoteBackupFile(FILE_ID, LAST_REMOTE))
            coEvery { changeTracker.changedAt() } returns LAST_LOCAL + 1

            assertEquals(SyncResult.Uploaded, manager.sync())
            coVerify { apiClient.uploadBackup(TOKEN, FILE_ID, ENCRYPTED, LAST_LOCAL + 1) }
        }

    @Test
    fun sync_downloadsTheFileByItsId() =
        runTest {
            givenFiles(RemoteBackupFile(FILE_ID, LAST_REMOTE + 1))

            assertEquals(SyncResult.Downloaded, manager.sync())
            coVerify { apiClient.downloadBackup(TOKEN, FILE_ID) }
        }

    @Test
    fun consentRequired_isPassedThrough() =
        runTest {
            coEvery { authManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(pendingIntent)

            assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.sync())
            assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.resetRemoteBackup())
            assertEquals(SyncResult.ConsentRequired(pendingIntent), manager.deleteRemoteBackup())
            coVerify(exactly = 0) { apiClient.findBackupFiles(any()) }
        }

    @Test
    fun authFailure_reportsFailed() =
        runTest {
            coEvery { authManager.authorize() } returns GoogleDriveAuthResult.Failed("no account")

            assertEquals(SyncResult.Failed("no account"), manager.sync())
            assertEquals(SyncResult.Failed("no account"), manager.resetRemoteBackup())
            assertEquals(SyncResult.Failed("no account"), manager.deleteRemoteBackup())
        }

    @Test
    fun reset_deletesEveryFile_thenCreatesANewOne() =
        runTest {
            givenFiles(RemoteBackupFile(FILE_ID, LAST_REMOTE), RemoteBackupFile("duplicate-id", LAST_LOCAL))

            assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
            coVerifyOrder {
                apiClient.deleteBackup(TOKEN, FILE_ID)
                apiClient.deleteBackup(TOKEN, "duplicate-id")
                apiClient.uploadBackup(TOKEN, null, ENCRYPTED, LAST_LOCAL)
            }
        }

    @Test
    fun delete_deletesEveryFile() =
        runTest {
            givenFiles(RemoteBackupFile(FILE_ID, LAST_REMOTE), RemoteBackupFile("duplicate-id", LAST_LOCAL))

            assertEquals(SyncResult.BackupDeleted, manager.deleteRemoteBackup())
            coVerify {
                apiClient.deleteBackup(TOKEN, FILE_ID)
                apiClient.deleteBackup(TOKEN, "duplicate-id")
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
            givenFiles()
            assertEquals(false, manager.hasRemoteBackup(TOKEN))

            givenFiles(RemoteBackupFile(FILE_ID, LAST_REMOTE))
            assertEquals(true, manager.hasRemoteBackup(TOKEN))
        }

    private companion object {
        const val TOKEN = "token"
        const val FILE_ID = "file-id"
        const val LAST_LOCAL = 1_000L
        const val LAST_REMOTE = 2_000L
        val ENCRYPTED = byteArrayOf(1, 2, 3)
    }
}

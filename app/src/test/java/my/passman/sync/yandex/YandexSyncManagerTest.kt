package my.passman.sync.yandex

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

/** Yandex Disk's part of sync: signing in, its file calls and its expired logins. The sync policy itself is CloudSyncTest's. */
class YandexSyncManagerTest {
    private val changeTracker = mockk<VaultChangeTracker>()
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { syncProvider } returns MutableStateFlow(SyncProvider.YANDEX_DISK)
            every { lastSyncedLocalChangedAt } returns MutableStateFlow(LAST_LOCAL)
            every { lastSyncedContentTimestamp } returns MutableStateFlow(LAST_REMOTE)
            coEvery { getSyncPassphrase() } answers { "passphrase".toCharArray() }
        }
    private val authManager =
        mockk<YandexAuthManager> {
            coEvery { authorize() } returns YandexAuthResult.Authorized(TOKEN)
        }
    private val apiClient = mockk<YandexDiskApiClient>(relaxUnitFun = true)

    private val manager =
        YandexSyncManager(
            cloudSync = CloudSync(changeTracker, backupManager, settingsRepository, SyncLock()),
            yandexAuthManager = authManager,
            yandexDiskApiClient = apiClient,
        )

    @BeforeEach
    fun setUp() {
        coEvery { changeTracker.changedAt() } returns LAST_LOCAL
        coEvery { changeTracker.recordChange(any<suspend () -> Unit>()) } returns Unit
        coEvery { backupManager.exportPayload() } returns BackupManager.BackupPayload(records = emptyList())
        coEvery { backupManager.encryptPayload(any(), any()) } returns ENCRYPTED
        coEvery { backupManager.decryptPayload(ENCRYPTED, any()) } returns BackupManager.BackupPayload(records = emptyList())
        coEvery { apiClient.uploadBackup(TOKEN, ENCRYPTED, any()) } answers { RemoteYandexFile(PATH, thirdArg()) }
        coEvery { apiClient.downloadBackup(TOKEN) } returns ENCRYPTED
    }

    private fun givenRemote(contentTimestamp: Long?) {
        coEvery { apiClient.findBackupFile(TOKEN) } returns contentTimestamp?.let { RemoteYandexFile(PATH, it) }
    }

    @Test
    fun sync_uploadsToTheAppFolder() =
        runTest {
            givenRemote(LAST_REMOTE)
            coEvery { changeTracker.changedAt() } returns LAST_LOCAL + 1

            assertEquals(SyncResult.Uploaded, manager.sync())
            coVerify { apiClient.uploadBackup(TOKEN, ENCRYPTED, LAST_LOCAL + 1) }
        }

    @Test
    fun sync_downloadsFromTheAppFolder() =
        runTest {
            givenRemote(LAST_REMOTE + 1)

            assertEquals(SyncResult.Downloaded, manager.sync())
            coVerify { apiClient.downloadBackup(TOKEN) }
        }

    @Test
    fun loginRequired_isPassedThrough() =
        runTest {
            coEvery { authManager.authorize() } returns YandexAuthResult.LoginRequired

            assertEquals(SyncResult.LoginRequired, manager.sync())
            assertEquals(SyncResult.LoginRequired, manager.resetRemoteBackup())
            assertEquals(SyncResult.LoginRequired, manager.deleteRemoteBackup())
            coVerify(exactly = 0) { apiClient.findBackupFile(any()) }
            coVerify(exactly = 0) { apiClient.deleteBackup(any()) }
        }

    @Test
    fun rejectedToken_requiresLoginInsteadOfRetrying() =
        runTest {
            coEvery { apiClient.findBackupFile(TOKEN) } throws YandexUnauthorizedException()
            coEvery { apiClient.deleteBackup(TOKEN) } throws YandexUnauthorizedException()

            assertEquals(SyncResult.LoginRequired, manager.sync())
            assertEquals(SyncResult.LoginRequired, manager.resetRemoteBackup())
            assertEquals(SyncResult.LoginRequired, manager.deleteRemoteBackup())
            coVerify(exactly = 0) { apiClient.uploadBackup(any(), any(), any()) }
        }

    @Test
    fun reset_deletesTheFile_thenUploadsANewOne() =
        runTest {
            assertEquals(SyncResult.Uploaded, manager.resetRemoteBackup())
            coVerifyOrder {
                apiClient.deleteBackup(TOKEN)
                apiClient.uploadBackup(TOKEN, ENCRYPTED, LAST_LOCAL)
            }
        }

    @Test
    fun delete_deletesTheFile() =
        runTest {
            assertEquals(SyncResult.BackupDeleted, manager.deleteRemoteBackup())
            coVerify { apiClient.deleteBackup(TOKEN) }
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
        const val PATH = "app:/backup.pman"
        const val LAST_LOCAL = 1_000L
        const val LAST_REMOTE = 2_000L
        val ENCRYPTED = byteArrayOf(1, 2, 3)
    }
}

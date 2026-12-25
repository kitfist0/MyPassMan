package my.passman.sync

import android.app.PendingIntent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import my.passman.data.backup.BackupManager
import my.passman.data.backup.NewerBackupFormatException
import my.passman.data.record.Record
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider
import my.passman.data.tag.Tag
import my.passman.data.db.VaultChangeTracker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.IOException
import javax.crypto.AEADBadTagException

/** The sync policy every cloud shares; each provider's own test covers only its sign-in and file calls. */
class CloudSyncTest {
    private data class TestBackup(
        override val contentTimestamp: Long,
    ) : RemoteBackup

    /** An error only this provider knows, which it turns into a result of its own. */
    private class ProviderException : IOException("provider error")

    private val syncProvider = MutableStateFlow(SyncProvider.GOOGLE_DRIVE)
    private val lastSyncedLocal = MutableStateFlow<Long?>(LAST_LOCAL)
    private val lastSyncedRemote = MutableStateFlow<Long?>(LAST_REMOTE)
    private val passphrase = "passphrase".toCharArray()
    private val pendingIntent = mockk<PendingIntent>()

    private val changeTracker = mockk<VaultChangeTracker>()
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { syncProvider } returns this@CloudSyncTest.syncProvider
            every { lastSyncedLocalChangedAt } returns lastSyncedLocal
            every { lastSyncedContentTimestamp } returns lastSyncedRemote
            coEvery { getSyncPassphrase() } returns passphrase
        }
    private val store = mockk<BackupStore<TestBackup>>(relaxUnitFun = true)
    private var access: CloudAccess<TestBackup> = CloudAccess.Granted(store)
    private var opened = 0
    private val backend =
        object : CloudBackend<TestBackup> {
            override val provider = SyncProvider.GOOGLE_DRIVE

            override suspend fun open(): CloudAccess<TestBackup> = access.also { opened++ }

            override fun resultFor(error: Throwable): SyncResult? = SyncResult.LoginRequired.takeIf { error is ProviderException }
        }

    private val cloudSync = CloudSync(changeTracker, backupManager, settingsRepository, SyncLock())

    @BeforeEach
    fun setUp() {
        coEvery { changeTracker.changedAt() } returns LAST_LOCAL
        coEvery { changeTracker.recordChange(any<suspend () -> Unit>()) } returns Unit
        coEvery { backupManager.exportPayload() } returns localPayload
        coEvery { backupManager.encryptPayload(localPayload, any()) } returns ENCRYPTED_LOCAL
        coEvery { backupManager.decryptPayload(ENCRYPTED_REMOTE, any()) } returns remotePayload
        coEvery { store.upload(any(), ENCRYPTED_LOCAL, any()) } answers { TestBackup(thirdArg()) }
        coEvery { store.download(any()) } returns ENCRYPTED_REMOTE
    }

    private fun givenRemote(contentTimestamp: Long?): TestBackup? =
        contentTimestamp?.let { TestBackup(it) }.also { coEvery { store.find() } returns it }

    private fun assertPassphraseWiped() = assertTrue(passphrase.all { it == '\u0000' })

    private fun verifyUploaded(
        replacing: TestBackup?,
        localChangedAt: Long,
    ) {
        coVerify(exactly = 1) { store.upload(replacing, ENCRYPTED_LOCAL, localChangedAt) }
        coVerify(exactly = 0) { store.download(any()) }
        coVerify { settingsRepository.recordSyncSuccess(localChangedAt = localChangedAt, contentTimestamp = localChangedAt) }
    }

    private fun verifyDownloaded(remoteTimestamp: Long) {
        coVerify(exactly = 0) { store.upload(any(), any(), any()) }
        coVerifyOrder {
            backupManager.replaceVault(remotePayload, changedAt = remoteTimestamp, expectedChangedAt = any())
            settingsRepository.recordSyncSuccess(localChangedAt = remoteTimestamp, contentTimestamp = remoteTimestamp)
        }
    }

    private fun verifyMerged(remote: TestBackup) {
        coVerifyOrder {
            backupManager.decryptPayload(ENCRYPTED_REMOTE, any())
            backupManager.mergeVault(remotePayload)
            store.upload(remote, ENCRYPTED_LOCAL, MERGED_AT)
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

                assertEquals(SyncResult.Disabled, cloudSync.sync(backend))
                assertEquals(0, opened)
            }

        @Test
        fun disabled_withoutStoredPassphrase() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, cloudSync.sync(backend))
                assertEquals(0, opened)
            }

        @Test
        fun refusedAccess_isPassedThrough() =
            runTest {
                access = CloudAccess.Refused(SyncResult.ConsentRequired(pendingIntent))

                assertEquals(SyncResult.ConsentRequired(pendingIntent), cloudSync.sync(backend))
                coVerify(exactly = 0) { store.find() }
                assertPassphraseWiped()
            }

        @Test
        fun noRemoteBackup_uploadsANewOne() =
            runTest {
                givenRemote(null)

                assertEquals(SyncResult.Uploaded, cloudSync.sync(backend))
                verifyUploaded(replacing = null, localChangedAt = LAST_LOCAL)
                assertPassphraseWiped()
            }

        @Test
        fun nothingChanged_isUpToDate() =
            runTest {
                givenRemote(LAST_REMOTE)

                assertEquals(SyncResult.UpToDate, cloudSync.sync(backend))
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
                coVerify(exactly = 0) { store.download(any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun onlyLocalChanged_replacesTheBackup() =
            runTest {
                val remote = givenRemote(LAST_REMOTE)
                coEvery { changeTracker.changedAt() } returns LAST_LOCAL + 1

                assertEquals(SyncResult.Uploaded, cloudSync.sync(backend))
                verifyUploaded(replacing = remote, localChangedAt = LAST_LOCAL + 1)
            }

        @Test
        fun onlyRemoteChanged_replacesLocalData() =
            runTest {
                givenRemote(LAST_REMOTE + 1)

                assertEquals(SyncResult.Downloaded, cloudSync.sync(backend))
                verifyDownloaded(LAST_REMOTE + 1)
                assertPassphraseWiped()
            }

        @Test
        fun bothChanged_localNewer_mergesBackupAndUploadsResult() =
            runTest {
                val remote = givenRemote(LAST_REMOTE + 1)!!
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 2, MERGED_AT)

                assertEquals(SyncResult.Merged, cloudSync.sync(backend))
                verifyMerged(remote)
            }

        @Test
        fun bothChanged_remoteNewer_mergesBackupAndUploadsResult() =
            runTest {
                val remote = givenRemote(LAST_REMOTE + 2)!!
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 1, MERGED_AT)

                assertEquals(SyncResult.Merged, cloudSync.sync(backend))
                verifyMerged(remote)
            }

        @Test
        fun bothChanged_remoteUnderAnotherPassphrase_isNotOverwritten() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { changeTracker.changedAt() } returns LAST_REMOTE + 2
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, cloudSync.sync(backend))
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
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

                assertEquals(SyncResult.Failed("The vault changed during sync"), cloudSync.sync(backend))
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

                assertEquals(SyncResult.Downloaded, cloudSync.sync(backend))
                verifyDownloaded(LAST_REMOTE)
            }

        @Test
        fun freshInstall_withoutRemoteBackup_uploadsEmptyVault() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(null)
                coEvery { changeTracker.changedAt() } returns 0L

                assertEquals(SyncResult.Uploaded, cloudSync.sync(backend))
                verifyUploaded(replacing = null, localChangedAt = 0L)
            }

        @Test
        fun firstLink_withLocalData_mergesBackupAndUploadsResult() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                val remote = givenRemote(LAST_REMOTE)!!
                // Local is "newer" — newer-wins would have overwritten the backup without reading it.
                coEvery { changeTracker.changedAt() } returnsMany listOf(LAST_REMOTE + 1, MERGED_AT)

                assertEquals(SyncResult.Merged, cloudSync.sync(backend))
                verifyMerged(remote)
            }

        @Test
        fun firstLink_wrongPassphrase_leavesBackupUntouched() =
            runTest {
                lastSyncedLocal.value = null
                lastSyncedRemote.value = null
                givenRemote(LAST_REMOTE)
                coEvery { changeTracker.changedAt() } returns LAST_REMOTE + 1
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, cloudSync.sync(backend))
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun wrongPassphrase_reportsInvalidPassphrase_andKeepsLocalData() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                assertEquals(SyncResult.InvalidPassphrase, cloudSync.sync(backend))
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

                assertEquals(SyncResult.AppUpdateRequired, cloudSync.sync(backend))
                coVerify(exactly = 0) { backupManager.mergeVault(any()) }
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                coVerify { settingsRepository.setSyncProblem(SyncProblem.APP_UPDATE_REQUIRED) }
                assertPassphraseWiped()
            }

        @Test
        fun networkError_reportsFailed() =
            runTest {
                coEvery { store.find() } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), cloudSync.sync(backend))
                coVerify(exactly = 0) { settingsRepository.recordSyncSuccess(any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun providerError_takesTheProvidersResult() =
            runTest {
                coEvery { store.find() } throws ProviderException()

                assertEquals(SyncResult.LoginRequired, cloudSync.sync(backend))
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun uploadError_doesNotRecordSuccess() =
            runTest {
                givenRemote(null)
                coEvery { store.upload(any(), any(), any()) } throws IOException("quota")

                assertEquals(SyncResult.Failed("quota"), cloudSync.sync(backend))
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

                cloudSync.sync(backend)

                coVerify { settingsRepository.setSyncProblem(null) }
            }

        @Test
        fun wrongPassphrase_isRecorded() =
            runTest {
                givenRemote(LAST_REMOTE + 1)
                coEvery { backupManager.decryptPayload(any(), any()) } throws AEADBadTagException("tag mismatch")

                cloudSync.sync(backend)

                coVerify { settingsRepository.setSyncProblem(SyncProblem.INVALID_PASSPHRASE) }
            }

        @Test
        fun unavailablePassphrase_isRecorded() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, cloudSync.sync(backend))
                coVerify { settingsRepository.setSyncProblem(SyncProblem.PASSPHRASE_UNAVAILABLE) }
            }

        @Test
        fun authRequired_isRecorded() =
            runTest {
                access = CloudAccess.Refused(SyncResult.ConsentRequired(pendingIntent))

                cloudSync.sync(backend)

                coVerify { settingsRepository.setSyncProblem(SyncProblem.AUTH_REQUIRED) }
            }

        @Test
        fun transientFailure_leavesProblemAsIs() =
            runTest {
                coEvery { store.find() } throws IOException("offline")

                cloudSync.sync(backend)

                coVerify(exactly = 0) { settingsRepository.setSyncProblem(any()) }
            }
    }

    @Nested
    inner class ResetRemoteBackup {
        @Test
        fun deletesTheBackup_thenUploadsANewOne_stampedAsNewContent() =
            runTest {
                givenRemote(LAST_REMOTE)

                assertEquals(SyncResult.Uploaded, cloudSync.resetRemoteBackup(backend))
                coVerifyOrder {
                    store.deleteAll()
                    changeTracker.recordChange(any<suspend () -> Unit>())
                    store.upload(null, ENCRYPTED_LOCAL, LAST_LOCAL)
                    settingsRepository.recordSyncSuccess(localChangedAt = LAST_LOCAL, contentTimestamp = LAST_LOCAL)
                }
                coVerify { settingsRepository.setSyncProblem(null) }
                assertPassphraseWiped()
            }

        @Test
        fun disabled_whenAnotherProviderSelected() =
            runTest {
                syncProvider.value = SyncProvider.NONE

                assertEquals(SyncResult.Disabled, cloudSync.resetRemoteBackup(backend))
                assertEquals(0, opened)
            }

        @Test
        fun disabled_withoutStoredPassphrase() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null

                assertEquals(SyncResult.Disabled, cloudSync.resetRemoteBackup(backend))
                assertEquals(0, opened)
            }

        @Test
        fun refusedAccess_isPassedThrough() =
            runTest {
                access = CloudAccess.Refused(SyncResult.ConsentRequired(pendingIntent))

                assertEquals(SyncResult.ConsentRequired(pendingIntent), cloudSync.resetRemoteBackup(backend))
                coVerify(exactly = 0) { store.deleteAll() }
                assertPassphraseWiped()
            }

        @Test
        fun error_reportsFailed_withoutUploading() =
            runTest {
                coEvery { store.deleteAll() } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), cloudSync.resetRemoteBackup(backend))
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
                assertPassphraseWiped()
            }

        @Test
        fun providerError_takesTheProvidersResult() =
            runTest {
                coEvery { store.deleteAll() } throws ProviderException()

                assertEquals(SyncResult.LoginRequired, cloudSync.resetRemoteBackup(backend))
            }
    }

    @Nested
    inner class DeleteRemoteBackup {
        @Test
        fun deletesTheBackup_withoutTouchingTheVault() =
            runTest {
                assertEquals(SyncResult.BackupDeleted, cloudSync.deleteRemoteBackup(backend))
                coVerify { store.deleteAll() }
                coVerify(exactly = 0) { store.upload(any(), any(), any()) }
                coVerify(exactly = 0) { backupManager.replaceVault(any(), any(), any()) }
                coVerify(exactly = 0) { settingsRepository.getSyncPassphrase() }
            }

        @Test
        fun disabled_whenAnotherProviderSelected() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK

                assertEquals(SyncResult.Disabled, cloudSync.deleteRemoteBackup(backend))
                assertEquals(0, opened)
            }

        @Test
        fun refusedAccess_isPassedThrough() =
            runTest {
                access = CloudAccess.Refused(SyncResult.ConsentRequired(pendingIntent))

                assertEquals(SyncResult.ConsentRequired(pendingIntent), cloudSync.deleteRemoteBackup(backend))
                coVerify(exactly = 0) { store.deleteAll() }
            }

        @Test
        fun error_reportsFailed() =
            runTest {
                coEvery { store.deleteAll() } throws IOException("offline")

                assertEquals(SyncResult.Failed("offline"), cloudSync.deleteRemoteBackup(backend))
            }

        @Test
        fun providerError_takesTheProvidersResult() =
            runTest {
                coEvery { store.deleteAll() } throws ProviderException()

                assertEquals(SyncResult.LoginRequired, cloudSync.deleteRemoteBackup(backend))
            }
    }

    private companion object {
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

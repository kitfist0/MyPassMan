package my.passman.ui.screens.settings

import android.app.PendingIntent
import android.content.Intent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import my.passman.R
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider
import my.passman.sync.SyncResult
import my.passman.sync.SyncScheduler
import my.passman.sync.google.GoogleDriveAuthResult
import my.passman.sync.google.GoogleSyncManager
import my.passman.sync.yandex.YandexAuthManager
import my.passman.sync.yandex.YandexAuthResult
import my.passman.sync.yandex.YandexLoginResult
import my.passman.sync.yandex.YandexSyncManager
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import my.passman.ui.screens.settings.SyncSettingsViewModel.SyncSettingsEvent
import my.passman.ui.textOf
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SyncSettingsViewModelTest {
    private val syncProvider = MutableStateFlow(SyncProvider.NONE)
    private val syncAccountEmail = MutableStateFlow<String?>(null)
    private val lastSyncedAt = MutableStateFlow<Long?>(null)
    private val syncProblem = MutableStateFlow<SyncProblem?>(null)
    private val pinHash = MutableStateFlow<String?>(null)

    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { syncProvider } returns this@SyncSettingsViewModelTest.syncProvider
            every { syncAccountEmail } returns this@SyncSettingsViewModelTest.syncAccountEmail
            every { lastSyncedAt } returns this@SyncSettingsViewModelTest.lastSyncedAt
            every { syncProblem } returns this@SyncSettingsViewModelTest.syncProblem
            every { pinHash } returns this@SyncSettingsViewModelTest.pinHash
            coEvery { setSyncAccount(any(), any()) } answers {
                this@SyncSettingsViewModelTest.syncProvider.value = firstArg()
                this@SyncSettingsViewModelTest.syncAccountEmail.value = secondArg()
            }
            coEvery { setSyncAccountEmail(any(), any()) } answers {
                if (this@SyncSettingsViewModelTest.syncProvider.value == firstArg()) {
                    this@SyncSettingsViewModelTest.syncAccountEmail.value = secondArg()
                }
            }
        }
    private val googleSyncManager = mockk<GoogleSyncManager>(relaxUnitFun = true)
    private val yandexSyncManager = mockk<YandexSyncManager>()
    private val yandexLoginIntent = mockk<Intent>()
    private val yandexAuthManager =
        mockk<YandexAuthManager>(relaxUnitFun = true) {
            every { loginIntent } returns yandexLoginIntent
        }
    private val syncScheduler = mockk<SyncScheduler>(relaxUnitFun = true)
    private val eventBus = AppEventBus()

    private val consentIntent = mockk<PendingIntent>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        coEvery { googleSyncManager.getAccountEmail(any()) } returns "user@gmail.com"
        coEvery { yandexSyncManager.getAccountEmail(any()) } returns "user@yandex.ru"
        coEvery { googleSyncManager.hasRemoteBackup(any()) } returns false
        coEvery { yandexSyncManager.hasRemoteBackup(any()) } returns false
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Creates the view model and keeps [SyncSettingsViewModel.uiState] subscribed, as the screen does. */
    private fun TestScope.viewModel(): SyncSettingsViewModel {
        val vm =
            SyncSettingsViewModel(
                settingsRepository,
                googleSyncManager,
                yandexSyncManager,
                yandexAuthManager,
                syncScheduler,
                eventBus,
            )
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm
    }

    private val SyncSettingsViewModel.state get() = uiState.value

    private fun <T> ReceiveChannel<T>.drain(): List<T> = generateSequence { tryReceive().getOrNull() }.toList()

    private fun toasts() = eventBus.events.drain().map { (it as AppEvent.ShowToast).text }

    private fun toast(
        resId: Int,
        vararg args: Any,
    ) = listOf(textOf(resId, *args))

    @Nested
    inner class AccountEmail {
        @Test
        fun existingYandexAccount_withoutStoredEmail_loadsIt() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")

                val vm = viewModel()

                coVerify { yandexSyncManager.getAccountEmail("token") }
                assertEquals("user@yandex.ru", vm.state.syncAccountEmail)
            }

        @Test
        fun existingGoogleAccount_withoutStoredEmail_loadsIt() =
            runTest {
                syncProvider.value = SyncProvider.GOOGLE_DRIVE
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")

                val vm = viewModel()

                coVerify { googleSyncManager.getAccountEmail("token") }
                assertEquals("user@gmail.com", vm.state.syncAccountEmail)
            }

        @Test
        fun storedEmail_doesNotRequestAccountAgain() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK
                syncAccountEmail.value = "saved@yandex.ru"

                val vm = viewModel()

                coVerify(exactly = 0) { yandexAuthManager.authorize() }
                assertEquals("saved@yandex.ru", vm.state.syncAccountEmail)
            }
    }

    @Nested
    inner class SyncSetup {
        @Test
        fun google_authorized_asksPassphraseThenEnablesAndSyncs() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                coVerify {
                    settingsRepository.setSyncPassphrase("phrase-2026")
                    settingsRepository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, "user@gmail.com")
                    syncScheduler.enablePeriodicSync()
                    googleSyncManager.sync()
                }
                assertEquals(toast(R.string.sync_uploaded), toasts())
            }

        @Test
        fun google_emailUnavailable_stillEnablesSyncWithoutEmail() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.getAccountEmail("token") } throws IOException("profile unavailable")
                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify { settingsRepository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, null) }
                assertNull(vm.state.syncAccountEmail)
                assertEquals(SyncProvider.GOOGLE_DRIVE, vm.state.syncProvider)
            }

        @Test
        fun google_consentRequired_thenGranted_asksPassphrase() =
            runTest {
                coEvery { googleSyncManager.authorize() } returnsMany
                    listOf(
                        GoogleDriveAuthResult.ConsentRequired(consentIntent),
                        GoogleDriveAuthResult.Authorized("token"),
                    )
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                assertEquals(listOf(SyncSettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
                assertFalse(vm.state.showSyncPassphraseDialog)

                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                coVerify(exactly = 0) { googleSyncManager.sync() }
            }

        @Test
        fun google_consentDenied_abortsSetup() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(consentIntent)
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                assertEquals(toast(R.string.google_drive_access_denied), toasts())
                coVerify(exactly = 0) { googleSyncManager.sync() }
            }

        @Test
        fun google_authFailed_showsError() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Failed("no network")
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                assertEquals(toast(R.string.google_sign_in_failed, "no network"), toasts())
            }

        @Test
        fun yandex_authorized_asksPassphraseThenEnablesAndSyncs() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify {
                    settingsRepository.setSyncAccount(SyncProvider.YANDEX_DISK, "user@yandex.ru")
                    yandexSyncManager.sync()
                }
                assertEquals(toast(R.string.sync_uploaded), toasts())
            }

        @Test
        fun yandex_emailUnavailable_stillEnablesSyncWithoutEmail() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.getAccountEmail("token") } throws IOException("profile unavailable")
                coEvery { yandexSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify { settingsRepository.setSyncAccount(SyncProvider.YANDEX_DISK, null) }
                assertNull(vm.state.syncAccountEmail)
                assertEquals(SyncProvider.YANDEX_DISK, vm.state.syncProvider)
            }

        @Test
        fun yandex_loginRequired_thenToken_asksPassphrase() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.LoginRequired
                every { yandexAuthManager.parseLoginResult(null) } returns YandexLoginResult.Authorized("token")
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()
                assertEquals(listOf(SyncSettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())

                vm.onYandexLoginResult(null)
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                coVerify { yandexAuthManager.saveToken("token") }
                coVerify(exactly = 0) { yandexSyncManager.sync() }
            }

        @Test
        fun yandex_loginCancelled_abortsSelection() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.LoginRequired
                every { yandexAuthManager.parseLoginResult(null) } returns YandexLoginResult.Cancelled
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()
                vm.events.drain()

                vm.onYandexLoginResult(null)
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                verify(exactly = 0) { syncScheduler.disablePeriodicSync() }
            }

        @Test
        fun yandex_loginFailed_showsError() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.LoginRequired
                every { yandexAuthManager.parseLoginResult(null) } returns YandexLoginResult.Failed
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()
                vm.events.drain()

                vm.onYandexLoginResult(null)
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                assertEquals(toast(R.string.yandex_sign_in_failed), toasts())
            }

        @Test
        fun dismissSyncPassphraseDialog_hidesIt() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
            }

        @Test
        fun syncFailureDuringSetup_rollsBackSync() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.Failed("boom")
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.sync_error, "boom"), toasts())
            }

        @Test
        fun backupFromNewerAppDuringSetup_rollsBackSync_andAsksToUpdate() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.AppUpdateRequired
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.sync_problem_app_update_required), toasts())
            }

        @Test
        fun noRemoteBackup_asksForNewPassphrase() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.NEW, vm.state.syncPassphraseMode)
            }

        @Test
        fun google_remoteBackupExists_asksForItsPassphrase() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.hasRemoteBackup("token") } returns true
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.EXISTING, vm.state.syncPassphraseMode)
                assertFalse(vm.state.isSyncPassphraseWrong)
            }

        @Test
        fun yandex_remoteBackupExists_asksForItsPassphrase() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.hasRemoteBackup("token") } returns true
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()

                assertEquals(SyncPassphraseMode.EXISTING, vm.state.syncPassphraseMode)
            }

        @Test
        fun remoteBackupLookupFails_fallsBackToNewPassphrase() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.hasRemoteBackup("token") } throws IOException("offline")
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.NEW, vm.state.syncPassphraseMode)
            }

        @Test
        fun mergedWithExistingBackup_showsToast() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.hasRemoteBackup("token") } returns true
                coEvery { googleSyncManager.sync() } returns SyncResult.Merged
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("old phrase 2026")
                advanceUntilIdle()

                assertEquals(toast(R.string.sync_merged), toasts())
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }

        @Test
        fun wrongPassphraseDuringSetup_asksAgainWithoutOfferingReset() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.hasRemoteBackup("token") } returns true
                coEvery { googleSyncManager.sync() } returns SyncResult.InvalidPassphrase
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("wrong")
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.EXISTING, vm.state.syncPassphraseMode)
                assertTrue(vm.state.isSyncPassphraseWrong)
                verify(exactly = 0) { syncScheduler.enablePeriodicSync() }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }

        @Test
        fun weakNewPassphrase_isRefused_andTheDialogStays() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                assertFalse(vm.checkSyncPassphrase("phrase").isAcceptable)

                vm.enableSync("phrase")
                advanceUntilIdle()

                assertTrue(vm.state.showSyncPassphraseDialog)
                coVerify(exactly = 0) { settingsRepository.setSyncPassphrase(any()) }
                coVerify(exactly = 0) { googleSyncManager.sync() }
            }

        @Test
        fun wrongPassphraseDuringSetup_thenRightOne_merges() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returnsMany listOf(SyncResult.InvalidPassphrase, SyncResult.Merged)
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                vm.enableSync("wrong-2026")
                advanceUntilIdle()

                vm.enableSync("right")
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                assertFalse(vm.state.isSyncPassphraseWrong)
                coVerify { settingsRepository.setSyncPassphrase("right") }
                coVerify(exactly = 2) { settingsRepository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, "user@gmail.com") }
                verify(exactly = 1) { syncScheduler.enablePeriodicSync() }
                assertEquals(toast(R.string.sync_merged), toasts())
            }

        @Test
        fun wrongPassphraseDuringSetup_thenCancel_rollsBackSync() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.InvalidPassphrase
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                vm.enableSync("wrong-2026")
                advanceUntilIdle()

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                coVerify { settingsRepository.clearSyncState() }
            }

        @Test
        fun forgotPassphrase_replacesBackupWithNewPassphrase() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.hasRemoteBackup("token") } returns true
                coEvery { yandexSyncManager.resetRemoteBackup() } returns SyncResult.Uploaded
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()

                vm.onForgotSyncPassphrase()
                advanceUntilIdle()
                assertEquals(SyncPassphraseMode.REPLACE, vm.state.syncPassphraseMode)
                vm.enableSync("new phrase 2026")
                advanceUntilIdle()

                coVerify {
                    settingsRepository.setSyncPassphrase("new phrase 2026")
                    settingsRepository.setSyncAccount(SyncProvider.YANDEX_DISK, "user@yandex.ru")
                    yandexSyncManager.resetRemoteBackup()
                }
                coVerify(exactly = 0) { yandexSyncManager.sync() }
                assertEquals(toast(R.string.reset_backup_success), toasts())
            }

        @Test
        fun setup_pausesBackgroundSyncUntilFirstSyncSucceeds() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.ConsentRequired(consentIntent)
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                verify(exactly = 0) { syncScheduler.enablePeriodicSync() }

                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                verify(exactly = 1) { syncScheduler.enablePeriodicSync() }
            }

        @Test
        fun switchingFromGoogleToYandex_revokesDriveAccess() =
            runTest {
                syncProvider.value = SyncProvider.GOOGLE_DRIVE
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify(exactly = 1) { googleSyncManager.signOut() }
                coVerify { settingsRepository.setSyncAccount(SyncProvider.YANDEX_DISK, "user@yandex.ru") }
            }

        @Test
        fun reconnectingGoogle_keepsDriveAccess() =
            runTest {
                syncProvider.value = SyncProvider.GOOGLE_DRIVE
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.Merged
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify(exactly = 0) { googleSyncManager.signOut() }
            }

        @Test
        fun forgotPassphrase_resetFails_rollsBackSync() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.resetRemoteBackup() } returns SyncResult.Failed("quota")
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                vm.onForgotSyncPassphrase()
                vm.enableSync("new phrase 2026")
                advanceUntilIdle()

                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.reset_backup_error, "quota"), toasts())
            }
    }

    @Nested
    inner class DisableSync {
        @Test
        fun fromGoogle_signsOutAndClearsState() =
            runTest {
                syncProvider.value = SyncProvider.GOOGLE_DRIVE
                val vm = viewModel()

                vm.confirmDisableSync()
                advanceUntilIdle()

                coVerify { googleSyncManager.signOut() }
                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
            }

        @Test
        fun fromYandex_clearsState() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK
                val vm = viewModel()

                vm.confirmDisableSync()
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
            }

        @Test
        fun whenNotEnabled_onlyClearsState() =
            runTest {
                val vm = viewModel()

                vm.confirmDisableSync()
                advanceUntilIdle()

                coVerify(exactly = 0) { googleSyncManager.signOut() }
                coVerify { settingsRepository.clearSyncState() }
            }
    }

    @Nested
    inner class SyncNow {
        private fun TestScope.syncWith(result: SyncResult): SyncSettingsViewModel {
            syncProvider.value = SyncProvider.YANDEX_DISK
            coEvery { yandexSyncManager.sync() } returns result
            return viewModel().also {
                it.syncNow()
                advanceUntilIdle()
            }
        }

        @Test
        fun downloaded_showsToast() =
            runTest {
                syncWith(SyncResult.Downloaded)

                assertEquals(toast(R.string.sync_downloaded), toasts())
            }

        @Test
        fun merged_showsToast() =
            runTest {
                syncWith(SyncResult.Merged)

                assertEquals(toast(R.string.sync_merged), toasts())
            }

        @Test
        fun upToDate_showsToast() =
            runTest {
                syncWith(SyncResult.UpToDate)

                assertEquals(toast(R.string.sync_up_to_date), toasts())
            }

        @Test
        fun usesGoogleWhenSelected() =
            runTest {
                syncProvider.value = SyncProvider.GOOGLE_DRIVE
                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.syncNow()
                advanceUntilIdle()

                assertEquals(toast(R.string.sync_uploaded), toasts())
            }

        @Test
        fun withoutProvider_doesNothing() =
            runTest {
                val vm = viewModel()

                vm.syncNow()
                advanceUntilIdle()

                assertTrue(toasts().isEmpty())
                coVerify(exactly = 0) { googleSyncManager.sync() }
                coVerify(exactly = 0) { yandexSyncManager.sync() }
            }

        @Test
        fun invalidPassphrase_asksForTheBackupPassphrase() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                coEvery { yandexSyncManager.hasRemoteBackup("token") } returns true

                val vm = syncWith(SyncResult.InvalidPassphrase)

                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.EXISTING, vm.state.syncPassphraseMode)
            }

        @Test
        fun loginRequired_requestsYandexLogin() =
            runTest {
                val vm = syncWith(SyncResult.LoginRequired)

                assertEquals(listOf(SyncSettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())
            }

        @Test
        fun yandexTokenOutsideSetup_retriesSync() =
            runTest {
                val vm = syncWith(SyncResult.LoginRequired)
                coEvery { yandexSyncManager.sync() } returns SyncResult.Uploaded

                vm.onYandexTokenReceived("token")
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                assertEquals(toast(R.string.sync_uploaded), toasts())
            }

        @Test
        fun consentRequired_requestsConsentAndRetriesWhenGranted() =
            runTest {
                val vm = syncWith(SyncResult.ConsentRequired(consentIntent))
                assertEquals(listOf(SyncSettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
                coEvery { yandexSyncManager.sync() } returns SyncResult.Downloaded

                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                assertEquals(toast(R.string.sync_downloaded), toasts())
            }

        @Test
        fun consentDeniedOutsideSetup_keepsSyncEnabled() =
            runTest {
                val vm = syncWith(SyncResult.ConsentRequired(consentIntent))

                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()

                assertEquals(toast(R.string.google_drive_access_denied), toasts())
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }

        @Test
        fun backupFromNewerAppOutsideSetup_keepsSyncEnabled_andAsksToUpdate() =
            runTest {
                syncWith(SyncResult.AppUpdateRequired)

                assertEquals(toast(R.string.sync_problem_app_update_required), toasts())
                verify(exactly = 0) { syncScheduler.disablePeriodicSync() }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }

        @Test
        fun failureOutsideSetup_keepsSyncEnabled() =
            runTest {
                syncWith(SyncResult.Failed("timeout"))

                assertEquals(toast(R.string.sync_error, "timeout"), toasts())
                verify(exactly = 0) { syncScheduler.disablePeriodicSync() }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }
    }

    @Nested
    inner class ResetBackup {
        /** Goes through setup's "Forgot the passphrase?" path, the only way to reset the backup. */
        private fun TestScope.resetWith(
            provider: SyncProvider,
            result: SyncResult,
        ): SyncSettingsViewModel {
            coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
            coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
            coEvery { googleSyncManager.hasRemoteBackup("token") } returns true
            coEvery { yandexSyncManager.hasRemoteBackup("token") } returns true
            coEvery { googleSyncManager.resetRemoteBackup() } returns result
            coEvery { yandexSyncManager.resetRemoteBackup() } returns result
            return viewModel().also {
                it.onSyncProviderSelected(provider)
                advanceUntilIdle()
                it.onForgotSyncPassphrase()
                it.enableSync("new phrase 2026")
                advanceUntilIdle()
            }
        }

        @Test
        fun google_success_showsToast() =
            runTest {
                resetWith(SyncProvider.GOOGLE_DRIVE, SyncResult.Uploaded)

                coVerify { googleSyncManager.resetRemoteBackup() }
                assertEquals(toast(R.string.reset_backup_success), toasts())
            }

        @Test
        fun yandex_failure_showsError() =
            runTest {
                resetWith(SyncProvider.YANDEX_DISK, SyncResult.Failed("quota"))

                coVerify { yandexSyncManager.resetRemoteBackup() }
                assertEquals(toast(R.string.reset_backup_error, "quota"), toasts())
            }

        @Test
        fun consentRequired_requestsConsent() =
            runTest {
                val vm = resetWith(SyncProvider.GOOGLE_DRIVE, SyncResult.ConsentRequired(consentIntent))

                assertEquals(listOf(SyncSettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
            }

        @Test
        fun loginRequired_requestsYandexLogin() =
            runTest {
                val vm = resetWith(SyncProvider.YANDEX_DISK, SyncResult.LoginRequired)

                assertEquals(listOf(SyncSettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())
            }

        @Test
        fun consentGranted_resumesResetNotSync() =
            runTest {
                val vm = resetWith(SyncProvider.GOOGLE_DRIVE, SyncResult.ConsentRequired(consentIntent))
                coEvery { googleSyncManager.resetRemoteBackup() } returns SyncResult.Uploaded

                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                coVerify(exactly = 2) { googleSyncManager.resetRemoteBackup() }
                coVerify(exactly = 0) { googleSyncManager.sync() }
                verify { syncScheduler.enablePeriodicSync() }
                assertEquals(toast(R.string.reset_backup_success), toasts())
            }

        @Test
        fun yandexLogin_resumesResetNotSync() =
            runTest {
                every { yandexAuthManager.parseLoginResult(null) } returns YandexLoginResult.Authorized("new token")
                val vm = resetWith(SyncProvider.YANDEX_DISK, SyncResult.LoginRequired)
                coEvery { yandexSyncManager.resetRemoteBackup() } returns SyncResult.Uploaded

                vm.onYandexLoginResult(null)
                advanceUntilIdle()

                coVerify { yandexAuthManager.saveToken("new token") }
                coVerify(exactly = 2) { yandexSyncManager.resetRemoteBackup() }
                coVerify(exactly = 0) { yandexSyncManager.sync() }
                assertEquals(toast(R.string.reset_backup_success), toasts())
            }

        @Test
        fun consentDenied_abandonsResetAndSetup() =
            runTest {
                val vm = resetWith(SyncProvider.GOOGLE_DRIVE, SyncResult.ConsentRequired(consentIntent))

                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()

                coVerify(exactly = 1) { googleSyncManager.resetRemoteBackup() }
                coVerify { settingsRepository.clearSyncState() }
            }

        @Test
        fun laterSignIn_afterAbandonedReset_syncsNormally() =
            runTest {
                val vm = resetWith(SyncProvider.GOOGLE_DRIVE, SyncResult.ConsentRequired(consentIntent))
                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()
                coEvery { googleSyncManager.sync() } returns SyncResult.UpToDate

                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                coVerify(exactly = 1) { googleSyncManager.resetRemoteBackup() }
                coVerify(exactly = 1) { googleSyncManager.sync() }
            }
    }

    @Nested
    inner class SyncProblemRepair {
        @BeforeEach
        fun linkGoogle() {
            syncProvider.value = SyncProvider.GOOGLE_DRIVE
            syncAccountEmail.value = "user@gmail.com"
            coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
            coEvery { googleSyncManager.hasRemoteBackup("token") } returns true
        }

        @Test
        fun problem_isExposedInState() =
            runTest {
                syncProblem.value = SyncProblem.INVALID_PASSPHRASE

                assertEquals(SyncProblem.INVALID_PASSPHRASE, viewModel().state.syncProblem)
            }

        @Test
        fun authRequired_syncsInteractively() =
            runTest {
                syncProblem.value = SyncProblem.AUTH_REQUIRED
                coEvery { googleSyncManager.sync() } returns SyncResult.ConsentRequired(consentIntent)
                val vm = viewModel()

                vm.onSyncProblemClick()
                advanceUntilIdle()

                assertEquals(listOf(SyncSettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
            }

        @Test
        fun appUpdateRequired_syncsAgain() =
            runTest {
                syncProblem.value = SyncProblem.APP_UPDATE_REQUIRED
                coEvery { googleSyncManager.sync() } returns SyncResult.UpToDate
                val vm = viewModel()

                vm.onSyncProblemClick()
                advanceUntilIdle()

                coVerify(exactly = 1) { googleSyncManager.sync() }
            }

        @Test
        fun invalidPassphrase_relinksWithTheBackupPassphrase() =
            runTest {
                syncProblem.value = SyncProblem.INVALID_PASSPHRASE
                coEvery { googleSyncManager.sync() } returns SyncResult.Merged
                val vm = viewModel()

                vm.onSyncProblemClick()
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.EXISTING, vm.state.syncPassphraseMode)

                vm.enableSync("new device phrase 2026")
                advanceUntilIdle()

                coVerify {
                    settingsRepository.setSyncPassphrase("new device phrase 2026")
                    settingsRepository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, "user@gmail.com")
                }
                coVerify(exactly = 0) { googleSyncManager.signOut() }
                verify { syncScheduler.enablePeriodicSync() }
                assertEquals(toast(R.string.sync_merged), toasts())
            }

        @Test
        fun passphraseUnavailable_withoutBackup_asksForNewPassphrase() =
            runTest {
                syncProblem.value = SyncProblem.PASSPHRASE_UNAVAILABLE
                coEvery { googleSyncManager.hasRemoteBackup("token") } returns false
                val vm = viewModel()

                vm.onSyncProblemClick()
                advanceUntilIdle()

                assertEquals(SyncPassphraseMode.NEW, vm.state.syncPassphraseMode)
            }

        @Test
        fun cancellingBeforeEnteringPassphrase_keepsLink() =
            runTest {
                syncProblem.value = SyncProblem.INVALID_PASSPHRASE
                val vm = viewModel()
                vm.onSyncProblemClick()
                advanceUntilIdle()

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()

                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                verify(exactly = 0) { syncScheduler.disablePeriodicSync() }
            }

        @Test
        fun cancellingAfterWrongPassphrase_keepsLinkAndBackgroundSync() =
            runTest {
                syncProblem.value = SyncProblem.INVALID_PASSPHRASE
                coEvery { googleSyncManager.sync() } returns SyncResult.InvalidPassphrase
                val vm = viewModel()
                vm.onSyncProblemClick()
                advanceUntilIdle()
                vm.enableSync("still wrong")
                advanceUntilIdle()
                assertTrue(vm.state.isSyncPassphraseWrong)

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()

                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                verify { syncScheduler.enablePeriodicSync() }
            }

        @Test
        fun failedRepair_keepsLink() =
            runTest {
                syncProblem.value = SyncProblem.INVALID_PASSPHRASE
                coEvery { googleSyncManager.sync() } returns SyncResult.Failed("offline")
                val vm = viewModel()
                vm.onSyncProblemClick()
                advanceUntilIdle()

                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                verify { syncScheduler.enablePeriodicSync() }
                assertEquals(toast(R.string.sync_error, "offline"), toasts())
            }

        @Test
        fun noProblem_clickDoesNothing() =
            runTest {
                val vm = viewModel()

                vm.onSyncProblemClick()
                advanceUntilIdle()

                coVerify(exactly = 0) { googleSyncManager.authorize() }
                coVerify(exactly = 0) { googleSyncManager.sync() }
            }
    }

    @Test
    fun dialogs_canBeShownAndDismissed() =
        runTest {
            val vm = viewModel()
            val dialogs =
                listOf(
                    Triple(vm::showDisableSyncDialog, vm::dismissDisableSyncDialog, SyncSettingsScreenState::showDisableSyncDialog),
                    Triple(vm::showDeleteBackupDialog, vm::dismissDeleteBackupDialog, SyncSettingsScreenState::showDeleteBackupDialog),
                )

            dialogs.forEach { (show, dismiss, isShown) ->
                show()
                advanceUntilIdle()
                assertTrue(isShown(vm.state))

                dismiss()
                advanceUntilIdle()
                assertFalse(isShown(vm.state))
            }
        }

    @Test
    fun state_reflectsRepository() =
        runTest {
            val vm = viewModel()

            syncProvider.value = SyncProvider.YANDEX_DISK
            syncAccountEmail.value = "user@yandex.ru"
            lastSyncedAt.value = 42
            syncProblem.value = SyncProblem.AUTH_REQUIRED
            advanceUntilIdle()

            with(vm.state) {
                assertEquals(SyncProvider.YANDEX_DISK, syncProvider)
                assertEquals("user@yandex.ru", syncAccountEmail)
                assertEquals(42L, lastSyncedAt)
                assertEquals(SyncProblem.AUTH_REQUIRED, syncProblem)
            }
        }

    @Test
    fun syncNow_showsProgressWhileRunning() =
        runTest {
            syncProvider.value = SyncProvider.YANDEX_DISK
            syncAccountEmail.value = "user@yandex.ru"
            val pass = CompletableDeferred<SyncResult>()
            coEvery { yandexSyncManager.sync() } coAnswers { pass.await() }
            val vm = viewModel()

            vm.syncNow()
            advanceUntilIdle()
            assertTrue(vm.state.isWorking)

            pass.complete(SyncResult.UpToDate)
            advanceUntilIdle()
            assertFalse(vm.state.isWorking)
        }

    @Nested
    inner class ConfirmDisableSync {
        @Test
        fun closesDialogAndUnlinks() =
            runTest {
                syncProvider.value = SyncProvider.YANDEX_DISK
                syncAccountEmail.value = "user@yandex.ru"
                val vm = viewModel()
                vm.showDisableSyncDialog()

                vm.confirmDisableSync()
                advanceUntilIdle()

                assertFalse(vm.state.showDisableSyncDialog)
                coVerify { settingsRepository.clearSyncState() }
                coVerify(exactly = 0) { yandexSyncManager.deleteRemoteBackup() }
            }
    }

    @Nested
    inner class ChangePassphrase {
        private val oldPassphrase = "old phrase 2026".toCharArray()

        @BeforeEach
        fun linkGoogle() {
            syncProvider.value = SyncProvider.GOOGLE_DRIVE
            syncAccountEmail.value = "user@gmail.com"
            coEvery { settingsRepository.getSyncPassphrase() } returns oldPassphrase
        }

        private fun TestScope.changeTo(
            passphrase: String,
            result: SyncResult,
        ): SyncSettingsViewModel {
            coEvery { googleSyncManager.resetRemoteBackup() } returns result
            return viewModel().also {
                it.showChangePassphraseDialog()
                advanceUntilIdle()
                assertTrue(it.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.CHANGE, it.state.syncPassphraseMode)
                it.enableSync(passphrase)
                advanceUntilIdle()
            }
        }

        @Test
        fun success_remakesBackupUnderNewPassphrase_keepingTheLink() =
            runTest {
                val vm = changeTo("new phrase 2026", SyncResult.Uploaded)

                assertFalse(vm.state.showSyncPassphraseDialog)
                coVerify { settingsRepository.setSyncPassphrase("new phrase 2026") }
                coVerify { googleSyncManager.resetRemoteBackup() }
                coVerify(exactly = 0) { settingsRepository.setSyncAccount(any(), any()) }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                coVerify(exactly = 0) { settingsRepository.setSyncPassphrase("old phrase 2026") }
                assertEquals(toast(R.string.sync_passphrase_changed), toasts())
                assertTrue(oldPassphrase.all { it == '\u0000' })
            }

        @Test
        fun failure_putsTheOldPassphraseBack() =
            runTest {
                changeTo("new phrase 2026", SyncResult.Failed("offline"))

                coVerify { settingsRepository.setSyncPassphrase("old phrase 2026") }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.sync_passphrase_change_error, "offline"), toasts())
            }

        @Test
        fun consentRequired_thenGranted_resumesTheChange() =
            runTest {
                coEvery { googleSyncManager.resetRemoteBackup() } returnsMany
                    listOf(SyncResult.ConsentRequired(consentIntent), SyncResult.Uploaded)
                val vm = viewModel()
                vm.showChangePassphraseDialog()
                vm.enableSync("new phrase 2026")
                advanceUntilIdle()
                assertEquals(listOf(SyncSettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())

                vm.onDriveConsentResult(granted = true)
                advanceUntilIdle()

                coVerify(exactly = 2) { googleSyncManager.resetRemoteBackup() }
                coVerify(exactly = 0) { googleSyncManager.sync() }
                assertEquals(toast(R.string.sync_passphrase_changed), toasts())
            }

        @Test
        fun consentDenied_putsTheOldPassphraseBack() =
            runTest {
                coEvery { googleSyncManager.resetRemoteBackup() } returns SyncResult.ConsentRequired(consentIntent)
                val vm = viewModel()
                vm.showChangePassphraseDialog()
                vm.enableSync("new phrase 2026")
                advanceUntilIdle()

                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()

                coVerify { settingsRepository.setSyncPassphrase("old phrase 2026") }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }

        @Test
        fun cancellingTheDialog_changesNothing() =
            runTest {
                val vm = viewModel()
                vm.showChangePassphraseDialog()

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()

                coVerify(exactly = 0) { settingsRepository.setSyncPassphrase(any()) }
                coVerify(exactly = 0) { googleSyncManager.resetRemoteBackup() }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }
    }

    @Nested
    inner class DeleteBackup {
        @BeforeEach
        fun linkYandex() {
            syncProvider.value = SyncProvider.YANDEX_DISK
            syncAccountEmail.value = "user@yandex.ru"
        }

        private fun TestScope.deleteWith(result: SyncResult): SyncSettingsViewModel {
            coEvery { yandexSyncManager.deleteRemoteBackup() } returns result
            return viewModel().also {
                it.showDeleteBackupDialog()
                it.confirmDeleteBackup()
                advanceUntilIdle()
            }
        }

        @Test
        fun success_turnsSyncOff() =
            runTest {
                val vm = deleteWith(SyncResult.BackupDeleted)

                assertFalse(vm.state.showDeleteBackupDialog)
                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.delete_backup_success), toasts())
            }

        @Test
        fun failure_keepsSyncOn() =
            runTest {
                deleteWith(SyncResult.Failed("offline"))

                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.delete_backup_error, "offline"), toasts())
            }

        @Test
        fun loginRequired_thenToken_resumesTheDeletion() =
            runTest {
                coEvery { yandexSyncManager.deleteRemoteBackup() } returnsMany
                    listOf(SyncResult.LoginRequired, SyncResult.BackupDeleted)
                val vm = viewModel()
                vm.confirmDeleteBackup()
                advanceUntilIdle()
                assertEquals(listOf(SyncSettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())

                vm.onYandexTokenReceived("fresh token")
                advanceUntilIdle()

                coVerify(exactly = 2) { yandexSyncManager.deleteRemoteBackup() }
                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.delete_backup_success), toasts())
            }

        @Test
        fun loginCancelled_keepsSyncOn_andLaterSignInSyncs() =
            runTest {
                coEvery { yandexSyncManager.deleteRemoteBackup() } returns SyncResult.LoginRequired
                coEvery { yandexSyncManager.sync() } returns SyncResult.UpToDate
                every { yandexAuthManager.parseLoginResult(any()) } returns YandexLoginResult.Cancelled
                val vm = viewModel()
                vm.confirmDeleteBackup()
                advanceUntilIdle()

                vm.onYandexLoginResult(null)
                advanceUntilIdle()
                vm.onYandexTokenReceived("fresh token")
                advanceUntilIdle()

                coVerify(exactly = 1) { yandexSyncManager.deleteRemoteBackup() }
                coVerify { yandexSyncManager.sync() }
                coVerify(exactly = 0) { settingsRepository.clearSyncState() }
            }
    }

    @Nested
    inner class ProviderSelection {
        @Test
        fun firstProvider_isSelectedByDefault() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                val vm = viewModel()

                assertEquals(SyncProvider.GOOGLE_DRIVE, vm.state.selectedProvider)

                vm.connectSelectedProvider()
                advanceUntilIdle()

                coVerify { googleSyncManager.authorize() }
                coVerify(exactly = 0) { yandexAuthManager.authorize() }
            }

        @Test
        fun connecting_lastsThroughThePassphrase_untilCancelled() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                val vm = viewModel()
                assertFalse(vm.state.isConnecting)

                vm.connectSelectedProvider()
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)
                assertTrue(vm.state.isConnecting)

                vm.dismissSyncPassphraseDialog()
                advanceUntilIdle()
                assertFalse(vm.state.isConnecting)
            }

        @Test
        fun connecting_endsWhenSignInFails() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Failed("no account")
                val vm = viewModel()

                vm.connectSelectedProvider()
                advanceUntilIdle()

                assertFalse(vm.state.isConnecting)
            }

        @Test
        fun connecting_lastsWhileWaitingForConsent_andEndsWhenDenied() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.ConsentRequired(consentIntent)
                val vm = viewModel()

                vm.connectSelectedProvider()
                advanceUntilIdle()
                assertTrue(vm.state.isConnecting)

                vm.onDriveConsentResult(granted = false)
                advanceUntilIdle()
                assertFalse(vm.state.isConnecting)
            }

        @Test
        fun connecting_endsOnceTheFirstSyncIsDone() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.connectSelectedProvider()
                advanceUntilIdle()
                vm.enableSync("phrase-2026")
                advanceUntilIdle()

                assertFalse(vm.state.isConnecting)
            }

        @Test
        fun selectingAnotherProvider_replacesTheSelection() =
            runTest {
                val vm = viewModel()

                vm.selectProvider(SyncProvider.GOOGLE_DRIVE)
                vm.selectProvider(SyncProvider.YANDEX_DISK)
                advanceUntilIdle()

                assertEquals(SyncProvider.YANDEX_DISK, vm.state.selectedProvider)
            }

        @Test
        fun connect_startsLinkingTheSelectedProvider() =
            runTest {
                coEvery { yandexAuthManager.authorize() } returns YandexAuthResult.Authorized("token")
                val vm = viewModel()

                vm.selectProvider(SyncProvider.YANDEX_DISK)
                vm.connectSelectedProvider()
                advanceUntilIdle()

                coVerify(exactly = 0) { googleSyncManager.authorize() }
                assertTrue(vm.state.showSyncPassphraseDialog)
                assertEquals(SyncPassphraseMode.NEW, vm.state.syncPassphraseMode)
            }
    }

    @Nested
    inner class RevealPassphrase {
        @BeforeEach
        fun linkWithPin() {
            syncProvider.value = SyncProvider.GOOGLE_DRIVE
            syncAccountEmail.value = "user@gmail.com"
            pinHash.value = "hash"
            coEvery { settingsRepository.getSyncPassphrase() } returns "secret phrase".toCharArray()
        }

        @Test
        fun offered_onlyWithLinkedSyncAndPin() =
            runTest {
                val vm = viewModel()
                assertTrue(vm.state.canRevealPassphrase)

                pinHash.value = null
                advanceUntilIdle()
                assertFalse(vm.state.canRevealPassphrase)

                pinHash.value = "hash"
                syncProvider.value = SyncProvider.NONE
                advanceUntilIdle()
                assertFalse(vm.state.canRevealPassphrase)
            }

        @Test
        fun asksForThePin_beforeShowingIt() =
            runTest {
                val vm = viewModel()

                vm.onRevealPassphraseClick()
                advanceUntilIdle()

                assertTrue(vm.state.isVerifyingToRevealPassphrase)
                assertNull(vm.state.revealedPassphrase)
                coVerify(exactly = 0) { settingsRepository.getSyncPassphrase() }
            }

        @Test
        fun afterThePin_showsIt_untilHidden() =
            runTest {
                val vm = viewModel()
                vm.onRevealPassphraseClick()

                vm.onRevealPassphraseVerified()
                advanceUntilIdle()

                assertFalse(vm.state.isVerifyingToRevealPassphrase)
                assertEquals("secret phrase", vm.state.revealedPassphrase)

                vm.hidePassphrase()
                advanceUntilIdle()
                assertNull(vm.state.revealedPassphrase)
            }

        @Test
        fun cancellingThePin_showsNothing() =
            runTest {
                val vm = viewModel()
                vm.onRevealPassphraseClick()

                vm.cancelRevealPassphrase()
                advanceUntilIdle()

                assertFalse(vm.state.isVerifyingToRevealPassphrase)
                assertNull(vm.state.revealedPassphrase)
            }

        @Test
        fun verifiedWithoutAsking_isIgnored() =
            runTest {
                val vm = viewModel()

                vm.onRevealPassphraseVerified()
                advanceUntilIdle()

                assertNull(vm.state.revealedPassphrase)
                coVerify(exactly = 0) { settingsRepository.getSyncPassphrase() }
            }

        @Test
        fun withoutPin_clickDoesNothing() =
            runTest {
                pinHash.value = null
                val vm = viewModel()

                vm.onRevealPassphraseClick()
                advanceUntilIdle()

                assertFalse(vm.state.isVerifyingToRevealPassphrase)
            }

        @Test
        fun passphraseNotStored_saysSo() =
            runTest {
                coEvery { settingsRepository.getSyncPassphrase() } returns null
                val vm = viewModel()
                vm.onRevealPassphraseClick()

                vm.onRevealPassphraseVerified()
                advanceUntilIdle()

                assertNull(vm.state.revealedPassphrase)
                assertEquals(toast(R.string.sync_passphrase_not_stored), toasts())
            }
    }
}

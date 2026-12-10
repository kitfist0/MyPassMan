package my.passman.ui.screens.settings

import android.app.PendingIntent
import android.content.Intent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
import my.passman.data.AppTheme
import my.passman.data.RecordRepository
import my.passman.data.SettingsRepository
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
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
import my.passman.ui.screens.settings.SettingsViewModel.SettingsEvent
import my.passman.ui.textOf
import my.passman.util.BackupManager
import my.passman.util.BiometricAvailability
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import javax.crypto.AEADBadTagException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val sortOrder = MutableStateFlow(SortOrder.BY_NAME)
    private val appTheme = MutableStateFlow(AppTheme.SYSTEM)
    private val dynamicColor = MutableStateFlow(false)
    private val pinHash = MutableStateFlow<String?>(null)
    private val fingerprintEnabled = MutableStateFlow(false)
    private val hasShownPinHint = MutableStateFlow(false)
    private val hasRecords = MutableStateFlow(true)
    private val syncProvider = MutableStateFlow(SyncProvider.NONE)
    private val syncAccountEmail = MutableStateFlow<String?>(null)
    private val lastSyncedAt = MutableStateFlow<Long?>(null)
    private val syncProblem = MutableStateFlow<SyncProblem?>(null)

    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { sortOrder } returns this@SettingsViewModelTest.sortOrder
            every { appTheme } returns this@SettingsViewModelTest.appTheme
            every { dynamicColor } returns this@SettingsViewModelTest.dynamicColor
            every { pinHash } returns this@SettingsViewModelTest.pinHash
            every { fingerprintEnabled } returns this@SettingsViewModelTest.fingerprintEnabled
            every { hasShownPinHint } returns this@SettingsViewModelTest.hasShownPinHint
            every { syncProvider } returns this@SettingsViewModelTest.syncProvider
            every { syncAccountEmail } returns this@SettingsViewModelTest.syncAccountEmail
            every { lastSyncedAt } returns this@SettingsViewModelTest.lastSyncedAt
            every { syncProblem } returns this@SettingsViewModelTest.syncProblem
            coEvery { setSyncAccount(any(), any()) } answers {
                this@SettingsViewModelTest.syncProvider.value = firstArg()
                this@SettingsViewModelTest.syncAccountEmail.value = secondArg()
            }
            coEvery { setSyncAccountEmail(any(), any()) } answers {
                if (this@SettingsViewModelTest.syncProvider.value == firstArg()) {
                    this@SettingsViewModelTest.syncAccountEmail.value = secondArg()
                }
            }
        }
    private val recordRepository = mockk<RecordRepository> { every { hasRecords() } returns hasRecords.map { Result.success(it) } }
    private val backupManager = mockk<BackupManager>(relaxUnitFun = true)
    private val googleSyncManager = mockk<GoogleSyncManager>(relaxUnitFun = true)
    private val yandexSyncManager = mockk<YandexSyncManager>()
    private val yandexLoginIntent = mockk<Intent>()
    private val yandexAuthManager =
        mockk<YandexAuthManager>(relaxUnitFun = true) {
            every { loginIntent } returns yandexLoginIntent
        }
    private val syncScheduler = mockk<SyncScheduler>(relaxUnitFun = true)
    private val biometricAvailability = mockk<BiometricAvailability> { every { isAvailable() } returns true }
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

    /** Creates the view model and keeps [SettingsViewModel.uiState] subscribed, as the screen does. */
    private fun TestScope.viewModel(): SettingsViewModel {
        val vm =
            SettingsViewModel(
                settingsRepository,
                backupManager,
                googleSyncManager,
                yandexSyncManager,
                yandexAuthManager,
                syncScheduler,
                biometricAvailability,
                eventBus,
                recordRepository,
            )
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm
    }

    private val SettingsViewModel.state get() = uiState.value

    private fun <T> ReceiveChannel<T>.drain(): List<T> = generateSequence { tryReceive().getOrNull() }.toList()

    private fun toasts() = eventBus.events.drain().map { (it as AppEvent.ShowToast).text }

    private fun toast(
        resId: Int,
        vararg args: Any,
    ) = listOf(textOf(resId, *args))

    @Test
    fun state_reflectsRepository() =
        runTest {
            val vm = viewModel()

            sortOrder.value = SortOrder.BY_MODIFIED
            appTheme.value = AppTheme.DARK
            dynamicColor.value = true
            pinHash.value = "hash"
            fingerprintEnabled.value = true
            syncProvider.value = SyncProvider.YANDEX_DISK
            syncAccountEmail.value = "user@yandex.ru"
            lastSyncedAt.value = 42
            advanceUntilIdle()

            with(vm.state) {
                assertEquals(SortOrder.BY_MODIFIED, sortOrder)
                assertEquals(AppTheme.DARK, theme)
                assertTrue(isDynamicColorEnabled)
                assertTrue(isPinEnabled)
                assertTrue(isFingerprintEnabled)
                assertEquals(SyncProvider.YANDEX_DISK, syncProvider)
                assertEquals("user@yandex.ru", syncAccountEmail)
                assertEquals(42L, lastSyncedAt)
            }
        }

    @Test
    fun exposesFingerprintAvailability() =
        runTest {
            every { biometricAvailability.isAvailable() } returns false
            val vm = viewModel()

            assertFalse(vm.isFingerprintAvailable)
        }

    @Test
    fun settersDelegateToRepository() =
        runTest {
            val vm = viewModel()

            vm.onSortOrderChange(SortOrder.BY_CREATED)
            vm.onThemeChange(AppTheme.LIGHT)
            vm.setDynamicColor(true)
            vm.setFingerprintEnabled(true)
            vm.dismissPinHint()
            advanceUntilIdle()

            coVerify {
                settingsRepository.setSortOrder(SortOrder.BY_CREATED)
                settingsRepository.setAppTheme(AppTheme.LIGHT)
                settingsRepository.setDynamicColor(true)
                settingsRepository.setFingerprintEnabled(true)
                settingsRepository.setHasShownPinHint()
            }
        }

    @Test
    fun simpleDialogs_canBeShownAndDismissed() =
        runTest {
            val vm = viewModel()
            val dialogs =
                listOf(
                    Triple(vm::showSortDialog, vm::dismissSortDialog, SettingsScreenState::showSortDialog),
                    Triple(vm::showThemeDialog, vm::dismissThemeDialog, SettingsScreenState::showThemeDialog),
                    Triple(vm::showAboutDialog, vm::dismissAboutDialog, SettingsScreenState::showAboutDialog),
                    Triple(vm::showDisablePinDialog, vm::dismissDisablePinDialog, SettingsScreenState::showDisablePinDialog),
                    Triple(vm::showSyncProviderDialog, vm::dismissSyncProviderDialog, SettingsScreenState::showSyncProviderDialog),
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

    @Nested
    inner class Pin {
        @Test
        fun hint_shownWhenRecordsExistWithoutPin() =
            runTest {
                assertTrue(viewModel().state.showPinHint)
            }

        @Test
        fun hint_hiddenWithPin() =
            runTest {
                pinHash.value = "hash"

                assertFalse(viewModel().state.showPinHint)
            }

        @Test
        fun hint_hiddenOnceSeen() =
            runTest {
                hasShownPinHint.value = true

                assertFalse(viewModel().state.showPinHint)
            }

        @Test
        fun hint_hiddenWithoutRecords() =
            runTest {
                hasRecords.value = false

                assertFalse(viewModel().state.showPinHint)
            }

        @Test
        fun confirmDisablePin_closesDialogAndClearsPin() =
            runTest {
                val vm = viewModel()
                vm.showDisablePinDialog()

                vm.confirmDisablePin()
                advanceUntilIdle()

                assertFalse(vm.state.showDisablePinDialog)
                coVerify(exactly = 1) { settingsRepository.clearPin() }
            }
    }

    @Nested
    inner class Backup {
        @Test
        fun export_asksPasswordThenFileThenWrites() =
            runTest {
                val vm = viewModel()

                val passed = mutableListOf<CharArray>()
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "pw".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(any(), capture(passed)) } answers {
                    seen += String(secondArg<CharArray>())
                }
                vm.onExportClick()
                advanceUntilIdle()
                assertTrue(vm.state.showBackupPasswordDialog)
                assertEquals(BackupMode.EXPORT, vm.state.backupMode)

                vm.onBackupPasswordEntered("pw")
                advanceUntilIdle()
                assertFalse(vm.state.showBackupPasswordDialog)
                assertNull(vm.state.backupMode)
                assertEquals(listOf(SettingsEvent.RequestExportFile), vm.events.drain())

                val output = ByteArrayOutputStream()
                vm.executeExport(output)
                advanceUntilIdle()

                coVerify { backupManager.exportDatabase(output, any()) }
                assertEquals(listOf("pw"), seen)
                assertTrue(passed.single().all { it == '\u0000' })
                assertEquals(toast(R.string.export_success), toasts())
            }

        @Test
        fun export_failure_showsErrorAndForgetsPassword() =
            runTest {
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "pw".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(any(), any()) } answers {
                    seen += String(secondArg<CharArray>())
                    throw IOException("disk full")
                }
                val vm = viewModel()
                vm.onExportClick()
                vm.onBackupPasswordEntered("pw")
                advanceUntilIdle()

                vm.executeExport(ByteArrayOutputStream())
                advanceUntilIdle()
                assertEquals(toast(R.string.export_error, "disk full"), toasts())

                vm.executeExport(ByteArrayOutputStream())
                advanceUntilIdle()
                assertEquals(listOf("pw", ""), seen)
            }

        @Test
        fun dismissBackupPasswordDialog_resetsMode() =
            runTest {
                val vm = viewModel()
                vm.onExportClick()

                vm.dismissBackupPasswordDialog()
                advanceUntilIdle()

                assertFalse(vm.state.showBackupPasswordDialog)
                assertNull(vm.state.backupMode)
            }

        @Test
        fun passwordWithoutMode_doesNothing() =
            runTest {
                val vm = viewModel()

                vm.onBackupPasswordEntered("pw")
                advanceUntilIdle()

                assertTrue(vm.events.drain().isEmpty())
                coVerify(exactly = 0) { backupManager.importDatabase(any<ByteArray>(), any()) }
            }

        @Test
        fun onImportClick_requestsFile() =
            runTest {
                val vm = viewModel()

                vm.onImportClick()
                advanceUntilIdle()

                assertEquals(listOf(SettingsEvent.RequestImportFile), vm.events.drain())
            }

        private fun TestScope.importWithPassword(vm: SettingsViewModel) {
            vm.onImportFileSelected(ByteArrayInputStream(byteArrayOf(1, 2, 3)))
            advanceUntilIdle()
            assertTrue(vm.state.showBackupPasswordDialog)
            assertEquals(BackupMode.IMPORT, vm.state.backupMode)

            vm.onBackupPasswordEntered("pw")
            advanceUntilIdle()
        }

        @Test
        fun import_readsFileAsksPasswordAndRestores() =
            runTest {
                val passed = mutableListOf<CharArray>()
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "pw".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.importDatabase(any<ByteArray>(), capture(passed)) } answers {
                    seen += String(secondArg<CharArray>())
                }
                val vm = viewModel()

                importWithPassword(vm)

                coVerify { backupManager.importDatabase(byteArrayOf(1, 2, 3), any()) }
                assertEquals(listOf("pw"), seen)
                assertTrue(passed.single().all { it == '\u0000' })
                assertEquals(toast(R.string.import_success), toasts())
            }

        @Test
        fun import_wrongPassword_showsDedicatedError() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws AEADBadTagException()
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error_wrong_password), toasts())
            }

        @Test
        fun import_otherFailure_showsMessage() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws IllegalArgumentException("not a backup")
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error, "not a backup"), toasts())
            }

        @Test
        fun import_unreadableFile_showsErrorWithoutPasswordDialog() =
            runTest {
                val broken =
                    object : InputStream() {
                        override fun read(): Int = throw IOException("permission denied")
                    }
                val vm = viewModel()

                vm.onImportFileSelected(broken)
                advanceUntilIdle()

                assertFalse(vm.state.showBackupPasswordDialog)
                assertEquals(toast(R.string.read_file_error, "permission denied"), toasts())
            }
    }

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
        fun selectingProvider_closesProviderDialog() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                val vm = viewModel()
                vm.showSyncProviderDialog()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()

                assertFalse(vm.state.showSyncProviderDialog)
            }

        @Test
        fun google_authorized_asksPassphraseThenEnablesAndSyncs() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returns SyncResult.Uploaded
                val vm = viewModel()

                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                assertTrue(vm.state.showSyncPassphraseDialog)

                vm.enableSync("phrase")
                advanceUntilIdle()

                assertFalse(vm.state.showSyncPassphraseDialog)
                coVerify {
                    settingsRepository.setSyncPassphrase("phrase")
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

                vm.enableSync("phrase")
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
                assertEquals(listOf(SettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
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

                vm.enableSync("phrase")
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

                vm.enableSync("phrase")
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
                assertEquals(listOf(SettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())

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

                vm.enableSync("phrase")
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
                assertEquals(toast(R.string.sync_error, "boom"), toasts())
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

                vm.enableSync("old phrase")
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
        fun wrongPassphraseDuringSetup_thenRightOne_merges() =
            runTest {
                coEvery { googleSyncManager.authorize() } returns GoogleDriveAuthResult.Authorized("token")
                coEvery { googleSyncManager.sync() } returnsMany listOf(SyncResult.InvalidPassphrase, SyncResult.Merged)
                val vm = viewModel()
                vm.onSyncProviderSelected(SyncProvider.GOOGLE_DRIVE)
                advanceUntilIdle()
                vm.enableSync("wrong")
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
                vm.enableSync("wrong")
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
                vm.enableSync("new phrase")
                advanceUntilIdle()

                coVerify {
                    settingsRepository.setSyncPassphrase("new phrase")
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

                vm.enableSync("phrase")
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

                vm.enableSync("phrase")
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

                vm.enableSync("phrase")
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
                vm.enableSync("new phrase")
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

                vm.onSyncProviderSelected(SyncProvider.NONE)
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

                vm.disableSync()
                advanceUntilIdle()

                verify { syncScheduler.disablePeriodicSync() }
                coVerify { settingsRepository.clearSyncState() }
            }

        @Test
        fun whenNotEnabled_onlyClearsState() =
            runTest {
                val vm = viewModel()

                vm.disableSync()
                advanceUntilIdle()

                coVerify(exactly = 0) { googleSyncManager.signOut() }
                coVerify { settingsRepository.clearSyncState() }
            }
    }

    @Nested
    inner class SyncNow {
        private fun TestScope.syncWith(result: SyncResult): SettingsViewModel {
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

                assertEquals(listOf(SettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())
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
                assertEquals(listOf(SettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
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
        ): SettingsViewModel {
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
                it.enableSync("new phrase")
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

                assertEquals(listOf(SettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
            }

        @Test
        fun loginRequired_requestsYandexLogin() =
            runTest {
                val vm = resetWith(SyncProvider.YANDEX_DISK, SyncResult.LoginRequired)

                assertEquals(listOf(SettingsEvent.RequestYandexLogin(yandexLoginIntent)), vm.events.drain())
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

                assertEquals(listOf(SettingsEvent.RequestDriveConsent(consentIntent)), vm.events.drain())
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

                vm.enableSync("new device phrase")
                advanceUntilIdle()

                coVerify {
                    settingsRepository.setSyncPassphrase("new device phrase")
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

                vm.enableSync("phrase")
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
}

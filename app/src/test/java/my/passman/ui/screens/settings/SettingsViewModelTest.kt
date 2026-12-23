package my.passman.ui.screens.settings

import android.net.Uri
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
import my.passman.data.AutoLockTimeout
import my.passman.data.BackupManager
import my.passman.data.NewerBackupFormatException
import my.passman.data.PickedFiles
import my.passman.data.RecordRepository
import my.passman.data.SettingsRepository
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import my.passman.ui.screens.settings.SettingsViewModel.SettingsEvent
import my.passman.ui.textOf
import my.passman.util.AutofillStatusChecker
import my.passman.util.BiometricAvailability
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.io.IOException
import javax.crypto.AEADBadTagException

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val sortOrder = MutableStateFlow(SortOrder.BY_NAME)
    private val appTheme = MutableStateFlow(AppTheme.SYSTEM)
    private val dynamicColor = MutableStateFlow(false)
    private val pinHash = MutableStateFlow<String?>(null)
    private val fingerprintEnabled = MutableStateFlow(false)
    private val autoLockTimeout = MutableStateFlow(AutoLockTimeout.DEFAULT)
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
            every { autoLockTimeout } returns this@SettingsViewModelTest.autoLockTimeout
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
    private val pickedFiles = mockk<PickedFiles>(relaxUnitFun = true)
    private val pickedFile = mockk<Uri>()
    private val biometricAvailability = mockk<BiometricAvailability> { every { isAvailable() } returns true }
    private var autofillEnabled = false
    private val autofillStatusChecker = mockk<AutofillStatusChecker> { every { isEnabled() } answers { autofillEnabled } }
    private val eventBus = AppEventBus()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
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
                pickedFiles,
                biometricAvailability,
                autofillStatusChecker,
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
            autoLockTimeout.value = AutoLockTimeout.MINUTE_1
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
                assertEquals(AutoLockTimeout.MINUTE_1, autoLockTimeout)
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
            vm.onAutoLockTimeoutChange(AutoLockTimeout.IMMEDIATELY)
            vm.dismissPinHint()
            advanceUntilIdle()

            coVerify {
                settingsRepository.setSortOrder(SortOrder.BY_CREATED)
                settingsRepository.setAppTheme(AppTheme.LIGHT)
                settingsRepository.setDynamicColor(true)
                settingsRepository.setFingerprintEnabled(true)
                settingsRepository.setAutoLockTimeout(AutoLockTimeout.IMMEDIATELY)
                settingsRepository.setHasShownPinHint()
            }
        }

    @Test
    fun choosingAutoLockTimeout_closesItsDialog() =
        runTest {
            val vm = viewModel()
            vm.showAutoLockDialog()

            vm.onAutoLockTimeoutChange(AutoLockTimeout.MINUTES_5)
            advanceUntilIdle()

            assertFalse(vm.state.showAutoLockDialog)
            coVerify { settingsRepository.setAutoLockTimeout(AutoLockTimeout.MINUTES_5) }
        }

    @Test
    fun autofill_showsWhatTheSystemSays() =
        runTest {
            autofillEnabled = true

            val vm = viewModel()

            assertTrue(vm.state.isAutofillEnabled)
        }

    @Test
    fun autofill_turnedOnInSystemSettings_showsOnceTheScreenComesBack() =
        runTest {
            val vm = viewModel()
            assertFalse(vm.state.isAutofillEnabled)

            autofillEnabled = true
            advanceUntilIdle()
            assertFalse(vm.state.isAutofillEnabled)

            vm.refreshAutofillStatus()
            advanceUntilIdle()
            assertTrue(vm.state.isAutofillEnabled)
        }

    @Test
    fun simpleDialogs_canBeShownAndDismissed() =
        runTest {
            val vm = viewModel()
            val dialogs =
                listOf(
                    Triple(vm::showSortDialog, vm::dismissSortDialog, SettingsScreenState::showSortDialog),
                    Triple(vm::showThemeDialog, vm::dismissThemeDialog, SettingsScreenState::showThemeDialog),
                    Triple(vm::showAutoLockDialog, vm::dismissAutoLockDialog, SettingsScreenState::showAutoLockDialog),
                    Triple(vm::showDisablePinDialog, vm::dismissDisablePinDialog, SettingsScreenState::showDisablePinDialog),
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
                // to it, so `coVerify(..., "backup-2026".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(capture(passed)) } answers {
                    seen += String(firstArg<CharArray>())
                    BACKUP
                }
                vm.onExportClick()
                advanceUntilIdle()
                assertTrue(vm.state.showBackupPasswordDialog)
                assertEquals(BackupMode.EXPORT, vm.state.backupMode)

                vm.onBackupPasswordEntered("backup-2026")
                advanceUntilIdle()
                assertFalse(vm.state.showBackupPasswordDialog)
                assertNull(vm.state.backupMode)
                assertEquals(listOf(SettingsEvent.RequestExportFile), vm.events.drain())

                vm.executeExport(pickedFile)
                advanceUntilIdle()

                coVerify { pickedFiles.write(pickedFile, BACKUP) }
                assertEquals(listOf("backup-2026"), seen)
                assertTrue(passed.single().all { it == '\u0000' })
                assertEquals(toast(R.string.export_success), toasts())
            }

        @Test
        fun export_unwritableFile_showsErrorAndForgetsPassword() =
            runTest {
                // The ViewModel zeroes the password array after use, and mockk keeps a reference
                // to it, so `coVerify(..., "backup-2026".toCharArray())` would see '\u0000's. Record a
                // copy at call time instead.
                val seen = mutableListOf<String>()
                coEvery { backupManager.exportDatabase(any()) } answers {
                    seen += String(firstArg<CharArray>())
                    BACKUP
                }
                coEvery { pickedFiles.write(pickedFile, any()) } throws IOException("disk full")
                val vm = viewModel()
                vm.onExportClick()
                vm.onBackupPasswordEntered("backup-2026")
                advanceUntilIdle()

                vm.executeExport(pickedFile)
                advanceUntilIdle()
                assertEquals(toast(R.string.export_error, "disk full"), toasts())

                vm.executeExport(pickedFile)
                advanceUntilIdle()
                assertEquals(listOf("backup-2026", ""), seen)
            }

        @Test
        fun export_weakPassword_isRefused_andTheDialogStays() =
            runTest {
                val vm = viewModel()
                vm.onExportClick()
                advanceUntilIdle()
                assertFalse(vm.checkBackupPassword("pw").isAcceptable)

                vm.onBackupPasswordEntered("pw")
                advanceUntilIdle()

                assertTrue(vm.state.showBackupPasswordDialog)
                assertEquals(BackupMode.EXPORT, vm.state.backupMode)
                assertTrue(vm.events.drain().isEmpty())
            }

        @Test
        fun import_takesThePasswordTheBackupWasMadeWith_whateverTheRules() =
            runTest {
                val vm = viewModel()
                vm.onImportClick()
                advanceUntilIdle()

                val check = vm.checkBackupPassword("pw")

                assertTrue(check.isAcceptable)
                assertNull(check.missingRequirements)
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
            coEvery { pickedFiles.read(pickedFile) } returns byteArrayOf(1, 2, 3)
            vm.onImportFileSelected(pickedFile)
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
        fun import_backupFromNewerApp_asksToUpdate() =
            runTest {
                coEvery { backupManager.importDatabase(any<ByteArray>(), any()) } throws NewerBackupFormatException(2)
                val vm = viewModel()

                importWithPassword(vm)

                assertEquals(toast(R.string.import_error_newer_app), toasts())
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
                coEvery { pickedFiles.read(pickedFile) } throws IOException("permission denied")
                val vm = viewModel()

                vm.onImportFileSelected(pickedFile)
                advanceUntilIdle()

                assertFalse(vm.state.showBackupPasswordDialog)
                assertEquals(toast(R.string.read_file_error, "permission denied"), toasts())
            }
    }

    private companion object {
        val BACKUP = byteArrayOf(7, 8, 9)
    }
}

package my.passman.ui.screens.settings

import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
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
import my.passman.data.AutoLockTimeout
import my.passman.data.RecordRepository
import my.passman.data.SettingsRepository
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider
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
    private val showServiceIcons = MutableStateFlow(true)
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
            every { showServiceIcons } returns this@SettingsViewModelTest.showServiceIcons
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
    private val biometricAvailability = mockk<BiometricAvailability> { every { isAvailable() } returns true }
    private val eventBus = AppEventBus()
    private val memoryCache = mockk<MemoryCache>(relaxUnitFun = true)
    private val diskCache = mockk<DiskCache>(relaxUnitFun = true)
    private val imageLoader =
        mockk<ImageLoader> {
            every { memoryCache } returns this@SettingsViewModelTest.memoryCache
            every { diskCache } returns this@SettingsViewModelTest.diskCache
        }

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
                biometricAvailability,
                eventBus,
                imageLoader,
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
            showServiceIcons.value = false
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
                assertFalse(showServiceIcons)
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
    fun turningServiceIconsOff_deletesTheDownloadedOnes() =
        runTest {
            val vm = viewModel()

            vm.setShowServiceIcons(false)
            advanceUntilIdle()

            coVerify { settingsRepository.setShowServiceIcons(false) }
            verify {
                memoryCache.clear()
                diskCache.clear()
            }
        }

    @Test
    fun turningServiceIconsOn_keepsTheCache() =
        runTest {
            val vm = viewModel()

            vm.setShowServiceIcons(true)
            advanceUntilIdle()

            coVerify { settingsRepository.setShowServiceIcons(true) }
            verify(exactly = 0) {
                memoryCache.clear()
                diskCache.clear()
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
                    Triple(vm::showAutoLockDialog, vm::dismissAutoLockDialog, SettingsScreenState::showAutoLockDialog),
                    Triple(vm::showAboutDialog, vm::dismissAboutDialog, SettingsScreenState::showAboutDialog),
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
}

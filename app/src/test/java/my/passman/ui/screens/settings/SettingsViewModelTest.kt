package my.passman.ui.screens.settings

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import my.passman.data.settings.AppTheme
import my.passman.data.settings.AutoLockTimeout
import my.passman.data.record.RecordRepository
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SortOrder
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider
import my.passman.util.AutofillStatusChecker
import my.passman.util.BiometricAvailability
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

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
    private val biometricAvailability = mockk<BiometricAvailability> { every { isAvailable() } returns true }
    private var autofillEnabled = false
    private val autofillStatusChecker = mockk<AutofillStatusChecker> { every { isEnabled() } answers { autofillEnabled } }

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
                biometricAvailability,
                autofillStatusChecker,
                recordRepository,
            )
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm
    }

    private val SettingsViewModel.state get() = uiState.value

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
}

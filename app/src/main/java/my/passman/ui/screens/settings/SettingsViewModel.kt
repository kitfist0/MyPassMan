package my.passman.ui.screens.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import my.passman.data.settings.AppTheme
import my.passman.data.settings.AutoLockTimeout
import my.passman.data.record.RecordRepository
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SortOrder
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider
import my.passman.util.AutofillStatusChecker
import my.passman.util.BiometricAvailability
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val biometricAvailability: BiometricAvailability,
    private val autofillStatusChecker: AutofillStatusChecker,
    recordRepository: RecordRepository,
) : ViewModel() {
    private val _dialogState = MutableStateFlow(DialogState())

    // The system's to change, in its own settings: asked again whenever the screen comes back.
    private val autofillEnabled = MutableStateFlow(autofillStatusChecker.isEnabled())

    val isFingerprintAvailable: Boolean = biometricAvailability.isAvailable()

    /** Wallpaper-based dynamic color only exists on Android 12+. */
    val isDynamicColorAvailable: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private data class SyncSettings(
        val provider: SyncProvider,
        val accountEmail: String?,
        val lastSyncedAt: Long?,
        val problem: SyncProblem?,
    )

    private data class AppearanceSettings(
        val theme: AppTheme,
        val isDynamicColorEnabled: Boolean,
    )

    private data class PinSettings(
        val isPinEnabled: Boolean,
        val isFingerprintEnabled: Boolean,
        val autoLockTimeout: AutoLockTimeout,
        val hasShownPinHint: Boolean,
        val hasRecords: Boolean,
    )

    private val syncSettings: Flow<SyncSettings> =
        combine(
            settingsRepository.syncProvider,
            settingsRepository.syncAccountEmail,
            settingsRepository.lastSyncedAt,
            settingsRepository.syncProblem,
        ) { provider, accountEmail, lastSyncedAt, problem -> SyncSettings(provider, accountEmail, lastSyncedAt, problem) }

    private val appearanceSettings: Flow<AppearanceSettings> =
        combine(
            settingsRepository.appTheme,
            settingsRepository.dynamicColor,
        ) { theme, dynamicColor -> AppearanceSettings(theme, dynamicColor) }

    private val pinSettings: Flow<PinSettings> =
        combine(
            settingsRepository.pinHash,
            settingsRepository.fingerprintEnabled,
            settingsRepository.autoLockTimeout,
            settingsRepository.hasShownPinHint,
            // Only decides whether to suggest a PIN; the record list reports database errors.
            recordRepository.hasRecords().map { it.getOrDefault(false) },
        ) { pinHash, fingerprintEnabled, autoLockTimeout, hasShownPinHint, hasRecords ->
            PinSettings(pinHash != null, fingerprintEnabled, autoLockTimeout, hasShownPinHint, hasRecords)
        }

    val uiState: StateFlow<SettingsScreenState> =
        combine(
            settingsRepository.sortOrder,
            appearanceSettings,
            pinSettings,
            _dialogState,
            syncSettings,
        ) { sortOrder, appearance, pin, dialogState, sync ->
            SettingsScreenState(
                sortOrder = sortOrder,
                theme = appearance.theme,
                isDynamicColorEnabled = appearance.isDynamicColorEnabled,
                isPinEnabled = pin.isPinEnabled,
                isFingerprintEnabled = pin.isFingerprintEnabled,
                autoLockTimeout = pin.autoLockTimeout,
                showPinHint = !pin.isPinEnabled && !pin.hasShownPinHint && pin.hasRecords,
                showSortDialog = dialogState.showSortDialog,
                showThemeDialog = dialogState.showThemeDialog,
                showAutoLockDialog = dialogState.showAutoLockDialog,
                showDisablePinDialog = dialogState.showDisablePinDialog,
                syncProvider = sync.provider,
                syncAccountEmail = sync.accountEmail,
                lastSyncedAt = sync.lastSyncedAt,
                syncProblem = sync.problem,
            )
        }.combine(autofillEnabled) { state, isAutofillEnabled -> state.copy(isAutofillEnabled = isAutofillEnabled) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                SettingsScreenState(),
            )

    private data class DialogState(
        val showSortDialog: Boolean = false,
        val showThemeDialog: Boolean = false,
        val showAutoLockDialog: Boolean = false,
        val showDisablePinDialog: Boolean = false,
    )

    fun clearPin() {
        viewModelScope.launch {
            settingsRepository.clearPin()
        }
    }

    fun showDisablePinDialog() {
        _dialogState.update { it.copy(showDisablePinDialog = true) }
    }

    fun dismissDisablePinDialog() {
        _dialogState.update { it.copy(showDisablePinDialog = false) }
    }

    fun confirmDisablePin() {
        _dialogState.update { it.copy(showDisablePinDialog = false) }
        clearPin()
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDynamicColor(enabled)
        }
    }

    fun setFingerprintEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFingerprintEnabled(enabled)
        }
    }

    /** Called as the screen comes back, perhaps from the system's autofill settings. */
    fun refreshAutofillStatus() {
        autofillEnabled.value = autofillStatusChecker.isEnabled()
    }

    fun dismissPinHint() {
        viewModelScope.launch {
            settingsRepository.setHasShownPinHint()
        }
    }

    fun onSortOrderChange(sortOrder: SortOrder) {
        viewModelScope.launch {
            settingsRepository.setSortOrder(sortOrder)
        }
    }

    fun onThemeChange(theme: AppTheme) {
        viewModelScope.launch {
            settingsRepository.setAppTheme(theme)
        }
    }

    fun onAutoLockTimeoutChange(timeout: AutoLockTimeout) {
        _dialogState.update { it.copy(showAutoLockDialog = false) }
        viewModelScope.launch {
            settingsRepository.setAutoLockTimeout(timeout)
        }
    }

    fun showAutoLockDialog() {
        _dialogState.update { it.copy(showAutoLockDialog = true) }
    }

    fun dismissAutoLockDialog() {
        _dialogState.update { it.copy(showAutoLockDialog = false) }
    }

    fun showSortDialog() {
        _dialogState.update { it.copy(showSortDialog = true) }
    }

    fun dismissSortDialog() {
        _dialogState.update { it.copy(showSortDialog = false) }
    }

    fun showThemeDialog() {
        _dialogState.update { it.copy(showThemeDialog = true) }
    }

    fun dismissThemeDialog() {
        _dialogState.update { it.copy(showThemeDialog = false) }
    }
}

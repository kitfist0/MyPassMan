package my.passman.ui.screens.settings

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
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
import my.passman.ui.textOf
import my.passman.util.AutofillStatusChecker
import my.passman.util.BiometricAvailability
import my.passman.util.runSuspendCatching
import javax.crypto.BadPaddingException
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val backupManager: BackupManager,
    private val pickedFiles: PickedFiles,
    private val biometricAvailability: BiometricAvailability,
    private val autofillStatusChecker: AutofillStatusChecker,
    private val eventBus: AppEventBus,
    recordRepository: RecordRepository,
) : ViewModel() {
    private val _dialogState = MutableStateFlow(DialogState())

    // The system's to change, in its own settings: asked again whenever the screen comes back.
    private val autofillEnabled = MutableStateFlow(autofillStatusChecker.isEnabled())

    // Only launcher-triggering events (file pickers) go through this private
    // channel — it's collected exclusively by SettingsScreen, keeping every call into this
    // ViewModel scoped to that one screen. Toasts go through the shared AppEventBus instead,
    // since displaying one is a generic Context action, not a call back into this ViewModel.
    private val _events = Channel<SettingsEvent>(Channel.BUFFERED)
    val events: ReceiveChannel<SettingsEvent> = _events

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
                showBackupPasswordDialog = dialogState.showBackupPasswordDialog,
                showDisablePinDialog = dialogState.showDisablePinDialog,
                backupMode = dialogState.backupMode,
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
        val showBackupPasswordDialog: Boolean = false,
        val showDisablePinDialog: Boolean = false,
        val backupMode: BackupMode? = null,
    )

    sealed class SettingsEvent {
        data object RequestExportFile : SettingsEvent()

        data object RequestImportFile : SettingsEvent()
    }

    private var pendingPassword = charArrayOf()

    fun onExportClick() {
        _dialogState.update {
            it.copy(
                showBackupPasswordDialog = true,
                backupMode = BackupMode.EXPORT,
            )
        }
    }

    fun onImportClick() {
        viewModelScope.launch {
            _events.send(SettingsEvent.RequestImportFile)
        }
    }

    private var pendingImportData: ByteArray? = null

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

    fun onImportFileSelected(uri: Uri) {
        viewModelScope.launch {
            runSuspendCatching { pickedFiles.read(uri) }.fold(
                onSuccess = { data ->
                    pendingImportData = data
                    _dialogState.update {
                        it.copy(
                            showBackupPasswordDialog = true,
                            backupMode = BackupMode.IMPORT,
                        )
                    }
                },
                onFailure = { e ->
                    eventBus.send(AppEvent.ShowToast(textOf(R.string.read_file_error, e.message.toString())))
                },
            )
        }
    }

    /**
     * An export is encrypted with a new password, which must meet every rule; an import is opened
     * with the one it was made with, whatever the rules were then.
     */
    fun checkBackupPassword(password: String): PasswordCheck =
        if (_dialogState.value.backupMode == BackupMode.EXPORT) {
            PasswordCheck.ofNew(password)
        } else {
            PasswordCheck.ofExisting(password)
        }

    fun onBackupPasswordEntered(password: String) {
        if (!checkBackupPassword(password).isAcceptable) return
        clearPendingPassword()
        pendingPassword = password.toCharArray()
        val mode = _dialogState.value.backupMode
        _dialogState.update { it.copy(showBackupPasswordDialog = false, backupMode = null) }

        viewModelScope.launch {
            if (mode == BackupMode.EXPORT) {
                _events.send(SettingsEvent.RequestExportFile)
            } else if (mode == BackupMode.IMPORT) {
                executeImport()
            }
        }
    }

    fun executeExport(uri: Uri) {
        viewModelScope.launch {
            val result =
                runSuspendCatching {
                    // `finally`, not code after the call: the password must be wiped even if the
                    // coroutine is cancelled mid-backup (runSuspendCatching rethrows cancellation).
                    // It is done with once the backup is encrypted, before the file is written.
                    val data =
                        try {
                            backupManager.exportDatabase(pendingPassword)
                        } finally {
                            clearPendingPassword()
                        }
                    pickedFiles.write(uri, data)
                }
            result.fold(
                onSuccess = { eventBus.send(AppEvent.ShowToast(textOf(R.string.export_success))) },
                onFailure = { e ->
                    eventBus.send(AppEvent.ShowToast(textOf(R.string.export_error, e.message.toString())))
                },
            )
        }
    }

    private fun executeImport() {
        val data = pendingImportData ?: return
        viewModelScope.launch {
            // `finally`, not code after the call: the password must be wiped even if the
            // coroutine is cancelled mid-backup (runSuspendCatching rethrows cancellation).
            val result =
                try {
                    runSuspendCatching { backupManager.importDatabase(data, pendingPassword) }
                } finally {
                    clearPendingPassword()
                    pendingImportData = null
                }
            result.fold(
                onSuccess = { eventBus.send(AppEvent.ShowToast(textOf(R.string.import_success))) },
                onFailure = { e ->
                    val message =
                        when (e) {
                            is BadPaddingException -> textOf(R.string.import_error_wrong_password)
                            is NewerBackupFormatException -> textOf(R.string.import_error_newer_app)
                            else -> textOf(R.string.import_error, e.message.toString())
                        }
                    eventBus.send(AppEvent.ShowToast(message))
                },
            )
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

    fun dismissBackupPasswordDialog() {
        _dialogState.update { it.copy(showBackupPasswordDialog = false, backupMode = null) }
        clearPendingPassword()
    }

    /**
     * Wipes the backup password from memory. Reassigning `charArrayOf()` alone only drops
     * the reference and leaves the old characters readable until GC — always go through here.
     */
    private fun clearPendingPassword() {
        pendingPassword.fill('\u0000')
        pendingPassword = charArrayOf()
    }
}

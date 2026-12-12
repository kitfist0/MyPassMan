package my.passman.ui.screens.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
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
import my.passman.ui.textOf
import my.passman.util.BackupManager
import my.passman.util.BiometricAvailability
import my.passman.util.runSuspendCatching
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.BadPaddingException
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val backupManager: BackupManager,
    private val biometricAvailability: BiometricAvailability,
    private val eventBus: AppEventBus,
    private val imageLoader: ImageLoader,
    recordRepository: RecordRepository,
) : ViewModel() {
    private val _dialogState = MutableStateFlow(DialogState())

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
        val showServiceIcons: Boolean,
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
            settingsRepository.showServiceIcons,
        ) { theme, dynamicColor, showServiceIcons -> AppearanceSettings(theme, dynamicColor, showServiceIcons) }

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
                showServiceIcons = appearance.showServiceIcons,
                isPinEnabled = pin.isPinEnabled,
                isFingerprintEnabled = pin.isFingerprintEnabled,
                autoLockTimeout = pin.autoLockTimeout,
                showPinHint = !pin.isPinEnabled && !pin.hasShownPinHint && pin.hasRecords,
                showSortDialog = dialogState.showSortDialog,
                showThemeDialog = dialogState.showThemeDialog,
                showAutoLockDialog = dialogState.showAutoLockDialog,
                showAboutDialog = dialogState.showAboutDialog,
                showBackupPasswordDialog = dialogState.showBackupPasswordDialog,
                showDisablePinDialog = dialogState.showDisablePinDialog,
                backupMode = dialogState.backupMode,
                syncProvider = sync.provider,
                syncAccountEmail = sync.accountEmail,
                lastSyncedAt = sync.lastSyncedAt,
                syncProblem = sync.problem,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            SettingsScreenState(),
        )

    private data class DialogState(
        val showSortDialog: Boolean = false,
        val showThemeDialog: Boolean = false,
        val showAutoLockDialog: Boolean = false,
        val showAboutDialog: Boolean = false,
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

    fun setShowServiceIcons(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowServiceIcons(enabled)
            // Turned off, nothing downloaded should stay behind either.
            if (!enabled) {
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            }
        }
    }

    fun setFingerprintEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFingerprintEnabled(enabled)
        }
    }

    fun dismissPinHint() {
        viewModelScope.launch {
            settingsRepository.setHasShownPinHint()
        }
    }

    fun onImportFileSelected(inputStream: InputStream) {
        viewModelScope.launch {
            runCatching { inputStream.use { it.readBytes() } }.fold(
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

    fun onBackupPasswordEntered(password: String) {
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

    fun executeExport(outputStream: OutputStream) {
        viewModelScope.launch {
            // `finally`, not code after the call: the password must be wiped even if the
            // coroutine is cancelled mid-backup (runSuspendCatching rethrows cancellation).
            val result =
                try {
                    runSuspendCatching { backupManager.exportDatabase(outputStream, pendingPassword) }
                } finally {
                    clearPendingPassword()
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
                        if (e is BadPaddingException) {
                            textOf(R.string.import_error_wrong_password)
                        } else {
                            textOf(R.string.import_error, e.message.toString())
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

    fun showAboutDialog() {
        _dialogState.update { it.copy(showAboutDialog = true) }
    }

    fun dismissAboutDialog() {
        _dialogState.update { it.copy(showAboutDialog = false) }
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

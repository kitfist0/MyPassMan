package my.passman.ui.screens.settings

import android.app.PendingIntent
import android.content.Intent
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
    private val googleSyncManager: GoogleSyncManager,
    private val yandexSyncManager: YandexSyncManager,
    private val yandexAuthManager: YandexAuthManager,
    private val syncScheduler: SyncScheduler,
    private val biometricAvailability: BiometricAvailability,
    private val eventBus: AppEventBus,
    recordRepository: RecordRepository,
) : ViewModel() {
    private val _dialogState = MutableStateFlow(DialogState())

    // Only launcher-triggering events (file pickers, Drive consent) go through this private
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
            settingsRepository.hasShownPinHint,
            // Only decides whether to suggest a PIN; the record list reports database errors.
            recordRepository.hasRecords().map { it.getOrDefault(false) },
        ) { pinHash, fingerprintEnabled, hasShownPinHint, hasRecords ->
            PinSettings(pinHash != null, fingerprintEnabled, hasShownPinHint, hasRecords)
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
                showPinHint = !pin.isPinEnabled && !pin.hasShownPinHint && pin.hasRecords,
                showSortDialog = dialogState.showSortDialog,
                showThemeDialog = dialogState.showThemeDialog,
                showAboutDialog = dialogState.showAboutDialog,
                showBackupPasswordDialog = dialogState.showBackupPasswordDialog,
                showDisablePinDialog = dialogState.showDisablePinDialog,
                showSyncProviderDialog = dialogState.showSyncProviderDialog,
                showSyncPassphraseDialog = dialogState.showSyncPassphraseDialog,
                syncPassphraseMode = dialogState.syncPassphraseMode,
                isSyncPassphraseWrong = dialogState.isSyncPassphraseWrong,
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

    init {
        viewModelScope.launch { loadSyncAccountEmail() }
    }

    private data class DialogState(
        val showSortDialog: Boolean = false,
        val showThemeDialog: Boolean = false,
        val showAboutDialog: Boolean = false,
        val showBackupPasswordDialog: Boolean = false,
        val showDisablePinDialog: Boolean = false,
        val showSyncProviderDialog: Boolean = false,
        val showSyncPassphraseDialog: Boolean = false,
        val syncPassphraseMode: SyncPassphraseMode = SyncPassphraseMode.NEW,
        val isSyncPassphraseWrong: Boolean = false,
        val backupMode: BackupMode? = null,
    )

    sealed class SettingsEvent {
        data object RequestExportFile : SettingsEvent()

        data object RequestImportFile : SettingsEvent()

        data class RequestDriveConsent(
            val pendingIntent: PendingIntent,
        ) : SettingsEvent()

        data class RequestYandexLogin(
            val intent: Intent,
        ) : SettingsEvent()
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

    fun showSyncProviderDialog() {
        _dialogState.update { it.copy(showSyncProviderDialog = true) }
    }

    fun dismissSyncProviderDialog() {
        _dialogState.update { it.copy(showSyncProviderDialog = false) }
    }

    fun dismissSyncPassphraseDialog() {
        _dialogState.update { it.copy(showSyncPassphraseDialog = false) }
        pendingSyncProvider = SyncProvider.NONE
        pendingSyncAccountEmail = null
        // Matters only when the dialog was reopened after a wrong passphrase or during a repair.
        viewModelScope.launch { abortSyncSetupIfPending() }
    }

    /** The user can't recall the existing backup's passphrase: ask for a new one to replace the backup with. */
    fun onForgotSyncPassphrase() {
        _dialogState.update { it.copy(syncPassphraseMode = SyncPassphraseMode.REPLACE, isSyncPassphraseWrong = false) }
    }

    private var isSettingUpSync = false
    private var isSelectingAccount = false

    // Set while the user relinks the current provider to fix a stuck sync: abandoning that must
    // leave the existing link in place rather than roll it back like a fresh setup.
    private var isRepairingSync = false

    // Set while a backup reset waits for the user to sign in or grant access: once they have, the
    // reset must go on — a plain sync would try to open the old backup with the new passphrase.
    private var isResettingBackup = false
    private var pendingSyncProvider: SyncProvider = SyncProvider.NONE
    private var pendingSyncAccountEmail: String? = null

    /**
     * Called after the user picks a provider from the sync provider dialog. The account (Google
     * consent / Yandex login) is chosen first — [onAccountSelected] only opens the passphrase
     * dialog once that succeeds — so a passphrase is never asked for before an account exists to
     * sync it to.
     */
    fun onSyncProviderSelected(provider: SyncProvider) {
        _dialogState.update { it.copy(showSyncProviderDialog = false) }
        if (provider == SyncProvider.NONE) {
            disableSync()
        } else {
            pendingSyncProvider = provider
            pendingSyncAccountEmail = null
            isSelectingAccount = true
            viewModelScope.launch { requestAccount(provider) }
        }
    }

    /** Called when the user taps the sync problem shown in Settings. */
    fun onSyncProblemClick() {
        when (uiState.value.syncProblem) {
            SyncProblem.AUTH_REQUIRED -> syncNow()
            SyncProblem.INVALID_PASSPHRASE, SyncProblem.PASSPHRASE_UNAVAILABLE -> viewModelScope.launch { repairSync() }
            null -> Unit
        }
    }

    /**
     * Relinks the current provider through the regular setup — account, then the passphrase dialog
     * (asking for the existing backup's passphrase if there is one) — so the user can enter the
     * passphrase the backup now uses, or replace the backup.
     */
    private suspend fun repairSync() {
        val provider = settingsRepository.syncProvider.first()
        if (provider == SyncProvider.NONE) return
        isRepairingSync = true
        pendingSyncProvider = provider
        pendingSyncAccountEmail = null
        isSelectingAccount = true
        requestAccount(provider)
    }

    private suspend fun requestAccount(provider: SyncProvider) {
        when (provider) {
            SyncProvider.GOOGLE_DRIVE ->
                when (val result = googleSyncManager.authorize()) {
                    is GoogleDriveAuthResult.Authorized -> onGoogleAccountAuthorized(result.accessToken)
                    is GoogleDriveAuthResult.ConsentRequired ->
                        _events.send(SettingsEvent.RequestDriveConsent(result.pendingIntent))
                    is GoogleDriveAuthResult.Failed -> {
                        abortAccountSelection()
                        eventBus.send(AppEvent.ShowToast(textOf(R.string.google_sign_in_failed, result.message.toString())))
                    }
                }

            SyncProvider.YANDEX_DISK ->
                when (val result = yandexAuthManager.authorize()) {
                    is YandexAuthResult.Authorized -> onYandexAccountAuthorized(result.accessToken)
                    YandexAuthResult.LoginRequired -> _events.send(SettingsEvent.RequestYandexLogin(yandexAuthManager.loginIntent))
                }

            SyncProvider.NONE -> Unit
        }
    }

    private suspend fun loadSyncAccountEmail() {
        val provider = settingsRepository.syncProvider.first()
        if (provider == SyncProvider.NONE || !settingsRepository.syncAccountEmail.first().isNullOrBlank()) return

        val email =
            runSuspendCatching {
                when (provider) {
                    SyncProvider.GOOGLE_DRIVE ->
                        when (val result = googleSyncManager.authorize()) {
                            is GoogleDriveAuthResult.Authorized -> googleSyncManager.getAccountEmail(result.accessToken)
                            else -> null
                        }

                    SyncProvider.YANDEX_DISK ->
                        when (val result = yandexAuthManager.authorize()) {
                            is YandexAuthResult.Authorized -> yandexSyncManager.getAccountEmail(result.accessToken)
                            YandexAuthResult.LoginRequired -> null
                        }

                    SyncProvider.NONE -> null
                }
            }.getOrNull()
        if (!email.isNullOrBlank()) {
            settingsRepository.setSyncAccountEmail(provider, email)
        }
    }

    private suspend fun onGoogleAccountAuthorized(accessToken: String) {
        val email = runSuspendCatching { googleSyncManager.getAccountEmail(accessToken) }.getOrNull()
        val hasRemoteBackup = runSuspendCatching { googleSyncManager.hasRemoteBackup(accessToken) }.getOrDefault(false)
        onAccountSelected(email, hasRemoteBackup)
    }

    private suspend fun onYandexAccountAuthorized(accessToken: String) {
        val email = runSuspendCatching { yandexSyncManager.getAccountEmail(accessToken) }.getOrNull()
        val hasRemoteBackup = runSuspendCatching { yandexSyncManager.hasRemoteBackup(accessToken) }.getOrDefault(false)
        onAccountSelected(email, hasRemoteBackup)
    }

    /**
     * If the backup lookup fails, [hasRemoteBackup] is false and a new passphrase is asked for; that
     * is still safe, as the first sync decrypts an existing backup before uploading anything.
     */
    private fun onAccountSelected(
        email: String?,
        hasRemoteBackup: Boolean,
    ) {
        pendingSyncAccountEmail = email
        isSelectingAccount = false
        showSyncPassphraseDialog(if (hasRemoteBackup) SyncPassphraseMode.EXISTING else SyncPassphraseMode.NEW)
    }

    private fun showSyncPassphraseDialog(
        mode: SyncPassphraseMode,
        isWrong: Boolean = false,
    ) {
        _dialogState.update {
            it.copy(showSyncPassphraseDialog = true, syncPassphraseMode = mode, isSyncPassphraseWrong = isWrong)
        }
    }

    private fun abortAccountSelection() {
        isSelectingAccount = false
        isRepairingSync = false
        pendingSyncProvider = SyncProvider.NONE
        pendingSyncAccountEmail = null
    }

    /** Called once the local backup encryption passphrase has been entered. */
    fun enableSync(passphrase: String) {
        val provider = pendingSyncProvider
        val accountEmail = pendingSyncAccountEmail
        val mode = _dialogState.value.syncPassphraseMode
        _dialogState.update { it.copy(showSyncPassphraseDialog = false, isSyncPassphraseWrong = false) }
        viewModelScope.launch {
            // Switching away from Google straight to another provider: drop the Drive grant too.
            if (settingsRepository.syncProvider.first() == SyncProvider.GOOGLE_DRIVE && provider != SyncProvider.GOOGLE_DRIVE) {
                googleSyncManager.signOut()
            }
            // Background sync from a previous link must not run against the new account before
            // its first sync has settled; [finishSyncSetup] turns it back on.
            syncScheduler.disablePeriodicSync()
            settingsRepository.setSyncPassphrase(passphrase)
            settingsRepository.setSyncAccount(provider, accountEmail)
            isSettingUpSync = true
            isResettingBackup = mode == SyncPassphraseMode.REPLACE
            resumeSync()
        }
    }

    fun disableSync() {
        viewModelScope.launch {
            when (settingsRepository.syncProvider.first()) {
                SyncProvider.GOOGLE_DRIVE -> googleSyncManager.signOut()
                SyncProvider.YANDEX_DISK, SyncProvider.NONE -> Unit
            }
            syncScheduler.disablePeriodicSync()
            settingsRepository.clearSyncState()
        }
    }

    fun syncNow() {
        viewModelScope.launch { runSync() }
    }

    fun onYandexLoginResult(data: Intent?) {
        when (val result = yandexAuthManager.parseLoginResult(data)) {
            is YandexLoginResult.Authorized -> onYandexTokenReceived(result.accessToken)
            YandexLoginResult.Cancelled ->
                viewModelScope.launch { abortSyncSetupIfPending() }

            YandexLoginResult.Failed ->
                viewModelScope.launch {
                    abortSyncSetupIfPending()
                    eventBus.send(AppEvent.ShowToast(textOf(R.string.yandex_sign_in_failed)))
                }
        }
    }

    fun onYandexTokenReceived(accessToken: String) {
        viewModelScope.launch {
            yandexAuthManager.saveToken(accessToken)
            if (isSelectingAccount) {
                onYandexAccountAuthorized(accessToken)
            } else {
                resumeSync()
            }
        }
    }

    /** Runs the pass the user is waiting for: the pending backup reset, if any, or else a sync. */
    private suspend fun resumeSync() {
        if (isResettingBackup) runResetBackup() else runSync()
    }

    private suspend fun runResetBackup() {
        val result =
            when (settingsRepository.syncProvider.first()) {
                SyncProvider.GOOGLE_DRIVE -> googleSyncManager.resetRemoteBackup()
                SyncProvider.YANDEX_DISK -> yandexSyncManager.resetRemoteBackup()
                SyncProvider.NONE -> SyncResult.Disabled
            }
        when (result) {
            is SyncResult.ConsentRequired ->
                _events.send(SettingsEvent.RequestDriveConsent(result.pendingIntent))

            SyncResult.LoginRequired ->
                _events.send(SettingsEvent.RequestYandexLogin(yandexAuthManager.loginIntent))

            is SyncResult.Uploaded -> {
                finishSyncSetup()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.reset_backup_success)))
            }

            is SyncResult.Failed -> {
                abortSyncSetupIfPending()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.reset_backup_error, result.message.toString())))
            }

            else -> isResettingBackup = false
        }
    }

    fun onDriveConsentResult(granted: Boolean) {
        viewModelScope.launch {
            if (isSelectingAccount) {
                if (granted) {
                    requestAccount(pendingSyncProvider)
                } else {
                    abortAccountSelection()
                    eventBus.send(AppEvent.ShowToast(textOf(R.string.google_drive_access_denied)))
                }
                return@launch
            }
            if (granted) {
                resumeSync()
            } else {
                abortSyncSetupIfPending()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.google_drive_access_denied)))
            }
        }
    }

    /** The first sync of a new link went through: from now on, sync in the background too. */
    private fun finishSyncSetup() {
        if (isSettingUpSync) syncScheduler.enablePeriodicSync()
        isSettingUpSync = false
        isRepairingSync = false
        isResettingBackup = false
    }

    private suspend fun abortSyncSetupIfPending() {
        if (isSelectingAccount) {
            abortAccountSelection()
            return
        }
        if (isSettingUpSync) {
            if (isRepairingSync) {
                // Keep the link (it stays flagged as stuck) and its background sync.
                syncScheduler.enablePeriodicSync()
            } else {
                syncScheduler.disablePeriodicSync()
                settingsRepository.clearSyncState()
            }
        }
        isSettingUpSync = false
        isRepairingSync = false
        isResettingBackup = false
    }

    private suspend fun runSync() {
        val result =
            when (settingsRepository.syncProvider.first()) {
                SyncProvider.GOOGLE_DRIVE -> googleSyncManager.sync()
                SyncProvider.YANDEX_DISK -> yandexSyncManager.sync()
                SyncProvider.NONE -> SyncResult.Disabled
            }
        when (result) {
            is SyncResult.ConsentRequired ->
                _events.send(SettingsEvent.RequestDriveConsent(result.pendingIntent))

            SyncResult.LoginRequired ->
                _events.send(SettingsEvent.RequestYandexLogin(yandexAuthManager.loginIntent))

            is SyncResult.Uploaded -> {
                finishSyncSetup()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_uploaded)))
            }

            is SyncResult.Downloaded -> {
                finishSyncSetup()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_downloaded)))
            }

            is SyncResult.Merged -> {
                finishSyncSetup()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_merged)))
            }

            is SyncResult.UpToDate -> {
                finishSyncSetup()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_up_to_date)))
            }

            is SyncResult.Disabled -> isSettingUpSync = false

            is SyncResult.InvalidPassphrase ->
                if (isSettingUpSync) {
                    // Still setting up: let the user retry the passphrase (or choose to replace the
                    // backup) right away. Background sync stays off until setup succeeds.
                    showSyncPassphraseDialog(SyncPassphraseMode.EXISTING, isWrong = true)
                } else {
                    repairSync()
                }

            is SyncResult.Failed -> {
                abortSyncSetupIfPending()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_error, result.message.toString())))
            }
        }
    }
}

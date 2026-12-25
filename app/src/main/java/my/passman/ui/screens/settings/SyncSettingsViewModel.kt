package my.passman.ui.screens.settings

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
import my.passman.ui.textOf
import my.passman.util.runSuspendCatching
import javax.inject.Inject

/** Backs the cloud sync page: linking a provider, syncing, the passphrase and the cloud backup. */
@HiltViewModel
class SyncSettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val googleSyncManager: GoogleSyncManager,
    private val yandexSyncManager: YandexSyncManager,
    private val yandexAuthManager: YandexAuthManager,
    private val syncScheduler: SyncScheduler,
    private val eventBus: AppEventBus,
) : ViewModel() {
    private val _dialogState = MutableStateFlow(DialogState())
    private val isWorking = MutableStateFlow(false)
    private val isConnecting = MutableStateFlow(false)

    // Only events that launch a sign-in screen go through here; toasts use the shared AppEventBus.
    private val _events = Channel<SyncSettingsEvent>(Channel.BUFFERED)
    val events: ReceiveChannel<SyncSettingsEvent> = _events

    private data class DialogState(
        val showSyncPassphraseDialog: Boolean = false,
        val syncPassphraseMode: SyncPassphraseMode = SyncPassphraseMode.NEW,
        val isSyncPassphraseWrong: Boolean = false,
        val showDisableSyncDialog: Boolean = false,
        val showDeleteBackupDialog: Boolean = false,
        val selectedProvider: SyncProvider = SyncProvider.GOOGLE_DRIVE,
        val isVerifyingToRevealPassphrase: Boolean = false,
        val revealedPassphrase: String? = null,
    )

    private data class SyncSettings(
        val provider: SyncProvider,
        val accountEmail: String?,
        val lastSyncedAt: Long?,
        val problem: SyncProblem?,
        val isPinEnabled: Boolean,
    )

    private val syncSettings =
        combine(
            settingsRepository.syncProvider,
            settingsRepository.syncAccountEmail,
            settingsRepository.lastSyncedAt,
            settingsRepository.syncProblem,
            settingsRepository.pinHash,
        ) { provider, accountEmail, lastSyncedAt, problem, pinHash ->
            SyncSettings(provider, accountEmail, lastSyncedAt, problem, isPinEnabled = pinHash != null)
        }

    val uiState: StateFlow<SyncSettingsScreenState> =
        combine(syncSettings, _dialogState, isWorking, isConnecting) { sync, dialogs, working, connecting ->
            SyncSettingsScreenState(
                syncProvider = sync.provider,
                syncAccountEmail = sync.accountEmail,
                lastSyncedAt = sync.lastSyncedAt,
                syncProblem = sync.problem,
                isWorking = working,
                isConnecting = connecting,
                showSyncPassphraseDialog = dialogs.showSyncPassphraseDialog,
                syncPassphraseMode = dialogs.syncPassphraseMode,
                isSyncPassphraseWrong = dialogs.isSyncPassphraseWrong,
                showDisableSyncDialog = dialogs.showDisableSyncDialog,
                showDeleteBackupDialog = dialogs.showDeleteBackupDialog,
                selectedProvider = dialogs.selectedProvider,
                canRevealPassphrase = sync.provider != SyncProvider.NONE && sync.isPinEnabled,
                isVerifyingToRevealPassphrase = dialogs.isVerifyingToRevealPassphrase,
                revealedPassphrase = dialogs.revealedPassphrase,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            SyncSettingsScreenState(),
        )

    init {
        viewModelScope.launch { loadSyncAccountEmail() }
    }

    sealed class SyncSettingsEvent {
        data class RequestDriveConsent(
            val pendingIntent: PendingIntent,
        ) : SyncSettingsEvent()

        data class RequestYandexLogin(
            val intent: Intent,
        ) : SyncSettingsEvent()
    }

    /** What to run once the user has signed in or granted access, when a pass had to stop for that. */
    private enum class PendingAction { SYNC, RESET_BACKUP, CHANGE_PASSPHRASE, DELETE_BACKUP }

    private var pendingAction = PendingAction.SYNC
    private var isSettingUpSync = false
    private var isSelectingAccount = false

    // Set while the user relinks the current provider to fix a stuck sync: abandoning that must
    // leave the existing link in place rather than roll it back like a fresh setup.
    private var isRepairingSync = false
    private var pendingSyncProvider: SyncProvider = SyncProvider.NONE
    private var pendingSyncAccountEmail: String? = null

    // The passphrase a change replaces, put back if the change does not go through.
    private var passphraseBeforeChange: CharArray? = null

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

    fun showDisableSyncDialog() {
        _dialogState.update { it.copy(showDisableSyncDialog = true) }
    }

    fun dismissDisableSyncDialog() {
        _dialogState.update { it.copy(showDisableSyncDialog = false) }
    }

    fun confirmDisableSync() {
        _dialogState.update { it.copy(showDisableSyncDialog = false) }
        viewModelScope.launch { unlinkSync() }
    }

    fun showDeleteBackupDialog() {
        _dialogState.update { it.copy(showDeleteBackupDialog = true) }
    }

    fun dismissDeleteBackupDialog() {
        _dialogState.update { it.copy(showDeleteBackupDialog = false) }
    }

    /** Deletes the cloud backup and then turns sync off on this device. */
    fun confirmDeleteBackup() {
        _dialogState.update { it.copy(showDeleteBackupDialog = false) }
        viewModelScope.launch {
            pendingAction = PendingAction.DELETE_BACKUP
            runDeleteBackup()
        }
    }

    /** Asks for a new passphrase to make the backup again under; see [SyncPassphraseMode.CHANGE]. */
    fun showChangePassphraseDialog() {
        showSyncPassphraseDialog(SyncPassphraseMode.CHANGE)
    }

    /**
     * Starts linking [provider] while sync is off (see [connectSelectedProvider]). The account (Google
     * consent / Yandex login) is chosen first — [onAccountSelected] only opens the passphrase
     * dialog once that succeeds — so a passphrase is never asked for before an account exists to
     * sync it to.
     */
    fun onSyncProviderSelected(provider: SyncProvider) {
        if (provider == SyncProvider.NONE) return
        isConnecting.value = true
        pendingSyncProvider = provider
        pendingSyncAccountEmail = null
        isSelectingAccount = true
        viewModelScope.launch { requestAccount(provider) }
    }

    /** Picks the provider to connect to while sync is off; only one can be linked. */
    fun selectProvider(provider: SyncProvider) {
        _dialogState.update { it.copy(selectedProvider = provider) }
    }

    /** Starts linking the provider picked with [selectProvider]. */
    fun connectSelectedProvider() {
        onSyncProviderSelected(_dialogState.value.selectedProvider)
    }

    /**
     * Starts showing the passphrase, which unlocks the cloud backup: the PIN (or fingerprint) is
     * asked for first, every time. Without a PIN anyone holding the unlocked phone could read it,
     * so it is not offered then.
     */
    fun onRevealPassphraseClick() {
        if (!uiState.value.canRevealPassphrase) return
        _dialogState.update { it.copy(isVerifyingToRevealPassphrase = true) }
    }

    fun cancelRevealPassphrase() {
        _dialogState.update { it.copy(isVerifyingToRevealPassphrase = false) }
    }

    /** The PIN screen confirmed the user: show the passphrase. */
    fun onRevealPassphraseVerified() {
        if (!_dialogState.value.isVerifyingToRevealPassphrase) return
        _dialogState.update { it.copy(isVerifyingToRevealPassphrase = false) }
        viewModelScope.launch {
            val passphrase = settingsRepository.getSyncPassphrase()
            if (passphrase == null) {
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_passphrase_not_stored)))
                return@launch
            }
            _dialogState.update { it.copy(revealedPassphrase = String(passphrase)) }
            passphrase.fill('\u0000')
        }
    }

    /** Takes the passphrase off screen: the dialog was closed or the app left the foreground. */
    fun hidePassphrase() {
        _dialogState.update { it.copy(revealedPassphrase = null, isVerifyingToRevealPassphrase = false) }
    }

    /** Called when the user taps the problem stuck sync shows. */
    fun onSyncProblemClick() {
        when (uiState.value.syncProblem) {
            // Tapping tries again: after an update, that is all it takes.
            SyncProblem.AUTH_REQUIRED, SyncProblem.APP_UPDATE_REQUIRED -> syncNow()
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
                        _events.send(SyncSettingsEvent.RequestDriveConsent(result.pendingIntent))
                    is GoogleDriveAuthResult.Failed -> {
                        abortAccountSelection()
                        eventBus.send(AppEvent.ShowToast(textOf(R.string.google_sign_in_failed, result.message.toString())))
                    }
                }

            SyncProvider.YANDEX_DISK ->
                when (val result = yandexAuthManager.authorize()) {
                    is YandexAuthResult.Authorized -> onYandexAccountAuthorized(result.accessToken)
                    YandexAuthResult.LoginRequired -> _events.send(SyncSettingsEvent.RequestYandexLogin(yandexAuthManager.loginIntent))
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
        isConnecting.value = false
        isSelectingAccount = false
        isRepairingSync = false
        pendingSyncProvider = SyncProvider.NONE
        pendingSyncAccountEmail = null
    }

    /** An existing backup's passphrase predates nothing we can check, so only a new one must meet the rules. */
    fun checkSyncPassphrase(passphrase: String): PasswordCheck =
        if (_dialogState.value.syncPassphraseMode == SyncPassphraseMode.EXISTING) {
            PasswordCheck.ofExisting(passphrase)
        } else {
            PasswordCheck.ofNew(passphrase)
        }

    /** Called once the passphrase dialog is confirmed. */
    fun enableSync(passphrase: String) {
        if (!checkSyncPassphrase(passphrase).isAcceptable) return
        val mode = _dialogState.value.syncPassphraseMode
        _dialogState.update { it.copy(showSyncPassphraseDialog = false, isSyncPassphraseWrong = false) }
        if (mode == SyncPassphraseMode.CHANGE) {
            viewModelScope.launch { changePassphrase(passphrase) }
            return
        }
        val provider = pendingSyncProvider
        val accountEmail = pendingSyncAccountEmail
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
            pendingAction = if (mode == SyncPassphraseMode.REPLACE) PendingAction.RESET_BACKUP else PendingAction.SYNC
            resumeSync()
        }
    }

    /**
     * Makes the backup again from this device's vault under [passphrase]. Changes made on other
     * devices and not yet synced are lost, and they need the new passphrase to sync again.
     */
    private suspend fun changePassphrase(passphrase: String) {
        clearPassphraseBeforeChange()
        passphraseBeforeChange = settingsRepository.getSyncPassphrase()
        settingsRepository.setSyncPassphrase(passphrase)
        pendingAction = PendingAction.CHANGE_PASSPHRASE
        runResetBackup()
    }

    /** The change did not go through: the backup is still under the old passphrase, so keep using it. */
    private suspend fun restorePassphraseBeforeChange() {
        passphraseBeforeChange?.let { settingsRepository.setSyncPassphrase(String(it)) }
        clearPassphraseBeforeChange()
    }

    private fun clearPassphraseBeforeChange() {
        passphraseBeforeChange?.fill('\u0000')
        passphraseBeforeChange = null
    }

    /** Turns sync off on this device; the cloud backup stays. */
    private suspend fun unlinkSync() {
        when (settingsRepository.syncProvider.first()) {
            SyncProvider.GOOGLE_DRIVE -> googleSyncManager.signOut()
            SyncProvider.YANDEX_DISK, SyncProvider.NONE -> Unit
        }
        syncScheduler.disablePeriodicSync()
        settingsRepository.clearSyncState()
    }

    fun syncNow() {
        viewModelScope.launch {
            pendingAction = PendingAction.SYNC
            runSync()
        }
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

    /** Runs the pass the user is waiting for, once they have signed in or granted access. */
    private suspend fun resumeSync() {
        when (pendingAction) {
            PendingAction.SYNC -> runSync()
            PendingAction.RESET_BACKUP, PendingAction.CHANGE_PASSPHRASE -> runResetBackup()
            PendingAction.DELETE_BACKUP -> runDeleteBackup()
        }
    }

    private suspend fun <T> working(block: suspend () -> T): T {
        isWorking.value = true
        return try {
            block()
        } finally {
            isWorking.value = false
        }
    }

    /** Asks for the sign-in a pass stopped for; true if it did. */
    private suspend fun requestSignInIfNeeded(result: SyncResult): Boolean {
        when (result) {
            is SyncResult.ConsentRequired -> _events.send(SyncSettingsEvent.RequestDriveConsent(result.pendingIntent))
            SyncResult.LoginRequired -> _events.send(SyncSettingsEvent.RequestYandexLogin(yandexAuthManager.loginIntent))
            else -> return false
        }
        return true
    }

    private suspend fun runResetBackup() {
        val result =
            working {
                when (settingsRepository.syncProvider.first()) {
                    SyncProvider.GOOGLE_DRIVE -> googleSyncManager.resetRemoteBackup()
                    SyncProvider.YANDEX_DISK -> yandexSyncManager.resetRemoteBackup()
                    SyncProvider.NONE -> SyncResult.Disabled
                }
            }
        if (requestSignInIfNeeded(result)) return
        val isChange = pendingAction == PendingAction.CHANGE_PASSPHRASE
        when (result) {
            is SyncResult.Uploaded -> {
                clearPassphraseBeforeChange()
                finishSyncSetup()
                val message = if (isChange) R.string.sync_passphrase_changed else R.string.reset_backup_success
                eventBus.send(AppEvent.ShowToast(textOf(message)))
            }

            is SyncResult.Failed -> {
                abortSyncSetupIfPending()
                val message = if (isChange) R.string.sync_passphrase_change_error else R.string.reset_backup_error
                eventBus.send(AppEvent.ShowToast(textOf(message, result.message.toString())))
            }

            else -> {
                if (isChange) restorePassphraseBeforeChange()
                pendingAction = PendingAction.SYNC
            }
        }
    }

    private suspend fun runDeleteBackup() {
        val result =
            working {
                when (settingsRepository.syncProvider.first()) {
                    SyncProvider.GOOGLE_DRIVE -> googleSyncManager.deleteRemoteBackup()
                    SyncProvider.YANDEX_DISK -> yandexSyncManager.deleteRemoteBackup()
                    SyncProvider.NONE -> SyncResult.Disabled
                }
            }
        if (requestSignInIfNeeded(result)) return
        pendingAction = PendingAction.SYNC
        when (result) {
            SyncResult.BackupDeleted -> {
                unlinkSync()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.delete_backup_success)))
            }

            is SyncResult.Failed ->
                eventBus.send(AppEvent.ShowToast(textOf(R.string.delete_backup_error, result.message.toString())))

            else -> Unit
        }
    }

    /** The first sync of a new link went through: from now on, sync in the background too. */
    private fun finishSyncSetup() {
        if (isSettingUpSync) syncScheduler.enablePeriodicSync()
        isConnecting.value = false
        isSettingUpSync = false
        isRepairingSync = false
        pendingAction = PendingAction.SYNC
    }

    private suspend fun abortSyncSetupIfPending() {
        if (isSelectingAccount) {
            abortAccountSelection()
            return
        }
        if (pendingAction == PendingAction.CHANGE_PASSPHRASE) restorePassphraseBeforeChange()
        if (isSettingUpSync) {
            if (isRepairingSync) {
                // Keep the link (it stays flagged as stuck) and its background sync.
                syncScheduler.enablePeriodicSync()
            } else {
                syncScheduler.disablePeriodicSync()
                settingsRepository.clearSyncState()
            }
        }
        isConnecting.value = false
        isSettingUpSync = false
        isRepairingSync = false
        pendingAction = PendingAction.SYNC
    }

    private suspend fun runSync() {
        val result =
            working {
                when (settingsRepository.syncProvider.first()) {
                    SyncProvider.GOOGLE_DRIVE -> googleSyncManager.sync()
                    SyncProvider.YANDEX_DISK -> yandexSyncManager.sync()
                    SyncProvider.NONE -> SyncResult.Disabled
                }
            }
        if (requestSignInIfNeeded(result)) return
        val message =
            when (result) {
                SyncResult.Uploaded -> R.string.sync_uploaded
                SyncResult.Downloaded -> R.string.sync_downloaded
                SyncResult.Merged -> R.string.sync_merged
                SyncResult.UpToDate -> R.string.sync_up_to_date
                else -> null
            }
        if (message != null) {
            finishSyncSetup()
            eventBus.send(AppEvent.ShowToast(textOf(message)))
            return
        }
        when (result) {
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

            SyncResult.AppUpdateRequired -> {
                // Setup does not go on: the backup cannot be synced with until the app is updated.
                abortSyncSetupIfPending()
                eventBus.send(AppEvent.ShowToast(textOf(R.string.sync_problem_app_update_required)))
            }

            else -> {
                isConnecting.value = false
                isSettingUpSync = false
            }
        }
    }

    override fun onCleared() {
        clearPassphraseBeforeChange()
    }
}

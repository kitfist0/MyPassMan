package my.passman.ui.screens.settings

import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider

data class SyncSettingsScreenState(
    val syncProvider: SyncProvider = SyncProvider.NONE,
    val syncAccountEmail: String? = null,
    val lastSyncedAt: Long? = null,
    val syncProblem: SyncProblem? = null,
    /** A sync, backup reset or deletion the user started is running. */
    val isWorking: Boolean = false,
    /** A provider is being linked: from Connect through sign-in and the passphrase to the first sync. */
    val isConnecting: Boolean = false,
    /** The provider picked on the page shown while sync is off, to connect to; the first one by default. */
    val selectedProvider: SyncProvider = SyncProvider.GOOGLE_DRIVE,
    val showSyncPassphraseDialog: Boolean = false,
    val syncPassphraseMode: SyncPassphraseMode = SyncPassphraseMode.NEW,
    val isSyncPassphraseWrong: Boolean = false,
    val showDisableSyncDialog: Boolean = false,
    val showDeleteBackupDialog: Boolean = false,
    /** The passphrase can be shown: sync is linked and a PIN guards the app. */
    val canRevealPassphrase: Boolean = false,
    /** The PIN is being asked for before the passphrase is shown. */
    val isVerifyingToRevealPassphrase: Boolean = false,
    /** The passphrase, while the user has it on screen; null otherwise. */
    val revealedPassphrase: String? = null,
)

/** What the sync passphrase dialog asks for. */
enum class SyncPassphraseMode {
    /** The account holds no backup yet: choose a new passphrase. */
    NEW,

    /** The account already holds a backup: enter the passphrase it was encrypted with. */
    EXISTING,

    /** The user forgot that passphrase: choose a new one, and the old backup gets replaced. */
    REPLACE,

    /** Sync works and the user wants another passphrase: the backup is made again under it. */
    CHANGE,
}

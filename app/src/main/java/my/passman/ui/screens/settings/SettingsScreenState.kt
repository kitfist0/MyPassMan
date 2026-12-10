package my.passman.ui.screens.settings

import my.passman.data.AppTheme
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider

data class SettingsScreenState(
    val sortOrder: SortOrder = SortOrder.BY_NAME,
    val theme: AppTheme = AppTheme.SYSTEM,
    val isDynamicColorEnabled: Boolean = false,
    val isPinEnabled: Boolean = false,
    val isFingerprintEnabled: Boolean = false,
    val showPinHint: Boolean = false,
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
    val syncProvider: SyncProvider = SyncProvider.NONE,
    val syncAccountEmail: String? = null,
    val lastSyncedAt: Long? = null,
    val syncProblem: SyncProblem? = null,
)

enum class BackupMode {
    EXPORT,
    IMPORT,
}

/** What the sync passphrase dialog asks for while sync is being set up. */
enum class SyncPassphraseMode {
    /** The account holds no backup yet: choose a new passphrase. */
    NEW,

    /** The account already holds a backup: enter the passphrase it was encrypted with. */
    EXISTING,

    /** The user forgot that passphrase: choose a new one, and the old backup gets replaced. */
    REPLACE,
}

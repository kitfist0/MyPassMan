package my.passman.ui.screens.settings

import my.passman.data.AppTheme
import my.passman.data.AutoLockTimeout
import my.passman.data.SortOrder
import my.passman.data.SyncProblem
import my.passman.data.SyncProvider

data class SettingsScreenState(
    val sortOrder: SortOrder = SortOrder.BY_NAME,
    val theme: AppTheme = AppTheme.SYSTEM,
    val isDynamicColorEnabled: Boolean = false,
    val showServiceIcons: Boolean = true,
    val isPinEnabled: Boolean = false,
    val isFingerprintEnabled: Boolean = false,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.DEFAULT,
    val showPinHint: Boolean = false,
    val showSortDialog: Boolean = false,
    val showThemeDialog: Boolean = false,
    val showAutoLockDialog: Boolean = false,
    val showAboutDialog: Boolean = false,
    val showBackupPasswordDialog: Boolean = false,
    val showDisablePinDialog: Boolean = false,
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

package my.passman.ui.screens.settings

import my.passman.data.settings.AppTheme
import my.passman.data.settings.AutoLockTimeout
import my.passman.data.settings.SortOrder
import my.passman.data.settings.SyncProblem
import my.passman.data.settings.SyncProvider

data class SettingsScreenState(
    val sortOrder: SortOrder = SortOrder.BY_NAME,
    val theme: AppTheme = AppTheme.SYSTEM,
    val isDynamicColorEnabled: Boolean = false,
    val isPinEnabled: Boolean = false,
    val isFingerprintEnabled: Boolean = false,
    val isAutofillEnabled: Boolean = false,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.DEFAULT,
    val showPinHint: Boolean = false,
    val showSortDialog: Boolean = false,
    val showThemeDialog: Boolean = false,
    val showAutoLockDialog: Boolean = false,
    val showDisablePinDialog: Boolean = false,
    val syncProvider: SyncProvider = SyncProvider.NONE,
    val syncAccountEmail: String? = null,
    val lastSyncedAt: Long? = null,
    val syncProblem: SyncProblem? = null,
)

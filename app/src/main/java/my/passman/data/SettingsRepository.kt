package my.passman.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val sortOrder: Flow<SortOrder> =
        dataStore.data
            .map { preferences ->
                val sortOrderName = preferences[SORT_ORDER] ?: SortOrder.BY_NAME.name
                SortOrder.valueOf(sortOrderName)
            }

    val appTheme: Flow<AppTheme> =
        dataStore.data
            .map { preferences ->
                val themeName = preferences[APP_THEME] ?: AppTheme.SYSTEM.name
                AppTheme.valueOf(themeName)
            }

    /** Material You colors from the wallpaper (Android 12+) instead of the brand palette. */
    val dynamicColor: Flow<Boolean> =
        dataStore.data
            .map { preferences -> preferences[DYNAMIC_COLOR] ?: false }

    /** Icons of the records' services, downloaded by domain (see DuckDuckGoFaviconSource). */
    val showServiceIcons: Flow<Boolean> =
        dataStore.data
            .map { preferences -> preferences[SHOW_SERVICE_ICONS] ?: true }

    val pinHash: Flow<String?> =
        dataStore.data
            .map { preferences -> preferences[PIN_HASH] }

    val pinLength: Flow<Int> =
        dataStore.data
            .map { preferences -> preferences[PIN_LENGTH] ?: 4 }

    val autoLockTimeout: Flow<AutoLockTimeout> =
        dataStore.data
            .map { preferences ->
                preferences[AUTO_LOCK_TIMEOUT]?.let { name ->
                    runCatching { AutoLockTimeout.valueOf(name) }.getOrNull()
                } ?: AutoLockTimeout.DEFAULT
            }

    val fingerprintEnabled: Flow<Boolean> =
        dataStore.data
            .map { preferences -> preferences[FINGERPRINT_ENABLED] ?: false }

    val hasShownLongPressHint: Flow<Boolean> =
        dataStore.data
            .map { preferences -> preferences[HAS_SHOWN_LONG_PRESS_HINT] ?: false }

    val hasShownPinHint: Flow<Boolean> =
        dataStore.data
            .map { preferences -> preferences[HAS_SHOWN_PIN_HINT] ?: false }

    val syncProvider: Flow<SyncProvider> =
        dataStore.data
            .map { preferences ->
                preferences[SYNC_PROVIDER]?.let { name ->
                    runCatching { SyncProvider.valueOf(name) }.getOrNull()
                } ?: SyncProvider.NONE
            }

    val syncProblem: Flow<SyncProblem?> =
        dataStore.data
            .map { preferences ->
                preferences[SYNC_PROBLEM]?.let { name -> runCatching { SyncProblem.valueOf(name) }.getOrNull() }
            }

    suspend fun setSyncProblem(problem: SyncProblem?) {
        dataStore.edit { preferences ->
            if (problem == null) preferences.remove(SYNC_PROBLEM) else preferences[SYNC_PROBLEM] = problem.name
        }
    }

    val syncAccountEmail: Flow<String?> =
        dataStore.data
            .map { preferences -> preferences[SYNC_ACCOUNT_EMAIL] }

    val lastSyncedAt: Flow<Long?> =
        dataStore.data
            .map { preferences -> preferences[LAST_SYNCED_AT] }

    val lastSyncedLocalChangedAt: Flow<Long?> =
        dataStore.data
            .map { preferences -> preferences[LAST_SYNCED_LOCAL_CHANGED_AT] }

    val lastSyncedContentTimestamp: Flow<Long?> =
        dataStore.data
            .map { preferences -> preferences[LAST_SYNCED_CONTENT_TIMESTAMP] }

    /**
     * Links sync to [provider]'s account. This always starts a new link: the last-sync markers
     * describe whatever backup was linked before (another provider or account, or a state restored
     * from an Android backup), so they are dropped — otherwise the first sync would compare against
     * that backup's history and could overwrite this one's data. A Yandex token is only kept while
     * Yandex is the provider.
     */
    suspend fun setSyncAccount(
        provider: SyncProvider,
        email: String?,
    ) {
        dataStore.edit { preferences ->
            preferences[SYNC_PROVIDER] = provider.name
            preferences.remove(SYNC_PROBLEM)
            preferences.remove(LAST_SYNCED_AT)
            preferences.remove(LAST_SYNCED_LOCAL_CHANGED_AT)
            preferences.remove(LAST_SYNCED_CONTENT_TIMESTAMP)
            if (provider != SyncProvider.YANDEX_DISK) preferences.remove(YANDEX_ACCESS_TOKEN)
            if (email.isNullOrBlank()) {
                preferences.remove(SYNC_ACCOUNT_EMAIL)
            } else {
                preferences[SYNC_ACCOUNT_EMAIL] = email
            }
        }
    }

    suspend fun setSyncAccountEmail(
        provider: SyncProvider,
        email: String,
    ) {
        dataStore.edit { preferences ->
            if (preferences[SYNC_PROVIDER] == provider.name) {
                preferences[SYNC_ACCOUNT_EMAIL] = email
            }
        }
    }

    suspend fun setYandexAccessToken(token: String) {
        dataStore.edit { preferences ->
            preferences[YANDEX_ACCESS_TOKEN] = DeviceBoundCipher.encryptToString(token)
        }
    }

    suspend fun getYandexAccessToken(): String? {
        val encrypted =
            dataStore.data
                .map { it[YANDEX_ACCESS_TOKEN] }
                .first() ?: return null
        return runCatching { DeviceBoundCipher.decryptFromString(encrypted) }.getOrNull()
    }

    suspend fun setSyncPassphrase(passphrase: String) {
        dataStore.edit { preferences ->
            preferences[SYNC_PASSPHRASE] = DeviceBoundCipher.encryptToString(passphrase)
        }
    }

    suspend fun getSyncPassphrase(): CharArray? {
        val encrypted =
            dataStore.data
                .map { it[SYNC_PASSPHRASE] }
                .first() ?: return null
        return runCatching {
            DeviceBoundCipher.decryptFromString(encrypted).toCharArray()
        }.getOrElse {
            // The Keystore key is device-local and never backed up; if this value was
            // restored from a backup onto a new device/install, the key won't exist.
            null
        }
    }

    suspend fun clearSyncState() {
        DeviceBoundCipher.clearKey()
        dataStore.edit { preferences ->
            preferences.remove(SYNC_PROVIDER)
            preferences.remove(SYNC_PROBLEM)
            preferences.remove(SYNC_ACCOUNT_EMAIL)
            preferences.remove(SYNC_PASSPHRASE)
            preferences.remove(YANDEX_ACCESS_TOKEN)
            preferences.remove(LAST_SYNCED_AT)
            preferences.remove(LAST_SYNCED_LOCAL_CHANGED_AT)
            preferences.remove(LAST_SYNCED_CONTENT_TIMESTAMP)
        }
    }

    suspend fun recordSyncSuccess(
        localChangedAt: Long,
        contentTimestamp: Long,
    ) {
        dataStore.edit { preferences ->
            preferences[LAST_SYNCED_AT] = System.currentTimeMillis()
            preferences[LAST_SYNCED_LOCAL_CHANGED_AT] = localChangedAt
            preferences[LAST_SYNCED_CONTENT_TIMESTAMP] = contentTimestamp
        }
    }

    suspend fun setSortOrder(sortOrder: SortOrder) {
        dataStore.edit { preferences ->
            preferences[SORT_ORDER] = sortOrder.name
        }
    }

    suspend fun setAppTheme(theme: AppTheme) {
        dataStore.edit { preferences ->
            preferences[APP_THEME] = theme.name
        }
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        dataStore.edit { preferences ->
            preferences[AUTO_LOCK_TIMEOUT] = timeout.name
        }
    }

    suspend fun setShowServiceIcons(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_SERVICE_ICONS] = enabled
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun setPin(pin: String) {
        val hash = withContext(Dispatchers.Default) { PinHasher.hash(pin) }
        dataStore.edit { preferences ->
            preferences[PIN_HASH] = hash
            preferences[PIN_LENGTH] = pin.length
        }
    }

    suspend fun clearPin() {
        dataStore.edit { preferences ->
            preferences.remove(PIN_HASH)
            preferences.remove(PIN_LENGTH)
            preferences.remove(FINGERPRINT_ENABLED)
        }
    }

    suspend fun setFingerprintEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[FINGERPRINT_ENABLED] = enabled
        }
    }

    suspend fun setHasShownLongPressHint() {
        dataStore.edit { preferences ->
            preferences[HAS_SHOWN_LONG_PRESS_HINT] = true
        }
    }

    suspend fun setHasShownPinHint() {
        dataStore.edit { preferences ->
            preferences[HAS_SHOWN_PIN_HINT] = true
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        val storedHash = pinHash.first() ?: return false
        val isValid = withContext(Dispatchers.Default) { PinHasher.verify(pin, storedHash) }
        // The plain PIN is only available on a successful unlock, so that is the
        // one chance to upgrade a legacy SHA-256 hash to Argon2id.
        if (isValid && PinHasher.isLegacy(storedHash)) {
            setPin(pin)
        }
        return isValid
    }

    private companion object {
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val APP_THEME = stringPreferencesKey("app_theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SHOW_SERVICE_ICONS = booleanPreferencesKey("show_service_icons")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_LENGTH = intPreferencesKey("pin_length")
        val FINGERPRINT_ENABLED = booleanPreferencesKey("fingerprint_enabled")
        val AUTO_LOCK_TIMEOUT = stringPreferencesKey("auto_lock_timeout")
        val HAS_SHOWN_LONG_PRESS_HINT = booleanPreferencesKey("has_shown_long_press_hint")
        val HAS_SHOWN_PIN_HINT = booleanPreferencesKey("has_shown_pin_hint")
        val SYNC_PROVIDER = stringPreferencesKey("sync_provider")
        val SYNC_ACCOUNT_EMAIL = stringPreferencesKey("sync_account_email")
        val SYNC_PROBLEM = stringPreferencesKey("sync_problem")
        val SYNC_PASSPHRASE = stringPreferencesKey("sync_passphrase")
        val YANDEX_ACCESS_TOKEN = stringPreferencesKey("yandex_access_token")
        val LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
        val LAST_SYNCED_LOCAL_CHANGED_AT = longPreferencesKey("last_synced_local_changed_at")
        val LAST_SYNCED_CONTENT_TIMESTAMP = longPreferencesKey("last_synced_content_timestamp")
    }
}

package my.passman.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import my.passman.sync.SyncProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SettingsRepositorySyncAccountTest {
    @TempDir
    lateinit var dir: File

    private fun TestScope.repository(): Pair<SettingsRepository, DataStore<Preferences>> {
        val dataStore =
            PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "settings.preferences_pb") }
        return SettingsRepository(dataStore) to dataStore
    }

    @Test
    fun setSyncAccount_dropsMarkersOfThePreviousLink() =
        runTest {
            val (repository, _) = repository()
            repository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, "user@gmail.com")
            repository.recordSyncSuccess(localChangedAt = 1_000L, contentTimestamp = 2_000L)

            repository.setSyncAccount(SyncProvider.YANDEX_DISK, "user@yandex.ru")

            assertEquals(SyncProvider.YANDEX_DISK, repository.syncProvider.first())
            assertEquals("user@yandex.ru", repository.syncAccountEmail.first())
            assertNull(repository.lastSyncedAt.first())
            assertNull(repository.lastSyncedLocalChangedAt.first())
            assertNull(repository.lastSyncedContentTimestamp.first())
        }

    @Test
    fun setSyncAccount_keepsYandexTokenOnlyForYandex() =
        runTest {
            val (repository, dataStore) = repository()
            dataStore.edit { it[YANDEX_TOKEN] = "wrapped-token" }

            repository.setSyncAccount(SyncProvider.YANDEX_DISK, null)
            assertEquals("wrapped-token", dataStore.data.first()[YANDEX_TOKEN])

            repository.setSyncAccount(SyncProvider.GOOGLE_DRIVE, null)
            assertNull(dataStore.data.first()[YANDEX_TOKEN])
        }

    private companion object {
        val YANDEX_TOKEN = stringPreferencesKey("yandex_access_token")
    }
}

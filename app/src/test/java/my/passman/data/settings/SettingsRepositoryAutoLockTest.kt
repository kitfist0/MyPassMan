package my.passman.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SettingsRepositoryAutoLockTest {
    @TempDir
    lateinit var dir: File

    private fun TestScope.dataStore() =
        PreferenceDataStoreFactory.create(scope = backgroundScope) { File(dir, "settings.preferences_pb") }

    @Test
    fun defaultsTo30Seconds() =
        runTest {
            val repository = SettingsRepository(dataStore())

            assertEquals(AutoLockTimeout.SECONDS_30, repository.autoLockTimeout.first())
        }

    @Test
    fun keepsTheChosenTimeout() =
        runTest {
            val repository = SettingsRepository(dataStore())

            repository.setAutoLockTimeout(AutoLockTimeout.MINUTES_5)

            assertEquals(AutoLockTimeout.MINUTES_5, repository.autoLockTimeout.first())
        }

    @Test
    fun unknownStoredValue_fallsBackToTheDefault() =
        runTest {
            val dataStore = dataStore()
            dataStore.edit { it[stringPreferencesKey("auto_lock_timeout")] = "HOUR_1" }

            assertEquals(AutoLockTimeout.DEFAULT, SettingsRepository(dataStore).autoLockTimeout.first())
        }
}

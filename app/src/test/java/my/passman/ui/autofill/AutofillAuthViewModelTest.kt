package my.passman.ui.autofill

import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import my.passman.data.record.Record
import my.passman.data.record.RecordRepository
import my.passman.data.settings.SettingsRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AutofillAuthViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val settingsRepository = mockk<SettingsRepository>()
    private val recordRepository = mockk<RecordRepository>()

    private lateinit var viewModel: AutofillAuthViewModel

    private val pinHashFlow = MutableStateFlow<String?>(null)

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { settingsRepository.pinHash } returns pinHashFlow
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `hasPin emits false when pin is null`() = runTest {
        viewModel = AutofillAuthViewModel(settingsRepository, recordRepository)

        viewModel.hasPin.test {
            assertNull(awaitItem()) // initial state

            pinHashFlow.value = null
            assertFalse(awaitItem()!!)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `hasPin emits true when pin is not null`() = runTest {
        viewModel = AutofillAuthViewModel(settingsRepository, recordRepository)

        viewModel.hasPin.test {
            assertNull(awaitItem()) // initial state

            pinHashFlow.value = "some_hash"
            assertTrue(awaitItem()!!)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `getRecordsForAutofill filters records correctly`() = runTest {
        val allRecords = listOf(
            createRecord(name = "Google", login = "user1", comment = ""),
            createRecord(name = "Facebook", login = "user2", comment = "Google login"),
            createRecord(name = "Twitter", login = "user3", comment = ""),
            createRecord(name = "GitHub", login = "google_user", comment = ""),
        )
        coEvery { recordRepository.getRecordsList() } returns Result.success(allRecords)

        viewModel = AutofillAuthViewModel(settingsRepository, recordRepository)

        var resultRecords: List<Record>? = null
        viewModel.getRecordsForAutofill("Google") { records ->
            resultRecords = records
        }

        advanceUntilIdle()

        assertEquals(3, resultRecords?.size)
        assertTrue(resultRecords?.any { it.name == "Google" } == true)
        assertTrue(resultRecords?.any { it.name == "Facebook" } == true)
        assertTrue(resultRecords?.any { it.name == "GitHub" } == true)
    }

    @Test
    fun `getRecordsForAutofill handles repository failure gracefully`() = runTest {
        coEvery { recordRepository.getRecordsList() } returns Result.failure(Exception("DB error"))

        viewModel = AutofillAuthViewModel(settingsRepository, recordRepository)

        var resultRecords: List<Record>? = null
        viewModel.getRecordsForAutofill("Google") { records ->
            resultRecords = records
        }

        advanceUntilIdle()

        assertTrue(resultRecords?.isEmpty() == true)
    }

    private fun createRecord(name: String, login: String, comment: String): Record {
        return Record.ofLogin(
            id = 0,
            uuid = "",
            created = 0,
            modified = 0,
            name = name,
            login = login,
            secret = "",
            comment = comment,
            tagUuid = null
        )
    }
}

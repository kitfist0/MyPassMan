package my.passman.ui.screens.list

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import my.passman.data.record.Record
import my.passman.data.record.RecordField
import my.passman.data.record.RecordRepository
import my.passman.data.record.RecordType
import my.passman.data.record.RecordWithTag
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SortOrder
import my.passman.data.tag.Tag
import my.passman.data.tag.TagRepository
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecordListViewModelTest {
    private val work = Tag(id = 1, uuid = "tag-1", name = "work")
    private val home = Tag(id = 2, uuid = "tag-2", name = "home")

    private val bank = item(id = 1, name = "bank", login = "john", created = 300, modified = 100, tag = home)
    private val alpha = item(id = 2, name = "Alpha", login = "a.smith", created = 100, modified = 300, tag = work)
    private val mail = item(id = 3, name = "Mail", login = "john@example.com", created = 200, modified = 200, tag = null)

    private val records = MutableStateFlow(listOf(bank, alpha, mail))
    private val tags = MutableStateFlow(listOf(work, home))
    private val sortOrder = MutableStateFlow(SortOrder.BY_NAME)
    private val pinHash = MutableStateFlow<String?>(null)
    private val hasShownLongPressHint = MutableStateFlow(false)

    private val recordRepository =
        mockk<RecordRepository> {
            every { getAllRecords() } returns records.map { Result.success(it) }
        }
    private val tagRepository =
        mockk<TagRepository> {
            every { getAllTags() } returns tags.map { Result.success(it) }
        }
    private val settingsRepository =
        mockk<SettingsRepository>(relaxUnitFun = true) {
            every { sortOrder } returns this@RecordListViewModelTest.sortOrder
            every { pinHash } returns this@RecordListViewModelTest.pinHash
            every { hasShownLongPressHint } returns this@RecordListViewModelTest.hasShownLongPressHint
        }
    private val eventBus = AppEventBus()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Creates the view model and keeps [RecordListViewModel.uiState] subscribed, as the screen does. */
    private fun TestScope.viewModel(): RecordListViewModel {
        val vm = RecordListViewModel(recordRepository, tagRepository, settingsRepository, eventBus)
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        return vm
    }

    private fun RecordListViewModel.names() = uiState.value.records.map { it.record.name }

    @Test
    fun isLoading_untilRecordsArrive() =
        runTest {
            val pending = MutableSharedFlow<List<RecordWithTag>>()
            every { recordRepository.getAllRecords() } returns pending.map { Result.success(it) }
            val vm = viewModel()
            assertTrue(vm.uiState.value.isLoading)

            pending.emit(listOf(bank))
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isLoading)
            assertEquals(listOf(bank), vm.uiState.value.records)
        }

    @Test
    fun recordsFailingToLoad_showAnEmptyListAndAToast() =
        runTest {
            every { recordRepository.getAllRecords() } returns flowOf(Result.failure(IllegalStateException("disk full")))

            val vm = viewModel()

            assertFalse(vm.uiState.value.isLoading)
            assertEquals(emptyList<RecordWithTag>(), vm.uiState.value.records)
            assertEquals(1, generateSequence { eventBus.events.tryReceive().getOrNull() }.count { it is AppEvent.ShowToast })
        }

    @Test
    fun records_followDatabase() =
        runTest {
            val vm = viewModel()

            records.value = listOf(mail)
            advanceUntilIdle()

            assertEquals(listOf("Mail"), vm.names())
        }

    @Test
    fun availableTags_followRepository() =
        runTest {
            val vm = viewModel()
            assertEquals(listOf(work, home), vm.uiState.value.availableTags)

            tags.value = listOf(home)
            advanceUntilIdle()

            assertEquals(listOf(home), vm.uiState.value.availableTags)
        }

    @Test
    fun isPinEnabled_reflectsStoredPin() =
        runTest {
            val vm = viewModel()
            assertFalse(vm.uiState.value.isPinEnabled)

            pinHash.value = "hash"
            advanceUntilIdle()

            assertTrue(vm.uiState.value.isPinEnabled)
        }

    @Nested
    inner class Sorting {
        @Test
        fun byName_ignoresCase() =
            runTest {
                assertEquals(listOf("Alpha", "bank", "Mail"), viewModel().names())
            }

        @Test
        fun byTag_sortsTagsAndNamesWithUntaggedLast() =
            runTest {
                val beta = item(id = 4, name = "Beta", login = "", created = 400, modified = 400, tag = home)
                val apple = item(id = 5, name = "apple", login = "", created = 500, modified = 500, tag = home)
                val able = item(id = 6, name = "able", login = "", created = 600, modified = 600, tag = null)
                records.value = listOf(mail, alpha, beta, bank, apple, able)
                sortOrder.value = SortOrder.BY_TAG

                assertEquals(listOf("apple", "bank", "Beta", "Alpha", "able", "Mail"), viewModel().names())
            }

        @Test
        fun byType_groupsTypesInTheirOrderAndNamesWithin() =
            runTest {
                fun typed(
                    id: Long,
                    type: RecordType,
                    name: String,
                ) = RecordWithTag(Record(id = id, uuid = "uuid-$id", created = id, modified = id, type = type, name = name), tag = null)
                records.value =
                    listOf(
                        typed(4, RecordType.WIFI, "Home"),
                        typed(5, RecordType.CARD, "Visa"),
                        typed(6, RecordType.NOTE, "Recovery codes"),
                        typed(7, RecordType.CARD, "amex"),
                        mail,
                        bank,
                    )
                sortOrder.value = SortOrder.BY_TYPE

                assertEquals(listOf("bank", "Mail", "Recovery codes", "amex", "Visa", "Home"), viewModel().names())
            }

        @Test
        fun groupedByType_onlyWhenSortedByType() =
            runTest {
                val vm = viewModel()
                assertFalse(vm.uiState.value.groupedByType)

                sortOrder.value = SortOrder.BY_TYPE
                advanceUntilIdle()
                assertTrue(vm.uiState.value.groupedByType)
            }

        @Test
        fun byCreated_newestFirst() =
            runTest {
                sortOrder.value = SortOrder.BY_CREATED

                assertEquals(listOf("bank", "Mail", "Alpha"), viewModel().names())
            }

        @Test
        fun byModified_newestFirst() =
            runTest {
                sortOrder.value = SortOrder.BY_MODIFIED

                assertEquals(listOf("Alpha", "Mail", "bank"), viewModel().names())
            }

        @Test
        fun sortOrderChange_resortsList() =
            runTest {
                val vm = viewModel()

                sortOrder.value = SortOrder.BY_CREATED
                advanceUntilIdle()

                assertEquals(listOf("bank", "Mail", "Alpha"), vm.names())
            }
    }

    @Nested
    inner class Search {
        @Test
        fun onSearchClick_activatesSearch() =
            runTest {
                val vm = viewModel()

                vm.onSearchClick()
                advanceUntilIdle()

                assertTrue(vm.uiState.value.isSearchActive)
            }

        @Test
        fun query_filtersAndKeepsSorting() =
            runTest {
                val vm = viewModel()

                vm.updateSearchQuery("john")
                advanceUntilIdle()

                assertEquals("john", vm.uiState.value.searchQuery)
                assertEquals(listOf("bank", "Mail"), vm.names())
            }

        @Test
        fun query_findsOtherTypesByTheirFieldsButNeverByHiddenOnes() =
            runTest {
                val card =
                    RecordWithTag(
                        record =
                            Record(
                                id = 4,
                                uuid = "uuid-4",
                                created = 1,
                                modified = 1,
                                type = RecordType.CARD,
                                name = "Visa",
                                fields = mapOf(RecordField.CARDHOLDER to "JOHN DOE", RecordField.NUMBER to "4111111111111111"),
                            ),
                        tag = null,
                    )
                records.value = listOf(bank, card)
                val vm = viewModel()

                vm.updateSearchQuery("doe")
                advanceUntilIdle()
                assertEquals(listOf("Visa"), vm.names())

                vm.updateSearchQuery("4111")
                advanceUntilIdle()
                assertEquals(emptyList<String>(), vm.names())
            }

        @Test
        fun blankQuery_showsAllRecords() =
            runTest {
                val vm = viewModel()

                vm.updateSearchQuery("   ")
                advanceUntilIdle()

                assertEquals(3, vm.uiState.value.records.size)
            }

        @Test
        fun onCloseSearch_resetsQueryAndTagFilter() =
            runTest {
                val vm = viewModel()
                vm.onSearchClick()
                vm.updateSearchQuery("john")
                vm.onTagClick(home.uuid)
                advanceUntilIdle()

                vm.onCloseSearch()
                advanceUntilIdle()

                val state = vm.uiState.value
                assertFalse(state.isSearchActive)
                assertEquals("", state.searchQuery)
                assertNull(state.selectedTagUuid)
                assertEquals(3, state.records.size)
            }
    }

    @Nested
    inner class TagFilter {
        @Test
        fun onTagClick_showsOnlyRecordsWithThatTag() =
            runTest {
                val vm = viewModel()

                vm.onTagClick(work.uuid)
                advanceUntilIdle()

                assertEquals(work.uuid, vm.uiState.value.selectedTagUuid)
                assertEquals(listOf("Alpha"), vm.names())
            }

        @Test
        fun onTagClick_sameTagAgain_clearsFilter() =
            runTest {
                val vm = viewModel()
                vm.onTagClick(work.uuid)
                advanceUntilIdle()

                vm.onTagClick(work.uuid)
                advanceUntilIdle()

                assertNull(vm.uiState.value.selectedTagUuid)
                assertEquals(3, vm.uiState.value.records.size)
            }

        @Test
        fun onTagClick_otherTag_switchesFilter() =
            runTest {
                val vm = viewModel()
                vm.onTagClick(work.uuid)

                vm.onTagClick(home.uuid)
                advanceUntilIdle()

                assertEquals(home.uuid, vm.uiState.value.selectedTagUuid)
                assertEquals(listOf("bank"), vm.names())
            }

        @Test
        fun tagFilter_combinesWithSearch() =
            runTest {
                val vm = viewModel()

                vm.updateSearchQuery("john")
                vm.onTagClick(home.uuid)
                advanceUntilIdle()

                assertEquals(listOf("bank"), vm.names())
            }
    }

    @Nested
    inner class LongPressHint {
        @Test
        fun shown_whenRecordsExistAndNotSeenYet() =
            runTest {
                assertTrue(viewModel().uiState.value.showLongPressHint)
            }

        @Test
        fun hidden_whenListIsEmpty() =
            runTest {
                records.value = emptyList()

                assertFalse(viewModel().uiState.value.showLongPressHint)
            }

        @Test
        fun hidden_onceSeen() =
            runTest {
                val vm = viewModel()

                hasShownLongPressHint.value = true
                advanceUntilIdle()

                assertFalse(vm.uiState.value.showLongPressHint)
            }

        @Test
        fun dismissLongPressHint_persistsFlag() =
            runTest {
                val vm = viewModel()

                vm.dismissLongPressHint()
                advanceUntilIdle()

                coVerify { settingsRepository.setHasShownLongPressHint() }
            }
    }

    private companion object {
        fun item(
            id: Long,
            name: String,
            login: String,
            created: Long,
            modified: Long,
            tag: Tag?,
        ) = RecordWithTag(
            record =
                Record.ofLogin(
                    id = id,
                    uuid = "uuid-$id",
                    created = created,
                    modified = modified,
                    name = name,
                    login = login,
                    secret = "secret",
                    comment = "",
                    tagUuid = tag?.uuid,
                ),
            tag = tag,
        )
    }
}

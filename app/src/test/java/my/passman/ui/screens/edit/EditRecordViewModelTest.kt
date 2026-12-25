package my.passman.ui.screens.edit

import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
import my.passman.data.record.login
import my.passman.data.record.secret
import my.passman.data.record.website
import my.passman.data.tag.Tag
import my.passman.data.tag.TagRepository
import my.passman.ui.AppEvent
import my.passman.ui.AppEventBus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditRecordViewModelTest {
    private val tags = MutableStateFlow(listOf(Tag(id = 1, uuid = "tag-1", name = "work"), Tag(id = 2, uuid = "tag-2", name = "home")))
    private val existing =
        Record.ofLogin(
            id = 7,
            uuid = "existing-uuid",
            created = 1_000,
            modified = 2_000,
            name = "Mail",
            login = "me@example.com",
            secret = "s3cret",
            comment = "personal",
            website = "mail.example.com",
            tagUuid = "tag-1",
        )

    private val recordRepository =
        mockk<RecordRepository> {
            coEvery { getRecordById(any()) } returns Result.success(null)
            coEvery { getRecordById(existing.id) } returns Result.success(existing)
            coEvery { saveRecord(any()) } returns Result.success(Unit)
            coEvery { deleteRecord(any()) } returns Result.success(Unit)
        }
    private val tagRepository =
        mockk<TagRepository> {
            every { getAllTags() } returns tags.map { Result.success(it) }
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

    private fun TestScope.viewModel(recordId: Long?): EditRecordViewModel =
        EditRecordViewModel(recordRepository, tagRepository, eventBus, recordId, RecordType.LOGIN).also { advanceUntilIdle() }

    private val EditRecordScreenState.login get() = field(RecordField.USERNAME)
    private val EditRecordScreenState.secret get() = field(RecordField.PASSWORD)
    private val EditRecordScreenState.website get() = field(RecordField.WEBSITE)
    private val EditRecordScreenState.secretVisible get() = RecordField.PASSWORD in revealedFields

    private fun EditRecordViewModel.exitRequested() = exitEvent.tryReceive().isSuccess

    private fun toastCount() = generateSequence { eventBus.events.tryReceive().getOrNull() }.count { it is AppEvent.ShowToast }

    @Test
    fun recordFailingToLoad_exitsWithAToast() =
        runTest {
            coEvery { recordRepository.getRecordById(existing.id) } returns Result.failure(IllegalStateException("disk full"))

            val vm = viewModel(existing.id)

            assertTrue(vm.exitRequested())
            assertEquals(1, toastCount())
        }

    @Test
    fun failedSaveOrDelete_showsAToast() =
        runTest {
            coEvery { recordRepository.saveRecord(any()) } returns Result.failure(IllegalStateException("disk full"))
            coEvery { recordRepository.deleteRecord(any()) } returns Result.failure(IllegalStateException("disk full"))
            val vm = viewModel(existing.id)

            vm.save()
            vm.delete()
            advanceUntilIdle()

            assertEquals(2, toastCount())
        }

    @Test
    fun allTags_followRepository() =
        runTest {
            val vm = viewModel(null)
            assertEquals(tags.value, vm.uiState.value.allTags)

            val updated = listOf(Tag(id = 3, uuid = "tag-3", name = "bank"))
            tags.value = updated
            advanceUntilIdle()

            assertEquals(updated, vm.uiState.value.allTags)
        }

    @Test
    fun onCommentChange_stripsLineBreaks() =
        runTest {
            val vm = viewModel(null)

            vm.onCommentChange("line one\nline two\n")

            assertEquals("line oneline two", vm.uiState.value.comment)
        }

    @Test
    fun fieldChanges_areReflectedInState() =
        runTest {
            val vm = viewModel(null)

            vm.onNameChange("Bank")
            vm.onFieldChange(RecordField.USERNAME, "john")
            vm.onFieldChange(RecordField.PASSWORD, "pa55")
            vm.onTagChange("tag-2")

            val state = vm.uiState.value
            assertEquals("Bank", state.name)
            assertEquals("john", state.login)
            assertEquals("pa55", state.secret)
            assertEquals("tag-2", state.selectedTagUuid)
        }

    @Test
    fun toggleSecretVisibility_flipsFlag() =
        runTest {
            val vm = viewModel(null)

            vm.toggleFieldVisibility(RecordField.PASSWORD)
            assertTrue(vm.uiState.value.secretVisible)

            vm.toggleFieldVisibility(RecordField.PASSWORD)
            assertFalse(vm.uiState.value.secretVisible)
        }

    @Test
    fun dialogs_canBeShownAndDismissed() =
        runTest {
            val vm = viewModel(existing.id)

            vm.showDeleteDialog()
            assertTrue(vm.uiState.value.showDeleteDialog)
            vm.dismissDeleteDialog()
            assertFalse(vm.uiState.value.showDeleteDialog)

            vm.showExitDialog()
            assertTrue(vm.uiState.value.showExitDialog)
            vm.dismissExitDialog()
            assertFalse(vm.uiState.value.showExitDialog)
        }

    @Nested
    inner class NewRecord {
        @Test
        fun initialState_isEmptyAndNotLoading() =
            runTest {
                val state = viewModel(null).uiState.value

                assertNull(state.recordId)
                assertFalse(state.isLoading)
                assertFalse(state.canSave)
                assertEquals("", state.name)
                coVerify(exactly = 0) { recordRepository.getRecordById(any()) }
            }

        @Test
        fun canSave_requiresNonBlankNameAndSecret() =
            runTest {
                val vm = viewModel(null)

                vm.onNameChange("Bank")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.PASSWORD, "   ")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.PASSWORD, "pa55")
                assertTrue(vm.uiState.value.canSave)

                vm.onNameChange(" ")
                assertFalse(vm.uiState.value.canSave)
            }

        @Test
        fun save_insertsTrimmedRecordWithFreshTimestamps() =
            runTest {
                val saved = slot<Record>()
                coEvery { recordRepository.saveRecord(capture(saved)) } returns Result.success(Unit)
                val vm = viewModel(null)
                vm.onNameChange("  Bank ")
                vm.onFieldChange(RecordField.USERNAME, " john ")
                vm.onFieldChange(RecordField.PASSWORD, " pa55 ")
                vm.onCommentChange(" main account ")
                vm.onFieldChange(RecordField.WEBSITE, " bank.example.com ")
                vm.onTagChange("tag-2")

                val before = System.currentTimeMillis()
                val returnedId = vm.save()
                advanceUntilIdle()
                val after = System.currentTimeMillis()

                assertNull(returnedId)
                with(saved.captured) {
                    assertEquals(0L, id)
                    assertEquals("Bank", name)
                    assertEquals("john", login)
                    assertEquals(" pa55 ", secret, "the secret must be stored verbatim")
                    assertEquals("main account", comment)
                    assertEquals("bank.example.com", website)
                    assertEquals("tag-2", tagUuid)
                    assertTrue(created in before..after)
                    assertEquals(created, modified)
                    assertNotEquals(existing.uuid, uuid)
                    assertTrue(uuid.isNotBlank())
                }
            }

        @Test
        fun delete_doesNothing() =
            runTest {
                val vm = viewModel(null)

                vm.delete()
                advanceUntilIdle()

                coVerify(exactly = 0) { recordRepository.deleteRecord(any()) }
            }

        @Test
        fun opensForEditing_andLeavesOnceSaved() =
            runTest {
                val vm = viewModel(null)
                assertTrue(vm.uiState.value.isEditing)
                vm.onNameChange("Mail")
                vm.onFieldChange(RecordField.PASSWORD, "secret")

                vm.save()
                advanceUntilIdle()

                assertTrue(vm.exitRequested())
            }

        @Test
        fun onBackPressed_withoutInput_exits() =
            runTest {
                val vm = viewModel(null)

                vm.onBackPressed()

                assertTrue(vm.exitRequested())
                assertFalse(vm.uiState.value.showExitDialog)
            }

        @Test
        fun onBackPressed_withSavableInput_asksForConfirmation() =
            runTest {
                val vm = viewModel(null)
                vm.onNameChange("Bank")
                vm.onFieldChange(RecordField.PASSWORD, "pa55")

                vm.onBackPressed()

                assertTrue(vm.uiState.value.showExitDialog)
                assertFalse(vm.exitRequested())
            }

        @Test
        fun onBackPressed_withUnsavableInput_exitsWithoutDialog() =
            runTest {
                val vm = viewModel(null)
                vm.onNameChange("Bank")

                vm.onBackPressed()

                assertTrue(vm.exitRequested())
                assertFalse(vm.uiState.value.showExitDialog)
            }
    }

    @Nested
    inner class ExistingRecord {
        @Test
        fun loading_showsSpinnerThenFillsFields() =
            runTest {
                val vm = EditRecordViewModel(recordRepository, tagRepository, eventBus, existing.id, RecordType.LOGIN)

                vm.uiState.test {
                    assertTrue(awaitItem().isLoading)

                    // The tag list may arrive first, while the record is still loading.
                    var loaded = awaitItem()
                    while (loaded.isLoading) loaded = awaitItem()
                    assertEquals(existing.id, loaded.recordId)
                    assertEquals(existing.name, loaded.name)
                    assertEquals(existing.login, loaded.login)
                    assertEquals(existing.secret, loaded.secret)
                    assertEquals(existing.comment, loaded.comment)
                    assertEquals(existing.website, loaded.website)
                    assertEquals(existing.tagUuid, loaded.selectedTagUuid)
                    assertEquals(existing.created, loaded.created)
                    assertEquals(existing.modified, loaded.modified)
                    assertFalse(loaded.canSave)
                    cancelAndIgnoreRemainingEvents()
                }
            }

        @Test
        fun missingRecord_fallsBackToNewRecord() =
            runTest {
                val vm = viewModel(42)

                val state = vm.uiState.value
                assertFalse(state.isLoading)
                assertNull(state.recordId)
                assertEquals("", state.name)
                assertTrue(state.isEditing)
            }

        @Test
        fun canSave_onlyWhenSomethingChanged() =
            runTest {
                val vm = viewModel(existing.id)

                vm.onNameChange("Mail 2")
                assertTrue(vm.uiState.value.canSave)

                vm.onNameChange(existing.name)
                assertFalse(vm.uiState.value.canSave)

                vm.onTagChange(null)
                assertTrue(vm.uiState.value.canSave)
            }

        @Test
        fun changingTheWebsite_canBeSaved() =
            runTest {
                val vm = viewModel(existing.id)

                vm.onFieldChange(RecordField.WEBSITE, "mail.example.org")
                assertTrue(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.WEBSITE, existing.website)
                assertFalse(vm.uiState.value.canSave)
            }

        @Test
        fun canSave_isFalseWhenSecretCleared() =
            runTest {
                val vm = viewModel(existing.id)

                vm.onFieldChange(RecordField.PASSWORD, "")

                assertFalse(vm.uiState.value.canSave)
            }

        @Test
        fun tagListUpdate_doesNotEnableSaving() =
            runTest {
                val vm = viewModel(existing.id)

                tags.value = tags.value + Tag(id = 3, uuid = "tag-3", name = "bank")
                advanceUntilIdle()

                assertFalse(vm.uiState.value.canSave)
            }

        @Test
        fun save_keepsIdUuidAndCreationTime() =
            runTest {
                val saved = slot<Record>()
                coEvery { recordRepository.saveRecord(capture(saved)) } returns Result.success(Unit)
                val vm = viewModel(existing.id)
                vm.onFieldChange(RecordField.USERNAME, "new@example.com")

                val before = System.currentTimeMillis()
                val returnedId = vm.save()
                advanceUntilIdle()

                assertEquals(existing.id, returnedId)
                with(saved.captured) {
                    assertEquals(existing.id, id)
                    assertEquals(existing.uuid, uuid)
                    assertEquals(existing.created, created)
                    assertTrue(modified >= before)
                    assertEquals("new@example.com", login)
                    assertEquals(existing.name, name)
                }
            }

        @Test
        fun delete_removesStoredRecord() =
            runTest {
                val vm = viewModel(existing.id)

                vm.delete()
                advanceUntilIdle()

                coVerify(exactly = 1) { recordRepository.deleteRecord(existing.uuid) }
            }

        @Test
        fun onBackPressed_withoutChanges_exits() =
            runTest {
                val vm = viewModel(existing.id)

                vm.onBackPressed()

                assertTrue(vm.exitRequested())
            }

        @Test
        fun onBackPressed_withChanges_asksForConfirmation() =
            runTest {
                val vm = viewModel(existing.id)
                vm.startEditing()
                vm.onCommentChange("updated")

                vm.onBackPressed()

                assertTrue(vm.uiState.value.showExitDialog)
                assertFalse(vm.exitRequested())
            }

        @Test
        fun opensForReading_andEditsOnRequest() =
            runTest {
                val vm = viewModel(existing.id)
                assertFalse(vm.uiState.value.isEditing)

                vm.startEditing()

                assertTrue(vm.uiState.value.isEditing)
            }

        @Test
        fun onBackPressed_whileEditingWithoutChanges_goesBackToReading() =
            runTest {
                val vm = viewModel(existing.id)
                vm.startEditing()

                vm.onBackPressed()

                assertFalse(vm.uiState.value.isEditing)
                assertFalse(vm.exitRequested())
            }

        @Test
        fun discardChanges_showsTheRecordAsStored() =
            runTest {
                val vm = viewModel(existing.id)
                vm.startEditing()
                vm.onNameChange("Changed")
                vm.toggleFieldVisibility(RecordField.PASSWORD)
                vm.onBackPressed()
                assertTrue(vm.uiState.value.showExitDialog)

                vm.discardChanges()

                with(vm.uiState.value) {
                    assertFalse(isEditing)
                    assertFalse(showExitDialog)
                    assertEquals(existing.name, name)
                    assertEquals(emptySet<String>(), revealedFields)
                }
                assertFalse(vm.exitRequested())
            }

        @Test
        fun save_showsTheSavedRecordWithoutLeaving() =
            runTest {
                val vm = viewModel(existing.id)
                vm.startEditing()
                vm.onNameChange(" Mail 2 ")

                vm.save()
                advanceUntilIdle()

                with(vm.uiState.value) {
                    assertFalse(isEditing)
                    assertEquals("Mail 2", name)
                    assertFalse(canSave)
                }
                assertFalse(vm.exitRequested())

                // What was saved is now what changes are measured against.
                vm.startEditing()
                vm.onNameChange("Mail 2")
                assertFalse(vm.uiState.value.canSave)
            }

        @Test
        fun onBackPressed_whileLoading_exits() =
            runTest {
                val vm = EditRecordViewModel(recordRepository, tagRepository, eventBus, existing.id, RecordType.LOGIN)
                assertTrue(vm.uiState.value.isLoading)

                vm.onBackPressed()

                assertTrue(vm.exitRequested())
            }
    }

    @Nested
    inner class TypedRecords {
        private val card =
            Record(
                id = 9,
                uuid = "card-uuid",
                created = 1_000,
                modified = 2_000,
                type = RecordType.CARD,
                name = "Visa",
                fields = mapOf(RecordField.NUMBER to "4111111111111111", RecordField.EXPIRY to "12/27"),
            )

        private fun TestScope.newRecord(type: RecordType) =
            EditRecordViewModel(recordRepository, tagRepository, eventBus, null, type).also { advanceUntilIdle() }

        @Test
        fun newRecord_hasTheTypePicked() =
            runTest {
                assertEquals(RecordType.DOCUMENT, newRecord(RecordType.DOCUMENT).uiState.value.type)
            }

        @Test
        fun canSave_needsTheTypesRequiredField() =
            runTest {
                val vm = newRecord(RecordType.CARD)
                vm.onNameChange("Visa")
                vm.onFieldChange(RecordField.CARDHOLDER, "ANNA")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.NUMBER, "4111")
                assertTrue(vm.uiState.value.canSave)
            }

        @Test
        fun document_canBeSavedWithItsFullName() =
            runTest {
                val vm = newRecord(RecordType.DOCUMENT)
                vm.onNameChange("Me")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.FULL_NAME, "Anna Petrova")
                assertTrue(vm.uiState.value.canSave)
            }

        @Test
        fun openWifi_canBeSavedWithItsNameAlone() =
            runTest {
                val vm = newRecord(RecordType.WIFI)
                vm.onNameChange("Home")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.SSID, "Home 5G")
                assertTrue(vm.uiState.value.canSave)
            }

        @Test
        fun bankAccount_keepsTheAccountNumberWithoutSpaces() =
            runTest {
                val vm = newRecord(RecordType.BANK_ACCOUNT)

                vm.onFieldChange(RecordField.IBAN, "PL61 1090 1014 0000 0712 1981 2874")

                assertEquals("PL61109010140000071219812874", vm.uiState.value.field(RecordField.IBAN))
            }

        @Test
        fun onFieldChange_normalizesByKindAndIgnoresOtherTypesFields() =
            runTest {
                val vm = newRecord(RecordType.CARD)

                vm.onFieldChange(RecordField.NUMBER, "4111 1111")
                vm.onFieldChange(RecordField.EXPIRY, "1227")
                vm.onFieldChange(RecordField.PASSWORD, "not a card field")

                assertEquals(mapOf(RecordField.NUMBER to "41111111", RecordField.EXPIRY to "12/27"), vm.uiState.value.fields)
            }

        @Test
        fun incompleteExpiry_cannotBeSaved() =
            runTest {
                val vm = newRecord(RecordType.CARD)
                vm.onNameChange("Revolut")
                vm.onFieldChange(RecordField.NUMBER, "4111111111111111")

                vm.onFieldChange(RecordField.EXPIRY, "122")
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.EXPIRY, "1227")
                assertTrue(vm.uiState.value.canSave)
            }

        @Test
        fun save_keepsTypeAndDropsBlankFields() =
            runTest {
                val saved = slot<Record>()
                coEvery { recordRepository.saveRecord(capture(saved)) } returns Result.success(Unit)
                val vm = newRecord(RecordType.NOTE)
                vm.onNameChange("Wi-Fi")
                vm.onFieldChange(RecordField.TEXT, "  ssid: home\npass: 42  ")

                vm.save()
                advanceUntilIdle()

                assertEquals(RecordType.NOTE, saved.captured.type)
                assertEquals(mapOf(RecordField.TEXT to "  ssid: home\npass: 42  "), saved.captured.fields, "hidden text is kept verbatim")
            }

        @Test
        fun save_trimsVisibleFields() =
            runTest {
                val saved = slot<Record>()
                coEvery { recordRepository.saveRecord(capture(saved)) } returns Result.success(Unit)
                val vm = newRecord(RecordType.DOCUMENT)
                vm.onNameChange("ID card")
                vm.onFieldChange(RecordField.FULL_NAME, " Anna Nowak ")
                vm.onFieldChange(RecordField.NUMBER, " ABA 123456 ")
                vm.onFieldChange(RecordField.ISSUED_BY, "   ")

                vm.save()
                advanceUntilIdle()

                assertEquals(mapOf(RecordField.FULL_NAME to "Anna Nowak", RecordField.NUMBER to "ABA 123456"), saved.captured.fields)
            }

        @Test
        fun existingRecord_keepsItsTypeAndTracksFieldChanges() =
            runTest {
                coEvery { recordRepository.getRecordById(card.id) } returns Result.success(card)
                val vm = EditRecordViewModel(recordRepository, tagRepository, eventBus, card.id, RecordType.LOGIN)
                advanceUntilIdle()

                assertEquals(RecordType.CARD, vm.uiState.value.type)
                assertEquals(card.fields, vm.uiState.value.fields)
                assertFalse(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.CVV, "123")
                assertTrue(vm.uiState.value.canSave)

                vm.onFieldChange(RecordField.CVV, "")
                assertFalse(vm.uiState.value.canSave, "a field cleared again is no change")
            }

        @Test
        fun toggleFieldVisibility_revealsOneFieldAtATime() =
            runTest {
                val vm = newRecord(RecordType.CARD)

                vm.toggleFieldVisibility(RecordField.NUMBER)
                assertEquals(setOf(RecordField.NUMBER), vm.uiState.value.revealedFields)

                vm.toggleFieldVisibility(RecordField.CVV)
                vm.toggleFieldVisibility(RecordField.NUMBER)
                assertEquals(setOf(RecordField.CVV), vm.uiState.value.revealedFields)
            }
    }
}

package my.passman.ui.screens.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.passman.data.Record
import my.passman.data.RecordRepository
import my.passman.data.RecordType
import my.passman.data.TagRepository
import my.passman.data.normalize
import my.passman.ui.AppEventBus
import my.passman.ui.reportVaultError
import my.passman.ui.valuesOrReport

@HiltViewModel(assistedFactory = EditRecordViewModel.Factory::class)
class EditRecordViewModel @AssistedInject constructor(
    private val recordRepository: RecordRepository,
    private val tagRepository: TagRepository,
    private val eventBus: AppEventBus,
    @Assisted val recordId: Long?,
    /** The type of a new record; an existing one keeps its own. */
    @Assisted newRecordType: RecordType,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            EditRecordScreenState(recordId = recordId, type = newRecordType, isLoading = recordId != null),
        )
    val uiState = _uiState.asStateFlow()

    private val _exitEvent = Channel<Unit>(Channel.BUFFERED)
    val exitEvent: ReceiveChannel<Unit> = _exitEvent

    /** The record as loaded, to tell whether anything changed; null for a new record. */
    private var original: Record? = null

    /** The fields as they would be saved: trimmed unless hidden (a password may end in a space), blank ones left out. */
    private fun EditRecordScreenState.savedFields(): Map<String, String> =
        type.fields
            .associate { spec -> spec.key to field(spec.key).let { if (spec.kind.concealed) it else it.trim() } }
            .filterValues { it.isNotBlank() }

    private fun EditRecordScreenState.hasChanges(): Boolean {
        if (isLoading) return false
        val original = original
        if (original == null) {
            return recordId == null && (name.isNotEmpty() || comment.isNotEmpty() || fields.values.any { it.isNotEmpty() })
        }
        return name != original.name ||
            savedFields() != original.fields ||
            comment != original.comment ||
            selectedTagUuid != original.tagUuid
    }

    private fun update(transform: (EditRecordScreenState) -> EditRecordScreenState) {
        _uiState.update { state ->
            val newState = transform(state)
            newState.copy(
                canSave =
                    newState.name.isNotBlank() &&
                        newState.type.fields
                            .filter { it.required }
                            .all { newState.field(it.key).isNotBlank() } &&
                        (newState.recordId == null || newState.hasChanges()),
            )
        }
    }

    init {
        viewModelScope.launch {
            tagRepository.getAllTags().valuesOrReport(eventBus, emptyList()).collect { tags ->
                update { it.copy(allTags = tags) }
            }
        }
        if (recordId != null) {
            viewModelScope.launch {
                // Without the record there is nothing to edit, and saving would add a duplicate.
                val record =
                    recordRepository.getRecordById(recordId).getOrElse {
                        eventBus.reportVaultError(it)
                        _exitEvent.send(Unit)
                        return@launch
                    }
                if (record != null) {
                    original = record
                    // Set directly, not through update(): nothing has changed yet, so it can't be saved.
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            type = record.type,
                            name = record.name,
                            fields = record.fields,
                            comment = record.comment,
                            selectedTagUuid = record.tagUuid,
                            canSave = false,
                            created = record.created,
                            modified = record.modified,
                        )
                    }
                } else {
                    update { it.copy(isLoading = false, recordId = null) }
                }
            }
        }
    }

    fun onNameChange(value: String) {
        update { it.copy(name = value) }
    }

    /** Ignored for a [key] the record's type doesn't have. */
    fun onFieldChange(
        key: String,
        value: String,
    ) {
        update { state ->
            val spec = state.type.fields.find { it.key == key } ?: return@update state
            state.copy(fields = state.fields + (key to spec.kind.normalize(value)))
        }
    }

    fun onCommentChange(value: String) {
        update { it.copy(comment = value.replace("\n", "")) }
    }

    fun onTagChange(tagUuid: String?) {
        update { it.copy(selectedTagUuid = tagUuid) }
    }

    fun toggleFieldVisibility(key: String) {
        update { it.copy(revealedFields = if (key in it.revealedFields) it.revealedFields - key else it.revealedFields + key) }
    }

    fun onBackPressed() {
        val state = _uiState.value
        if (state.hasChanges() && state.canSave) {
            showExitDialog()
        } else {
            _exitEvent.trySend(Unit)
        }
    }

    fun showExitDialog() {
        update { it.copy(showExitDialog = true) }
    }

    fun dismissExitDialog() {
        update { it.copy(showExitDialog = false) }
    }

    fun showDeleteDialog() {
        update { it.copy(showDeleteDialog = true) }
    }

    fun dismissDeleteDialog() {
        update { it.copy(showDeleteDialog = false) }
    }

    fun save(): Long? {
        val state = _uiState.value
        val now = System.currentTimeMillis()
        val original = original
        val record =
            Record(
                id = state.recordId ?: 0,
                uuid = original?.uuid ?: Record.newUuid(),
                created = original?.created ?: now,
                modified = now,
                type = state.type,
                name = state.name.trim(),
                fields = state.savedFields(),
                comment = state.comment.trim(),
                tagUuid = state.selectedTagUuid,
            )
        viewModelScope.launch { recordRepository.saveRecord(record).onFailure { eventBus.reportVaultError(it) } }
        return state.recordId
    }

    fun delete() {
        val uuid = original?.uuid ?: return
        viewModelScope.launch { recordRepository.deleteRecord(uuid).onFailure { eventBus.reportVaultError(it) } }
    }

    @AssistedFactory
    interface Factory {
        fun create(
            recordId: Long?,
            newRecordType: RecordType,
        ): EditRecordViewModel
    }
}

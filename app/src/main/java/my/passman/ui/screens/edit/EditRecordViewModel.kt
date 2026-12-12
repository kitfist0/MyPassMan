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
import my.passman.data.TagRepository
import my.passman.ui.AppEventBus
import my.passman.ui.reportVaultError
import my.passman.ui.valuesOrReport

@HiltViewModel(assistedFactory = EditRecordViewModel.Factory::class)
class EditRecordViewModel @AssistedInject constructor(
    private val recordRepository: RecordRepository,
    private val tagRepository: TagRepository,
    private val eventBus: AppEventBus,
    @Assisted val recordId: Long?,
) : ViewModel() {
    private val _uiState =
        MutableStateFlow(
            EditRecordScreenState(recordId = recordId, isLoading = recordId != null),
        )
    val uiState = _uiState.asStateFlow()

    private val _exitEvent = Channel<Unit>(Channel.BUFFERED)
    val exitEvent: ReceiveChannel<Unit> = _exitEvent

    private var originalName: String = ""
    private var originalLogin: String = ""
    private var originalSecret: String = ""
    private var originalComment: String = ""
    private var originalWebsite: String = ""
    private var originalTagUuid: String? = null
    private var originalCreated: Long = 0
    private var originalUuid: String? = null

    private fun EditRecordScreenState.hasChanges(): Boolean {
        val isBlankNewRecord =
            recordId == null && listOf(name, website, login, secret, comment).all { it.isEmpty() }
        if (isLoading || isBlankNewRecord) return false
        return name != originalName ||
            login != originalLogin ||
            secret != originalSecret ||
            comment != originalComment ||
            website != originalWebsite ||
            selectedTagUuid != originalTagUuid
    }

    private fun update(transform: (EditRecordScreenState) -> EditRecordScreenState) {
        _uiState.update { state ->
            val newState = transform(state)
            newState.copy(
                canSave =
                    newState.name.isNotBlank() &&
                        newState.secret.isNotBlank() &&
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
                    originalName = record.name
                    originalLogin = record.login
                    originalSecret = record.secret
                    originalComment = record.comment
                    originalWebsite = record.website
                    originalTagUuid = record.tagUuid
                    originalCreated = record.created
                    originalUuid = record.uuid
                    // Сначала обновляем данные, isLoading станет false и hasChanges() вернет false
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            name = record.name,
                            login = record.login,
                            secret = record.secret,
                            comment = record.comment,
                            website = record.website,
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

    fun onWebsiteChange(value: String) {
        update { it.copy(website = value.replace("\n", "")) }
    }

    fun onLoginChange(value: String) {
        update { it.copy(login = value) }
    }

    fun onSecretChange(value: String) {
        update { it.copy(secret = value) }
    }

    fun onCommentChange(value: String) {
        update { it.copy(comment = value.replace("\n", "")) }
    }

    fun onTagChange(tagUuid: String?) {
        update { it.copy(selectedTagUuid = tagUuid) }
    }

    fun toggleSecretVisibility() {
        update { it.copy(secretVisible = !it.secretVisible) }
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
        val record =
            Record(
                id = state.recordId ?: 0,
                uuid = originalUuid ?: Record.newUuid(),
                created = if (state.recordId == null) now else originalCreated,
                modified = now,
                name = state.name.trim(),
                login = state.login.trim(),
                secret = state.secret,
                comment = state.comment.trim(),
                website = state.website.trim(),
                tagUuid = state.selectedTagUuid,
            )
        viewModelScope.launch { recordRepository.saveRecord(record).onFailure { eventBus.reportVaultError(it) } }
        return state.recordId
    }

    fun delete() {
        val uuid = originalUuid ?: return
        viewModelScope.launch { recordRepository.deleteRecord(uuid).onFailure { eventBus.reportVaultError(it) } }
    }

    @AssistedFactory
    interface Factory {
        fun create(recordId: Long?): EditRecordViewModel
    }
}

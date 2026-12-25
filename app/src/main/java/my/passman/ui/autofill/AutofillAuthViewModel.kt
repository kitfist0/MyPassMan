package my.passman.ui.autofill

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import my.passman.data.record.Record
import my.passman.data.record.RecordRepository
import my.passman.data.record.RecordType
import my.passman.data.record.login
import my.passman.data.settings.SettingsRepository
import javax.inject.Inject

@HiltViewModel
class AutofillAuthViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val recordRepository: RecordRepository,
) : ViewModel() {

    val hasPin: StateFlow<Boolean?> = settingsRepository.pinHash
        .map { it != null }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    fun getRecordsForAutofill(query: String, onResult: (List<Record>) -> Unit) {
        viewModelScope.launch {
            val records = runCatching {
                recordRepository.getRecordsList().getOrThrow()
            }.getOrNull()?.filter {
                it.type == RecordType.LOGIN
            }?.filter {
                it.name.contains(query, ignoreCase = true) ||
                it.login.contains(query, ignoreCase = true) ||
                it.comment.contains(query, ignoreCase = true)
            } ?: emptyList()
            onResult(records)
        }
    }
}

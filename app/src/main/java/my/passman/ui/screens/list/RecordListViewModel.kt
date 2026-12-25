package my.passman.ui.screens.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import my.passman.data.record.RecordRepository
import my.passman.data.record.RecordWithTag
import my.passman.data.settings.SettingsRepository
import my.passman.data.settings.SortOrder
import my.passman.data.tag.Tag
import my.passman.data.tag.TagRepository
import my.passman.ui.AppEventBus
import my.passman.ui.valuesOrReport
import javax.inject.Inject

@HiltViewModel
class RecordListViewModel @Inject constructor(
    private val recordRepository: RecordRepository,
    tagRepository: TagRepository,
    private val settingsRepository: SettingsRepository,
    private val eventBus: AppEventBus,
) : ViewModel() {
    private val _searchQuery = MutableStateFlow("")
    private val _isSearchActive = MutableStateFlow(false)
    private val _selectedTagUuid = MutableStateFlow<String?>(null)

    private val sortOrder =
        settingsRepository.sortOrder
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SortOrder.BY_NAME)

    private val allTags: StateFlow<List<Tag>> =
        tagRepository
            .getAllTags()
            .valuesOrReport(eventBus, emptyList())
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // null means the initial load from the database hasn't completed yet.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val records: StateFlow<List<RecordWithTag>?> =
        combine(
            _searchQuery,
            sortOrder,
            _selectedTagUuid,
        ) { query, sort, tagUuid ->
            Triple(query, sort, tagUuid)
        }.flatMapLatest { (query, sort, tagUuid) ->
            // Searched here rather than in SQL: the fields are stored as one JSON value, and only
            // some of them may be searched (see FieldSpec.searchable).
            recordRepository.getAllRecords().valuesOrReport(eventBus, emptyList()).map { list ->
                val filtered = list.filter { (tagUuid == null || it.tag?.uuid == tagUuid) && it.record.matches(query) }
                when (sort) {
                    SortOrder.BY_NAME -> filtered.sortedBy { it.record.name.lowercase() }
                    SortOrder.BY_TAG ->
                        filtered.sortedWith(
                            compareBy<RecordWithTag, String?>(nullsLast()) { it.tag?.name?.lowercase() }
                                .thenBy { it.record.name.lowercase() },
                        )
                    SortOrder.BY_TYPE ->
                        filtered.sortedWith(compareBy<RecordWithTag> { it.record.type }.thenBy { it.record.name.lowercase() })
                    SortOrder.BY_CREATED -> filtered.sortedByDescending { it.record.created }
                    SortOrder.BY_MODIFIED -> filtered.sortedByDescending { it.record.modified }
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private data class ListExtras(
        val availableTags: List<Tag>,
        val selectedTagUuid: String?,
        val hasShownLongPressHint: Boolean,
        val sortOrder: SortOrder,
    )

    private val listExtras: Flow<ListExtras> =
        combine(
            allTags,
            _selectedTagUuid,
            settingsRepository.hasShownLongPressHint,
            sortOrder,
        ) { tags, selectedTagUuid, hasShownLongPressHint, sort ->
            ListExtras(tags, selectedTagUuid, hasShownLongPressHint, sort)
        }

    val uiState: StateFlow<RecordListScreenState> =
        combine(
            records,
            _searchQuery,
            _isSearchActive,
            settingsRepository.pinHash,
            listExtras,
        ) { recordsList, query, isSearchActive, pinHash, extras ->
            RecordListScreenState(
                records = recordsList ?: emptyList(),
                searchQuery = query,
                isSearchActive = isSearchActive,
                isLoading = recordsList == null,
                isPinEnabled = pinHash != null,
                availableTags = extras.availableTags,
                selectedTagUuid = extras.selectedTagUuid,
                showLongPressHint = recordsList?.isNotEmpty() == true && !extras.hasShownLongPressHint,
                groupedByType = extras.sortOrder == SortOrder.BY_TYPE,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RecordListScreenState())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun onSearchClick() {
        _isSearchActive.value = true
    }

    fun onCloseSearch() {
        _isSearchActive.value = false
        _searchQuery.value = ""
        _selectedTagUuid.value = null
    }

    fun onTagClick(tagUuid: String) {
        _selectedTagUuid.value = if (_selectedTagUuid.value == tagUuid) null else tagUuid
    }

    fun dismissLongPressHint() {
        viewModelScope.launch {
            settingsRepository.setHasShownLongPressHint()
        }
    }
}

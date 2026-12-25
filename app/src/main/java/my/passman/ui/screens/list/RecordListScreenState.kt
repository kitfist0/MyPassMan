package my.passman.ui.screens.list

import my.passman.data.record.RecordWithTag
import my.passman.data.tag.Tag

data class RecordListScreenState(
    val records: List<RecordWithTag> = emptyList(),
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val isLoading: Boolean = true,
    val isPinEnabled: Boolean = false,
    val availableTags: List<Tag> = emptyList(),
    val selectedTagUuid: String? = null,
    val showLongPressHint: Boolean = false,
    /** Records come sorted by type, under a heading for each. */
    val groupedByType: Boolean = false,
)

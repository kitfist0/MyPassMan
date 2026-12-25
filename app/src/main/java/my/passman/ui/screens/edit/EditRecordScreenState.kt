package my.passman.ui.screens.edit

import my.passman.data.record.RecordType
import my.passman.data.tag.Tag

data class EditRecordScreenState(
    val recordId: Long? = null,
    val type: RecordType = RecordType.LOGIN,
    val isLoading: Boolean = false,
    /** Fields can be changed; otherwise the record is only shown, to read and copy from. */
    val isEditing: Boolean = true,
    val name: String = "",
    /** The type's field values by key, as typed; blank ones are dropped on save. */
    val fields: Map<String, String> = emptyMap(),
    val comment: String = "",
    val selectedTagUuid: String? = null,
    val allTags: List<Tag> = emptyList(),
    /** Hidden fields the user has revealed, by key. */
    val revealedFields: Set<String> = emptySet(),
    val showExitDialog: Boolean = false,
    val showDeleteDialog: Boolean = false,
    val canSave: Boolean = false,
    val created: Long? = null,
    val modified: Long? = null,
) {
    fun field(key: String): String = fields[key].orEmpty()
}

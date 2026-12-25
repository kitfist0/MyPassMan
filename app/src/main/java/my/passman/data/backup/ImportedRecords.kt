package my.passman.data.backup

import my.passman.data.record.RecordType
import my.passman.data.record.normalize
import my.passman.data.tag.Tag

// What every import from another app needs: its values put the way this app keeps them.

/** The type's own fields, kept as the editor would keep them: normalized, blank ones left out. */
internal fun importedFields(
    type: RecordType,
    values: Map<String, String?>,
): Map<String, String> =
    type.fields
        .mapNotNull { spec ->
            val raw = values[spec.key] ?: return@mapNotNull null
            val value = if (spec.kind.concealed) raw else raw.trim()
            spec.key to spec.kind.normalize(value)
        }.filter { it.second.isNotBlank() }
        .toMap()

/** An item's notes, then what it had no field for here, one "name: value" a line. */
internal fun importedComment(
    notes: String?,
    extras: List<Pair<String, String?>>,
): String {
    val lines = extras.filter { !it.second.isNullOrBlank() }.map { (name, value) -> if (name.isBlank()) value!! else "$name: $value" }
    return listOfNotNull(notes?.trim()?.takeIf(String::isNotEmpty), lines.takeIf { it.isNotEmpty() }?.joinToString("\n"))
        .joinToString("\n\n")
}

/** A folder's name as a tag's: letters, digits, dots and hyphens ("Work/Banks" → "Work-Banks"), or none. */
internal fun tagName(folder: String): String? =
    folder
        .map { if (it.isLetterOrDigit() || it == '.' || it == '-') it else '-' }
        .joinToString("")
        .replace(Regex("-{2,}"), "-")
        .trim('-')
        .take(Tag.MAX_NAME_LENGTH)
        .trimEnd('-')
        .takeIf(Tag::isValidName)

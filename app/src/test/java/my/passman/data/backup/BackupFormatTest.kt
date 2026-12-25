package my.passman.data.backup

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import my.passman.data.record.Record
import my.passman.data.record.RecordType
import my.passman.data.tag.Tag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Pins the backup format, as its JSON sees it: names, types, which fields have defaults, and the
 * names of enum values. The database version says nothing about this (a column can change without
 * the JSON changing, and the other way round), so this is what catches a change to the format.
 */
class BackupFormatTest {
    @Test
    fun backupFormat_isTheOneItsVersionNumberStandsFor() {
        assertEquals(
            FORMAT_V1,
            describe(BackupManager.BackupPayload.serializer().descriptor),
            """
            The backup format changed. Before updating FORMAT_V1 here, decide whether
            BackupManager.FORMAT_VERSION must go up:
            - An older app would lose data reading the new format as its own (a new field,
              a new enum value): raise FORMAT_VERSION, so that older apps refuse the backup.
            - Older backups must still read: a new field needs a default, and a field whose
              Kotlin name changes keeps its JSON name with @SerialName.
            """.trimIndent(),
        )
        assertEquals(1, BackupManager.FORMAT_VERSION, "FORMAT_VERSION changed: pin its format here as FORMAT_V2")
    }

    /** The keys of Record.fields are part of the format too: a renamed key loses its value. */
    @Test
    fun fieldKeys_areTheOnesBackupsUse() {
        assertEquals(
            listOf(
                "LOGIN: username, password, website",
                "NOTE: text",
                "CARD: cardholder, number, expiry, cvv, pin",
                "BANK_ACCOUNT: accountHolder, iban, swift",
                "DOCUMENT: fullName, number, issuedBy, issueDate, expiryDate, birthDate, email, phone, address",
                "WIFI: ssid, password, security",
            ),
            RecordType.entries.map { type -> "$type: " + type.fields.joinToString { it.key } },
        )
    }

    /** One line per field: its JSON path, type, and "= default" when the field may be left out. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun describe(
        descriptor: SerialDescriptor,
        path: String = "",
    ): List<String> =
        (0 until descriptor.elementsCount).flatMap { i ->
            val element = descriptor.getElementDescriptor(i)
            val fieldPath = path + descriptor.getElementName(i)
            val default = if (descriptor.isElementOptional(i)) " = default" else ""
            listOf("$fieldPath: ${typeOf(element)}$default") +
                when (element.kind) {
                    StructureKind.CLASS -> describe(element, "$fieldPath.")
                    StructureKind.LIST -> describe(element.getElementDescriptor(0), "$fieldPath[].")
                    else -> emptyList()
                }
        }

    @OptIn(ExperimentalSerializationApi::class)
    private fun typeOf(descriptor: SerialDescriptor): String {
        val nullable = if (descriptor.isNullable) "?" else ""
        val type =
            when (descriptor.kind) {
                StructureKind.LIST -> "List<${typeOf(descriptor.getElementDescriptor(0))}>"
                StructureKind.MAP -> "Map<${typeOf(descriptor.getElementDescriptor(0))}, ${typeOf(descriptor.getElementDescriptor(1))}>"
                SerialKind.ENUM -> "enum(${descriptor.elementNames.joinToString()})"
                // A primitive, or a class: its fields get lines of their own.
                else -> descriptor.serialName.removeSuffix("?").substringAfterLast('.')
            }
        return type + nullable
    }

    private companion object {
        val FORMAT_V1 =
            listOf(
                "records: List<Record>",
                "records[].id: Long = default",
                "records[].uuid: String",
                "records[].created: Long",
                "records[].modified: Long",
                "records[].type: enum(LOGIN, NOTE, CARD, BANK_ACCOUNT, DOCUMENT, WIFI) = default",
                "records[].name: String",
                "records[].fields: Map<String, String> = default",
                "records[].comment: String = default",
                "records[].tagUuid: String? = default",
                "tags: List<Tag> = default",
                "tags[].id: Long = default",
                "tags[].uuid: String",
                "tags[].name: String",
                "tags[].color: enum(DEFAULT, RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK, GRAY) = default",
                "version: Int = default",
            )
    }
}

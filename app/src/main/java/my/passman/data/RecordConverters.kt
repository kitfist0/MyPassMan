package my.passman.data

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Stores [Record.fields] as a JSON object, in the database that SQLCipher encrypts as a whole. */
class RecordConverters {
    @TypeConverter
    fun fieldsToJson(fields: Map<String, String>): String = Json.encodeToString(serializer, fields)

    @TypeConverter
    fun jsonToFields(json: String): Map<String, String> = Json.decodeFromString(serializer, json)

    private companion object {
        val serializer = MapSerializer(String.serializer(), String.serializer())
    }
}

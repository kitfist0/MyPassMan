package my.passman.data.record

import androidx.room.Embedded
import androidx.room.Relation
import my.passman.data.tag.Tag

data class RecordWithTag(
    @Embedded val record: Record,
    @Relation(
        parentColumn = "tag_uuid",
        entityColumn = "uuid",
    )
    val tag: Tag?,
)

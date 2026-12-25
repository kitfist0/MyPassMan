package my.passman.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import my.passman.data.record.Record
import my.passman.data.record.RecordDao
import my.passman.data.tag.Tag
import my.passman.data.tag.TagDao

@Database(
    entities = [Record::class, Tag::class, VaultState::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(RecordConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recordDao(): RecordDao

    abstract fun tagDao(): TagDao

    abstract fun vaultStateDao(): VaultStateDao
}

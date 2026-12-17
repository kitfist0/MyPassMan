package my.passman.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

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

package my.passman.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordDao {
    @Query("SELECT EXISTS(SELECT 1 FROM records)")
    fun hasRecords(): Flow<Boolean>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun getRecordById(id: Long): Record?

    @Query("SELECT * FROM records WHERE uuid = :uuid")
    suspend fun getRecordByUuid(uuid: String): Record?

    @Transaction
    @Query("SELECT * FROM records ORDER BY id DESC")
    fun getAllRecords(): Flow<List<RecordWithTag>>

    @Upsert
    suspend fun upsertRecord(record: Record)

    @Query("DELETE FROM records WHERE uuid = :uuid")
    suspend fun deleteRecordByUuid(uuid: String)

    @Transaction
    @Query(
        "SELECT * FROM records WHERE name LIKE '%' || :searchQuery || '%' OR login LIKE '%' || :searchQuery || '%' " +
            "OR website LIKE '%' || :searchQuery || '%'",
    )
    fun searchRecords(searchQuery: String): Flow<List<RecordWithTag>>

    @Query("SELECT * FROM records")
    suspend fun getRecordsList(): List<Record>

    @Query("DELETE FROM records")
    suspend fun deleteAllRecords()

    @Upsert
    suspend fun upsertRecords(records: List<Record>)
}

package ro.boltprofit.assistant.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {
    @Insert suspend fun insert(record: RideRecord): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHotspotSample(sample: HotspotSampleEntity): Long

    @Query("UPDATE rides SET decisionStatus = :status WHERE id = :id")
    suspend fun updateDecisionStatus(id: Long, status: String)

    @Query("SELECT * FROM rides ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RideRecord>>

    @Query("SELECT * FROM hotspot_samples WHERE timestamp >= :from ORDER BY timestamp DESC")
    fun observeHotspotSamples(from: Long = System.currentTimeMillis() - 28L * 24L * 60L * 60L * 1000L): Flow<List<HotspotSampleEntity>>

    @Query("SELECT COALESCE(SUM(netLei),0) FROM rides WHERE createdAt >= :from")
    fun netSince(from: Long): Flow<Double>

    @Query("SELECT COUNT(*) FROM rides WHERE createdAt >= :from")
    fun countSince(from: Long): Flow<Int>
}

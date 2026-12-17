package ro.boltprofit.assistant.data
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
@Dao interface RideDao {
    @Insert suspend fun insert(record: RideRecord): Long
    @Query("SELECT * FROM rides ORDER BY createdAt DESC") fun observeAll(): Flow<List<RideRecord>>
    @Query("SELECT COALESCE(SUM(netLei),0) FROM rides WHERE createdAt >= :from") fun netSince(from: Long): Flow<Double>
    @Query("SELECT COUNT(*) FROM rides WHERE createdAt >= :from") fun countSince(from: Long): Flow<Int>
}
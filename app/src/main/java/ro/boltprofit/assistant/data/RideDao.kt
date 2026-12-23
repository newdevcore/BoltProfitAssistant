package ro.boltprofit.assistant.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RideDao {
    @Insert suspend fun insert(record: RideRecord): Long

    @Insert suspend fun insertTripSession(session: TripRecorderSessionEntity): Long

    @Insert suspend fun insertRoutePoint(point: TripRoutePointEntity): Long

    @Query("SELECT * FROM rides WHERE id = :id LIMIT 1")
    suspend fun getRide(id: Long): RideRecord?

    @Query("SELECT * FROM rides WHERE decisionStatus = 'ACCEPTATĂ' AND createdAt >= :since ORDER BY createdAt DESC LIMIT 1")
    suspend fun latestAcceptedRide(since: Long): RideRecord?


    @Query("SELECT * FROM trip_recorder_sessions WHERE rideRecordId = :rideId LIMIT 1")
    suspend fun getTripSessionForRide(rideId: Long): TripRecorderSessionEntity?
    @Query("SELECT * FROM trip_recorder_sessions WHERE id = :id LIMIT 1")
    suspend fun getTripSession(id: Long): TripRecorderSessionEntity?

    @Query("UPDATE trip_recorder_sessions SET tripCode = :code WHERE id = :id")
    suspend fun setTripCode(id: Long, code: String)

    @Query("UPDATE trip_recorder_sessions SET pickupLatitude = :lat, pickupLongitude = :lon, destinationLatitude = :destLat, destinationLongitude = :destLon WHERE id = :id")
    suspend fun setTripCoordinates(id: Long, lat: Double?, lon: Double?, destLat: Double?, destLon: Double?)

    @Query("UPDATE trip_recorder_sessions SET status = :status, startedAt = :startedAt, audioPath = :audioPath WHERE id = :id")
    suspend fun markTripRecordingStarted(id: Long, status: String, startedAt: Long, audioPath: String)

    @Query("UPDATE trip_recorder_sessions SET status = :status, completedAt = :completedAt, audioPath = :audioPath, failureReason = :failureReason WHERE id = :id")
    suspend fun finishTripRecording(id: Long, status: String, completedAt: Long, audioPath: String?, failureReason: String?)

    @Query("SELECT * FROM trip_recorder_sessions ORDER BY consentConfirmedAt DESC")
    fun observeTripSessions(): Flow<List<TripRecorderSessionEntity>>

    @Query("SELECT * FROM trip_route_points WHERE sessionId = :sessionId ORDER BY capturedAt ASC")
    fun observeTripRoute(sessionId: Long): Flow<List<TripRoutePointEntity>>


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHotspotSample(sample: HotspotSampleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHotspotWaitSample(sample: HotspotWaitSampleEntity): Long

    @Query("SELECT * FROM hotspot_wait_samples WHERE timestamp >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000 - 2419200000) ORDER BY timestamp DESC")
    fun observeHotspotWaitSamples(): Flow<List<HotspotWaitSampleEntity>>

    @Query(
        "UPDATE rides SET pickupKm = :pickupKm, tripKm = :tripKm, totalKm = :totalKm, " +
            "fuelCostLei = :fuelCostLei, commissionLei = :commissionLei, netLei = :netLei, " +
            "netLeiPerKm = :netLeiPerKm, verdict = :verdict, " +
            "pickupAddress = COALESCE(:pickupAddress, pickupAddress), " +
            "destinationAddress = COALESCE(:destinationAddress, destinationAddress), " +
            "serviceType = :serviceType, isExclusive = :isExclusive, rawOcrText = :rawOcrText " +
            "WHERE id = :id AND decisionStatus = 'ÎN AȘTEPTARE'"
    )
    suspend fun updatePendingOffer(
        id: Long,
        pickupKm: Double?,
        tripKm: Double?,
        totalKm: Double,
        fuelCostLei: Double,
        commissionLei: Double,
        netLei: Double,
        netLeiPerKm: Double,
        verdict: String,
        pickupAddress: String?,
        destinationAddress: String?,
        serviceType: String,
        isExclusive: Boolean,
        rawOcrText: String?
    ): Int

    @Query("UPDATE rides SET decisionStatus = :status WHERE id = :id")
    suspend fun updateDecisionStatus(id: Long, status: String)

    @Query("SELECT * FROM rides ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RideRecord>>

    @Query("SELECT * FROM hotspot_samples WHERE timestamp >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000 - 2419200000) ORDER BY timestamp DESC")
    fun observeHotspotSamples(): Flow<List<HotspotSampleEntity>>

    @Query("SELECT COALESCE(SUM(netLei),0) FROM rides WHERE createdAt >= :from")
    fun netSince(from: Long): Flow<Double>

    @Query("SELECT COUNT(*) FROM rides WHERE createdAt >= :from")
    fun countSince(from: Long): Flow<Int>
}

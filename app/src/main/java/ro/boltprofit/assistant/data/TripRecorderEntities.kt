package ro.boltprofit.assistant.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "trip_recorder_sessions",
    indices = [Index(value = ["rideRecordId"], unique = true), Index(value = ["startedAt"])]
)
data class TripRecorderSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rideRecordId: Long,
    val tripCode: String,
    val platform: String,
    val pickupAddress: String?,
    val destinationAddress: String?,
    val pickupLatitude: Double? = null,
    val pickupLongitude: Double? = null,
    val destinationLatitude: Double? = null,
    val destinationLongitude: Double? = null,
    val consentConfirmedAt: Long,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val audioPath: String? = null,
    val transcriptPath: String? = null,
    val status: String = "WAITING_FOR_PICKUP",
    val failureReason: String? = null
)

@Entity(
    tableName = "trip_route_points",
    indices = [Index(value = ["sessionId", "capturedAt"])]
)
data class TripRoutePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMetersPerSecond: Float?,
    val capturedAt: Long
)

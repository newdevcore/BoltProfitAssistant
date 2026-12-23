package ro.boltprofit.assistant.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(tableName = "hotspot_samples", indices = [Index(value = ["timestamp"])])
data class HotspotSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long = System.currentTimeMillis(),
    /** Estimated net lei/km of the accepted offer active during this paid segment. */
    val valueLeiPerKm: Double
)

package ro.boltprofit.assistant.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** GPS observations collected while the driver is available and moving slowly or waiting. */
@Entity(tableName = "hotspot_wait_samples", indices = [Index(value = ["timestamp"])])
data class HotspotWaitSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long = System.currentTimeMillis()
)

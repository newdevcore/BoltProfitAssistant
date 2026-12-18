package ro.boltprofit.assistant.data
import androidx.room.Entity
import androidx.room.PrimaryKey
@Entity(tableName = "rides")
data class RideRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val fareLei: Double,
    val pickupKm: Double?,
    val tripKm: Double?,
    val totalKm: Double,
    val fuelCostLei: Double,
    val commissionLei: Double,
    val netLei: Double,
    val netLeiPerKm: Double,
    val verdict: String,
    val rawOcrText: String? = null,
    val platform: String = "BOLT",
    val decisionStatus: String = "NECONFIRMATA",
    val isExclusive: Boolean = false,
    val pickupAddress: String? = null,
    val destinationAddress: String? = null,
    val serviceType: String = "STANDARD"
)

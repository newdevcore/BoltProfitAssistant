package ro.boltprofit.assistant.core

data class RideOffer(
    val fareLei: Double,
    val pickupKm: Double?,
    val tripKm: Double?,
    val durationMinutes: Int? = null,
    val destination: String? = null,
    val isExclusive: Boolean = false
)
data class VehicleCosts(
    val consumptionLitersPer100Km: Double = 7.0,
    val fuelPriceLeiPerLiter: Double = 7.5,
    val platformCommissionPercent: Double = 0.0,
    val otherCostLeiPerKm: Double = 0.0,
    val minimumLeiPerKm: Double = 2.0,
    val excellentLeiPerKm: Double = 3.0,
    val commissionConfigured: Boolean = true
)
data class RideAnalysis(val totalKm: Double, val fuelCostLei: Double, val commissionLei: Double, val otherCostsLei: Double, val netLei: Double, val netLeiPerKm: Double, val verdict: Verdict)
enum class Verdict { EXCELLENT, ACCEPTABLE, REJECT, INCOMPLETE }

object RideCalculator {
    fun calculate(offer: RideOffer, costs: VehicleCosts): RideAnalysis {
        val trip = offer.tripKm ?: 0.0
        val total = trip + (offer.pickupKm ?: 0.0)
        if (!costs.commissionConfigured || total <= 0.0 || offer.fareLei <= 0.0) {
            return RideAnalysis(total, 0.0, 0.0, 0.0, 0.0, 0.0, Verdict.INCOMPLETE)
        }
        val fuel = total * costs.consumptionLitersPer100Km / 100.0 * costs.fuelPriceLeiPerLiter
        val commission = offer.fareLei * costs.platformCommissionPercent.coerceIn(0.0, 100.0) / 100.0
        val other = total * costs.otherCostLeiPerKm.coerceAtLeast(0.0)
        val net = offer.fareLei - fuel - commission - other
        val perKm = net / total
        val verdict = when {
            perKm >= costs.excellentLeiPerKm -> Verdict.EXCELLENT
            perKm >= costs.minimumLeiPerKm -> Verdict.ACCEPTABLE
            else -> Verdict.REJECT
        }
        return RideAnalysis(total, fuel, commission, other, net, perKm, verdict)
    }
}

package ro.boltprofit.assistant.core

data class RideOffer(
    val fareLei: Double,
    val pickupKm: Double?,
    val tripKm: Double?,
    val durationMinutes: Int? = null,
    val destination: String? = null,
    val isExclusive: Boolean = false,
    val pickupAddress: String? = null,
    val serviceType: String = "STANDARD",
    val pickupDurationMinutes: Int? = null
) {
    val totalDurationMinutes: Int
        get() = if (pickupDurationMinutes != null && durationMinutes != null) pickupDurationMinutes + durationMinutes else 0
}

data class VehicleCosts(
    val consumptionLitersPer100Km: Double = 7.0,
    val fuelPriceLeiPerLiter: Double = 7.5,
    val platformCommissionPercent: Double = 0.0,
    val otherCostLeiPerKm: Double = 0.0,
    val minimumLeiPerKm: Double = 2.0,
    val excellentLeiPerKm: Double = 3.0,
    val commissionConfigured: Boolean = true,
    val fleetCommissionWeeklyLei: Double = 0.0,
    val employmentContractWeeklyLei: Double = 0.0,
    val carRentWeeklyLei: Double = 0.0,
    val carRentMonthlyLei: Double = 0.0,
    val expectedWeeklyKm: Double = 0.0
)

data class RideAnalysis(
    val totalKm: Double,
    val fuelCostLei: Double,
    val commissionLei: Double,
    val otherCostsLei: Double,
    val netLei: Double,
    val netLeiPerKm: Double,
    val verdict: Verdict,
    val netLeiPerHour: Double = 0.0
)

enum class Verdict { EXCELLENT, ACCEPTABLE, REJECT, INCOMPLETE }

object RideCalculator {
    fun calculate(offer: RideOffer, costs: VehicleCosts): RideAnalysis {
        val trip = offer.tripKm ?: 0.0
        val total = trip + (offer.pickupKm ?: 0.0)
        if (!costs.commissionConfigured || offer.pickupKm == null || offer.tripKm == null ||
            !offer.pickupKm.isFinite() || !offer.tripKm.isFinite() ||
            offer.pickupKm < 0.0 || offer.tripKm <= 0.0 || total <= 0.0 ||
            !offer.fareLei.isFinite() || offer.fareLei <= 0.0
        ) {
            // An offer with only one distance is not evaluable: do not present a false
            // lei/km verdict using a partial route length.
            return RideAnalysis(total, 0.0, 0.0, 0.0, 0.0, 0.0, Verdict.INCOMPLETE)
        }
        val fuel = total * costs.consumptionLitersPer100Km / 100.0 * costs.fuelPriceLeiPerLiter
        val commission = offer.fareLei * costs.platformCommissionPercent.coerceIn(0.0, 100.0) / 100.0
        val variableOther = total * costs.otherCostLeiPerKm.coerceAtLeast(0.0)
        val weeklyFixed = costs.fleetCommissionWeeklyLei.coerceAtLeast(0.0) +
            costs.employmentContractWeeklyLei.coerceAtLeast(0.0) +
            costs.carRentWeeklyLei.coerceAtLeast(0.0) +
            costs.carRentMonthlyLei.coerceAtLeast(0.0) / 4.345
        val fixedPerKm = if (costs.expectedWeeklyKm > 0.0) weeklyFixed / costs.expectedWeeklyKm else 0.0
        val other = variableOther + total * fixedPerKm
        val net = offer.fareLei - fuel - commission - other
        val perKm = net / total
        val duration = offer.totalDurationMinutes
        val perHour = if (duration > 0) net * 60.0 / duration else 0.0
        val verdict = when {
            perKm >= costs.excellentLeiPerKm -> Verdict.EXCELLENT
            perKm >= costs.minimumLeiPerKm -> Verdict.ACCEPTABLE
            else -> Verdict.REJECT
        }
        return RideAnalysis(total, fuel, commission, other, net, perKm, verdict, perHour)
    }
}

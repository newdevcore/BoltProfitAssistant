package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.boltprofit.assistant.data.RideRecord

class RideOfferAdvisorTest {
    @Test
    fun incompleteOfferNeverReceivesProfitabilityVerdict() {
        val offer = RideOffer(fareLei = 20.0, pickupKm = null, tripKm = 5.0)
        val analysis = RideCalculator.calculate(offer, VehicleCosts())
        val advice = RideOfferAdvisor.evaluate(offer, analysis, emptyList(), NOW)

        assertEquals("Analiză incompletă", advice.headline)
        assertTrue(advice.explanation.contains("distanța până la preluare"))
    }

    @Test
    fun comparesOfferAgainstAcceptedPersonalHistoryOnly() {
        val history = (0 until 5).map { index ->
            RideRecord(
                id = index.toLong() + 1,
                createdAt = NOW - index * 60_000L,
                fareLei = 30.0,
                pickupKm = 1.0,
                tripKm = 9.0,
                totalKm = 10.0,
                fuelCostLei = 5.0,
                commissionLei = 0.0,
                netLei = 25.0,
                netLeiPerKm = 2.5,
                verdict = Verdict.ACCEPTABLE.name,
                decisionStatus = "ACCEPTATĂ"
            )
        } + RideRecord(
            createdAt = NOW,
            fareLei = 100.0,
            pickupKm = 1.0,
            tripKm = 9.0,
            totalKm = 10.0,
            fuelCostLei = 5.0,
            commissionLei = 0.0,
            netLei = 95.0,
            netLeiPerKm = 9.5,
            verdict = Verdict.EXCELLENT.name,
            decisionStatus = "REFUZATĂ"
        )

        val offer = RideOffer(fareLei = 50.0, pickupKm = 1.0, tripKm = 9.0, durationMinutes = 30, pickupDurationMinutes = 5)
        val analysis = RideCalculator.calculate(offer, VehicleCosts(minimumLeiPerKm = 1.0, excellentLeiPerKm = 2.0))
        val advice = RideOfferAdvisor.evaluate(offer, analysis, history, NOW)

        assertEquals("Peste media ta recentă", advice.headline)
        assertTrue(advice.evidence.contains("5 curse acceptate"))
    }

    @Test
    fun doesNotUseOldAcceptedRidesForPersonalBenchmark() {
        val oldRide = RideRecord(
            createdAt = NOW - 40L * 24L * 60L * 60L * 1000L,
            fareLei = 30.0,
            pickupKm = 1.0,
            tripKm = 9.0,
            totalKm = 10.0,
            fuelCostLei = 5.0,
            commissionLei = 0.0,
            netLei = 25.0,
            netLeiPerKm = 2.5,
            verdict = Verdict.ACCEPTABLE.name,
            decisionStatus = "ACCEPTATĂ"
        )
        val offer = RideOffer(fareLei = 50.0, pickupKm = 1.0, tripKm = 9.0)
        val analysis = RideCalculator.calculate(offer, VehicleCosts())
        val advice = RideOfferAdvisor.evaluate(offer, analysis, listOf(oldRide), NOW)

        assertTrue(advice.explanation.contains("nu are suficiente curse acceptate"))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}

package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RideCalculatorTest {
    @Test
    fun doesNotCalculateVerdictFromOnlyOneDistance() {
        val offer = RideOffer(
            fareLei = 20.0,
            pickupKm = 1.2,
            tripKm = null
        )

        val analysis = RideCalculator.calculate(offer, VehicleCosts())

        assertEquals(Verdict.INCOMPLETE, analysis.verdict)
        assertEquals(0.0, analysis.netLei, 0.001)
        assertEquals(0.0, analysis.netLeiPerKm, 0.001)
    }

    @Test
    fun calculatesOnlyWhenBothPickupAndTripDistancesExist() {
        val offer = RideOffer(
            fareLei = 20.0,
            pickupKm = 1.2,
            tripKm = 4.5
        )

        val analysis = RideCalculator.calculate(offer, VehicleCosts())

        assertNotEquals(Verdict.INCOMPLETE, analysis.verdict)
        assertEquals(5.7, analysis.totalKm, 0.001)
    }
}

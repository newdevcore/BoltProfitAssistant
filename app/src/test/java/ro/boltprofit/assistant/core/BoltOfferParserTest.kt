package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BoltOfferParserTest {
    @Test fun parsesRomanianFareAndTwoDistances() {
        val offer = BoltOfferParser.parse("12,50 lei\nPreluare 1,2 km\nCursa 4,5 km\n18 min")
        assertNotNull(offer)
        assertEquals(12.5, offer!!.fareLei, 0.001)
        assertEquals(1.2, offer.pickupKm!!, 0.001)
        assertEquals(4.5, offer.tripKm!!, 0.001)
        assertEquals(18, offer.durationMinutes)
    }

    @Test fun parsesDotDecimalWithoutMultiplyingByTen() {
        val offer = BoltOfferParser.parse("10.50 RON 2.4 km")
        assertNotNull(offer)
        assertEquals(10.5, offer!!.fareLei, 0.001)
        assertEquals(2.4, offer.tripKm!!, 0.001)
        assertEquals(null, offer.pickupKm)
    }

    @Test fun rejectsTextWithoutFare() {
        assertEquals(null, BoltOfferParser.parse("Preluare 1,2 km Cursa 4,5 km"))
    }
}
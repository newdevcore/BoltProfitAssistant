package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UberOfferParserTest {
    private val screenshotText = """
        UberX Exclusiv
        37,61 RON
        Est. 1,61 RON/km
        Câștig net (fără comisionul Uber)
        La 3 min. (0.7 km) distanță
        Str. Liviu Rebreanu, București
        Cursă: 31 min. (22.6 km)
        Otopeni
    """.trimIndent()

    @Test fun parsesRomanianUberOfferCard() {
        val offer = UberOfferParser.parse(screenshotText)
        assertNotNull(offer)
        assertEquals(37.61, offer!!.fareLei, 0.001)
        assertEquals(0.7, offer.pickupKm!!, 0.001)
        assertEquals(22.6, offer.tripKm!!, 0.001)
        assertEquals(31, offer.durationMinutes)
        assertEquals("Otopeni", offer.destination)
    }

    @Test fun rejectsOfferWhenPickupOrTripDistanceMissing() {
        assertNull(UberOfferParser.parse("37,61 RON Cursă: 31 min. (22.6 km)"))
        assertNull(UberOfferParser.parse("37,61 RON La 3 min. (0.7 km) distanță"))
    }

    @Test fun rejectsTextWithoutCurrencyAndFare() {
        assertNull(UberOfferParser.parse("La 3 min. (0.7 km) distanță Cursă: 31 min. (22.6 km)"))
    }
}

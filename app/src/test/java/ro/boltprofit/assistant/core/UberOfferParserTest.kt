package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UberOfferParserTest {
    private val exclusiveOffer = """
        UberX Exclusiv
        16,05 RON
        Est. 2,98 RON/km
        Câștig net (fără comisionul Uber)
        La 4 min. (1.3 km) distanță
        Piața Victoriei 4, Ploiești
        Cursă: 7 min. (4.1 km)
        Strada Vintileanca 12, Ploiești
    """.trimIndent()

    private val standardOffer = """
        UberX
        37,61 RON
        Est. 1,61 RON/km
        Câștig net (fără comisionul Uber)
        La 3 min. (0.7 km) distanță
        Str. Liviu Rebreanu, București
        Cursă: 31 min. (22.6 km)
        Otopeni
    """.trimIndent()

    @Test fun parsesRomanianUberExclusiveOffer() {
        val offer = UberOfferParser.parse(exclusiveOffer)
        assertNotNull(offer)
        assertEquals(16.05, offer!!.fareLei, 0.001)
        assertEquals(1.3, offer.pickupKm!!, 0.001)
        assertEquals(4.1, offer.tripKm!!, 0.001)
        assertEquals(7, offer.durationMinutes)
        assertEquals("Strada Vintileanca 12, Ploiești", offer.destination)
        assertEquals("Piața Victoriei 4, Ploiești", offer.pickupAddress)
    }

    @Test fun parsesRomanianStandardUberOffer() {
        val offer = UberOfferParser.parse(standardOffer)
        assertNotNull(offer)
        assertEquals(37.61, offer!!.fareLei, 0.001)
        assertEquals(0.7, offer.pickupKm!!, 0.001)
        assertEquals(22.6, offer.tripKm!!, 0.001)
        assertEquals(31, offer.durationMinutes)
        assertEquals("Otopeni", offer.destination)
    }

    @Test fun recognizesUberPetAndConnectCategories() {
        val pet = UberOfferParser.parse("""
            Uber Pet
            20,00 RON
            La 3 min. (1.0 km) distanță
            Strada A 1, Ploiești
            Cursă: 8 min. (4.0 km)
            Strada B 2, Ploiești
        """.trimIndent())
        assertNotNull(pet)
        assertEquals("PET", pet!!.serviceType)

        val connect = UberOfferParser.parse("""
            Uber Connect
            15,00 RON
            La 2 min. (0.5 km) distanță
            Strada A 1, Ploiești
            Cursă: 6 min. (2.5 km)
            Strada B 2, Ploiești
        """.trimIndent())
        assertNotNull(connect)
        assertEquals("COLET", connect!!.serviceType)
    }

    @Test fun ignoresMapDistancesBeforeTheFare() {
        val text = """
            20.9 km până la destinație
            hartă 12 km
            UberX Exclusiv
            16,05 RON
            La 4 min. (1.3 km) distanță
            Piața Victoriei 4, Ploiești
            Cursă: 7 min. (4.1 km)
            Strada Vintileanca 12, Ploiești
        """.trimIndent()
        val offer = UberOfferParser.parse(text)
        assertNotNull(offer)
        assertEquals(1.3, offer!!.pickupKm!!, 0.001)
        assertEquals(4.1, offer.tripKm!!, 0.001)
    }

    @Test fun rejectsOfferWhenPickupOrTripDistanceMissing() {
        val missingPickup = UberOfferParser.parse("16,05 RON Cursă: 7 min. (4.1 km)")
        assertNotNull(missingPickup)
        assertNull(missingPickup!!.pickupKm)
        assertEquals(4.1, missingPickup.tripKm!!, 0.001)

        val missingTrip = UberOfferParser.parse("16,05 RON La 4 min. (1.3 km) distanță")
        assertNotNull(missingTrip)
        assertEquals(1.3, missingTrip!!.pickupKm!!, 0.001)
        assertNull(missingTrip.tripKm)
    }

    @Test fun rejectsScheduledUberRideList() {
        val scheduled = """
            Upcoming trips - Scheduled rides
            16,05 RON
            La 4 min. (1.3 km) distanță
            Piața Victoriei 4, Ploiești
            Cursă: 7 min. (4.1 km)
            Strada Vintileanca 12, Ploiești
        """.trimIndent()
        assertNull(UberOfferParser.parse(scheduled))
    }

    @Test fun rejectsTextWithoutFare() {
        assertNull(UberOfferParser.parse("La 4 min. (1.3 km) distanță Cursă: 7 min. (4.1 km)"))
    }
}

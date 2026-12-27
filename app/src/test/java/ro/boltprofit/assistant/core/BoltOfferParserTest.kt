package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test fun parsesPickupAndDestinationAddressesWhenPresent() {
        val offer = BoltOfferParser.parse("""
            12,50 lei
            Preluare 1,2 km
            Strada Republicii 10, Ploiești
            Cursa 4,5 km
            Bulevardul București 20, Ploiești
            18 min
        """.trimIndent())
        assertNotNull(offer)
        assertEquals("Strada Republicii 10, Ploiești", offer!!.pickupAddress)
        assertEquals("Bulevardul București 20, Ploiești", offer.destination)
    }

    @Test fun parsesDotDecimalAndTwoDistances() {
        val offer = BoltOfferParser.parse("10.50 RON 1.4 km 2.4 km")
        assertNotNull(offer)
        assertEquals(10.5, offer!!.fareLei, 0.001)
        assertEquals(1.4, offer.pickupKm!!, 0.001)
        assertEquals(2.4, offer.tripKm!!, 0.001)
    }

    @Test fun recognizesBoltPetAndParcelCategories() {
        val pet = BoltOfferParser.parse("Bolt Pet\n18,50 lei\nPreluare 1,2 km\nCursa 4,5 km\n18 min")
        assertNotNull(pet)
        assertEquals("PET", pet!!.serviceType)
        val parcel = BoltOfferParser.parse("Bolt Send - Colet\n12,00 lei\nPreluare 0,8 km\nCursa 3,2 km")
        assertNotNull(parcel)
        assertEquals("COLET", parcel!!.serviceType)
    }

    @Test fun keepsPartialBoltOffersWithoutInventingMissingDistances() {
        val pickupOnly = BoltOfferParser.parse("12,50 lei\\nPreluare 1,2 km")
        assertNotNull(pickupOnly)
        assertEquals(1.2, pickupOnly!!.pickupKm!!, 0.001)
        assertNull(pickupOnly.tripKm)

        val tripOnly = BoltOfferParser.parse("12,50 lei\\nCursa 4,5 km")
        assertNotNull(tripOnly)
        assertNull(tripOnly!!.pickupKm)
        assertEquals(4.5, tripOnly.tripKm!!, 0.001)
    }

    @Test fun parsesCurrencyPrefixUsedBySomeOcrLayouts() {
        val offer = BoltOfferParser.parse("RON 10,50\\nPreluare 1,4 km\\nCursa 2,4 km")
        assertNotNull(offer)
        assertEquals(10.5, offer!!.fareLei, 0.001)
        assertEquals(1.4, offer.pickupKm!!, 0.001)
        assertEquals(2.4, offer.tripKm!!, 0.001)
    }

    @Test fun assignsUnlabelledPickupWhenTripLineIsExplicit() {
        val offer = BoltOfferParser.parse("12,50 lei\\n1,2 km\\nCursa 4,5 km")
        assertNotNull(offer)
        assertEquals(1.2, offer!!.pickupKm!!, 0.001)
        assertEquals(4.5, offer.tripKm!!, 0.001)
    }

    @Test fun prefersNetRideFareOverPriorityBonusAmount() {
        val offer = BoltOfferParser.parse("""
            Prioritate • Bolt • +2,92 lei inclus
            11,92 lei (NET, taxe incluse)
            Preluare 2,5 km • 5 min
            Cursa 2,5 km • 5 min
        """.trimIndent())
        assertNotNull(offer)
        assertEquals(11.92, offer!!.fareLei, 0.001)
        assertEquals(2.5, offer.pickupKm!!, 0.001)
        assertEquals(2.5, offer.tripKm!!, 0.001)
    }

    @Test fun rejectsScheduledBoltRideList() {
        val scheduled = """
            Curse programate
            12,50 lei
            Preluare 1,2 km
            Cursa 4,5 km
            18 min
        """.trimIndent()
        assertNull(BoltOfferParser.parse(scheduled))
    }

    @Test fun rejectsTextWithoutFare() {
        assertNull(BoltOfferParser.parse("Preluare 1,2 km Cursa 4,5 km"))
    }

    @Test fun rejectsSingleDistanceRatherThanGuessingPickupOrTrip() {
        assertNull(BoltOfferParser.parse("Oferta 25,50 lei, 6,2 km"))
    }
}

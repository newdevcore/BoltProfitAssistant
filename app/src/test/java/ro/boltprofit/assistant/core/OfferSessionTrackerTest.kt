package ro.boltprofit.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

class OfferSessionTrackerTest {
    private fun offer(
        fare: Double = 20.0,
        pickup: Double? = 1.2,
        trip: Double? = 4.5,
        pickupAddress: String? = "Strada Republicii 10",
        destination: String? = "Bulevardul Bucuresti 20",
        pickupMinutes: Int? = 4,
        durationMinutes: Int? = 12
    ) = RideOffer(
        fareLei = fare,
        pickupKm = pickup,
        tripKm = trip,
        pickupDurationMinutes = pickupMinutes,
        durationMinutes = durationMinutes,
        pickupAddress = pickupAddress,
        destination = destination
    )

    @Test fun repeatedOcrFramesAreTheSameActiveOffer() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        assertEquals(OfferSessionTracker.Result.DUPLICATE, tracker.observeOffer(offer()))
    }

    @Test fun sameFareButDifferentRouteStartsANewOfferSession() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        assertEquals(
            OfferSessionTracker.Result.NEW,
            tracker.observeOffer(offer(pickup = 2.5, trip = 2.5, pickupAddress = "Soseaua Nordului 1", destination = "Strada Curcubeului 32"))
        )
    }

    @Test fun sameFareAndDistancesButDifferentAddressesIsANewTrip() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        assertEquals(
            OfferSessionTracker.Result.NEW,
            tracker.observeOffer(offer(pickupAddress = "Soseaua Nordului 1", destination = "Strada Curcubeului 32"))
        )
    }

    @Test fun streetAbbreviationsDoNotCreateDuplicateSessions() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        assertEquals(
            OfferSessionTracker.Result.DUPLICATE,
            tracker.observeOffer(offer(pickupAddress = "Str. Republicii 10", destination = "Bd. Bucuresti 20"))
        )
    }

    @Test fun differentHouseNumbersAreDifferentRoutes() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        assertEquals(
            OfferSessionTracker.Result.NEW,
            tracker.observeOffer(offer(pickupAddress = "Strada Republicii 100", destination = "Bulevardul Bucuresti 200"))
        )
    }

    @Test fun dismissedOfferIsSuppressedOnlyUntilCardDisappears() {
        val tracker = OfferSessionTracker()
        val same = offer()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(same))
        tracker.closeActive()
        assertEquals(OfferSessionTracker.Result.SUPPRESSED, tracker.observeOffer(same))
        repeat(OfferSessionTracker.DEFAULT_CLEAR_AFTER_MISSES) { tracker.observeNoOffer() }
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(same))
    }

    @Test fun differentRouteWithSameFareIsNotSuppressedAfterDismissal() {
        val tracker = OfferSessionTracker()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(offer()))
        tracker.closeActive()
        assertEquals(
            OfferSessionTracker.Result.NEW,
            tracker.observeOffer(offer(pickup = 2.5, trip = 2.5, pickupAddress = "Soseaua Nordului 1", destination = "Strada Curcubeului 32"))
        )
    }

    @Test fun partialOfferCanBeRefinedWithoutCreatingAnotherSession() {
        val tracker = OfferSessionTracker()
        assertEquals(
            OfferSessionTracker.Result.NEW,
            tracker.observeOffer(offer(pickup = null, trip = null, pickupAddress = null, destination = null))
        )
        assertEquals(OfferSessionTracker.Result.UPDATED, tracker.observeOffer(offer()))
    }

    @Test fun sameFareWithoutRouteEvidenceIsNotBlacklistedAsAClosedTrip() {
        val tracker = OfferSessionTracker()
        val partial = offer(pickup = null, trip = null, pickupAddress = null, destination = null, pickupMinutes = null, durationMinutes = null)
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(partial))
        tracker.closeActive()
        assertEquals(OfferSessionTracker.Result.NEW, tracker.observeOffer(partial))
    }
}

package ro.boltprofit.assistant.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrFrameValidatorTest {
    private val offer = RideOffer(
        fareLei = 18.50,
        pickupKm = 2.0,
        tripKm = 5.0,
        durationMinutes = 12,
        pickupAddress = "Strada Exemplu 1",
        destination = "Bulevardul Exemplu 2"
    )
    private val text = "18,50 lei\nPreluare\n2 km\nCursă\n5 km\n12 min"

    @Test
    fun requiresTwoMatchingFreshFrames() {
        val validator = OcrFrameValidator()
        assertFalse(validator.confirm(offer, text, 1000L, 1000L))
        assertTrue(validator.confirm(offer, text, 1700L, 1700L))
    }

    @Test
    fun rejectsStaleFrames() {
        val validator = OcrFrameValidator()
        assertFalse(validator.confirm(offer, text, 1000L, 3000L))
    }

    @Test
    fun missResetsConfirmation() {
        val validator = OcrFrameValidator()
        assertFalse(validator.confirm(offer, text, 1000L, 1000L))
        validator.observeMiss()
        assertFalse(validator.confirm(offer, text, 1500L, 1500L))
    }

    @Test
    fun rejectsFramesWithoutIndependentRouteEvidence() {
        val validator = OcrFrameValidator()
        assertFalse(validator.confirm(offer, "18,50 lei cursă", 1000L, 1000L))
    }
}

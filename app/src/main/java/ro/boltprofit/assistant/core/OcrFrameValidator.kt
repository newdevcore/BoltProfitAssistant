package ro.boltprofit.assistant.core

import java.util.Locale

/**
 * OCR-only admission gate. A candidate must contain a fare and at least two
 * independent route/time signals, then recur in a second fresh frame.
 *
 * Accessibility-tree offers intentionally bypass this gate because those events
 * are already tied to the driver's package and can arrive as partial fragments.
 */
class OcrFrameValidator(
    private val confirmationWindowMs: Long = DEFAULT_CONFIRMATION_WINDOW_MS,
    private val maxFrameAgeMs: Long = DEFAULT_MAX_FRAME_AGE_MS
) {
    private data class Candidate(
        val offer: RideOffer,
        val fingerprint: String,
        val capturedAt: Long,
        val text: String
    )

    private var candidate: Candidate? = null

    @Synchronized
    fun confirm(offer: RideOffer, text: String, capturedAt: Long, now: Long = capturedAt): Boolean {
        if (capturedAt <= 0L || now < capturedAt || now - capturedAt > maxFrameAgeMs) {
            candidate = null
            return false
        }
        if (!hasIndependentEvidence(text)) {
            candidate = null
            return false
        }

        val fingerprint = fingerprint(offer)
        // A fare plus both route distances and independent offer evidence is a
        // high-confidence single-frame result. Do not wait for a second screenshot
        // when the complete route is already visible; this removes avoidable HUD lag.
        if (offer.pickupKm != null && offer.tripKm != null) {
            candidate = Candidate(offer, fingerprint, capturedAt, text)
            return true
        }
        val previous = candidate
        if (previous != null &&
            now - previous.capturedAt in 1..confirmationWindowMs &&
            previous.fingerprint == fingerprint &&
            compatible(previous.offer, offer)
        ) {
            candidate = Candidate(merge(previous.offer, offer), fingerprint, capturedAt, text)
            return true
        }

        candidate = Candidate(offer, fingerprint, capturedAt, text)
        return false
    }

    @Synchronized
    fun observeMiss() {
        candidate = null
    }

    @Synchronized
    fun reset() {
        candidate = null
    }

    private fun hasIndependentEvidence(text: String): Boolean {
        val normalized = normalize(text)
        val signals = listOf(
            Regex("\\b\\d+(?:[,.]\\d+)?\\s*km\\b").containsMatchIn(normalized),
            Regex("\\b\\d{1,3}\\s*(?:min|minut(?:e|a|ul)?)\\b").containsMatchIn(normalized),
            Regex("\\b(?:preluare|pickup|destinatie|dropoff|cursa|trip)\\b").containsMatchIn(normalized),
            normalized.lineSequence().count { line ->
                line.trim().length >= 6 &&
                    !Regex("\\d+(?:[,.]\\d+)?\\s*(?:km|min)\\b").containsMatchIn(line)
            } >= 2
        ).count { it }
        return signals >= 2
    }

    private fun fingerprint(offer: RideOffer): String = listOf(
        String.format(Locale.ROOT, "%.2f", offer.fareLei),
        offer.serviceType,
        offer.isExclusive.toString()
    ).joinToString("|")

    private fun compatible(a: RideOffer, b: RideOffer): Boolean {
        if (kotlin.math.abs(a.fareLei - b.fareLei) >= 0.02) return false
        if (a.serviceType != b.serviceType && a.serviceType != "STANDARD" && b.serviceType != "STANDARD") return false
        if (a.isExclusive != b.isExclusive) return false
        if (!near(a.pickupKm, b.pickupKm, 0.6)) return false
        if (!near(a.tripKm, b.tripKm, 0.8)) return false
        if (!nearInt(a.durationMinutes, b.durationMinutes, 3)) return false
        if (!nearInt(a.pickupDurationMinutes, b.pickupDurationMinutes, 3)) return false
        return true
    }

    private fun near(a: Double?, b: Double?, tolerance: Double): Boolean =
        a == null || b == null || kotlin.math.abs(a - b) <= tolerance

    private fun nearInt(a: Int?, b: Int?, tolerance: Int): Boolean =
        a == null || b == null || kotlin.math.abs(a - b) <= tolerance

    private fun merge(a: RideOffer, b: RideOffer): RideOffer = a.copy(
        pickupKm = b.pickupKm ?: a.pickupKm,
        tripKm = b.tripKm ?: a.tripKm,
        durationMinutes = b.durationMinutes ?: a.durationMinutes,
        pickupDurationMinutes = b.pickupDurationMinutes ?: a.pickupDurationMinutes,
        pickupAddress = b.pickupAddress ?: a.pickupAddress,
        destination = b.destination ?: a.destination
    )

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace("\u00A0", " ")
        .replace("ă", "a").replace("â", "a").replace("î", "i")
        .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")

    companion object {
        const val DEFAULT_CONFIRMATION_WINDOW_MS = 2500L
        const val DEFAULT_MAX_FRAME_AGE_MS = 1800L
    }
}

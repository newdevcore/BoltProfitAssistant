package ro.boltprofit.assistant.core

import java.util.Locale

/**
 * Tracks one visible offer lifecycle per driver platform.
 *
 * Repeated OCR frames update the active offer rather than creating duplicate rides.
 * A terminal offer is suppressed only while the same card remains visible. Three
 * consecutive full-screen OCR observations without an offer end the visual session,
 * allowing a later offer with the exact same fare and route to be treated as new.
 */
class OfferSessionTracker(
    private val clearAfterMisses: Int = DEFAULT_CLEAR_AFTER_MISSES,
    private val maxClosedOffers: Int = 8
) {
    enum class Result { NEW, UPDATED, DUPLICATE, SUPPRESSED }

    private var activeOffer: RideOffer? = null
    private var activeSessionId: Long? = null
    private var nextSessionId = 0L
    private val closedOffers = ArrayDeque<RideOffer>()
    private var consecutiveMisses = 0

    @Synchronized
    fun observeOffer(offer: RideOffer): Result {
        consecutiveMisses = 0

        if (closedOffers.any { sameClosedOffer(it, offer) }) {
            return Result.SUPPRESSED
        }

        val current = activeOffer
        if (current != null && sameOffer(current, offer)) {
            val merged = merge(current, offer)
            activeOffer = merged
            return if (merged != current) Result.UPDATED else Result.DUPLICATE
        }

        if (current != null) rememberClosed(current)
        activeOffer = offer
        nextSessionId += 1L
        activeSessionId = nextSessionId
        return Result.NEW
    }

    /** Call only with a non-empty, successfully processed full-window OCR frame. */
    @Synchronized
    fun observeNoOffer(): Boolean {
        consecutiveMisses++
        if (consecutiveMisses < clearAfterMisses) return false
        activeOffer = null
        activeSessionId = null
        closedOffers.clear()
        consecutiveMisses = 0
        return true
    }

    @Synchronized
    fun activeSessionId(): Long? = activeSessionId

    @Synchronized
    fun activeOffer(sessionId: Long): RideOffer? =
        if (activeSessionId == sessionId) activeOffer else null

    @Synchronized
    fun isActive(sessionId: Long): Boolean = activeSessionId == sessionId

    @Synchronized
    fun isActive(offer: RideOffer): Boolean =
        activeOffer?.let { sameOffer(it, offer) } == true

    /** Ends the active visual offer, retaining it until the card has disappeared. */
    @Synchronized
    fun closeActive(): RideOffer? {
        val closed = activeOffer ?: return null
        rememberClosed(closed)
        activeOffer = null
        activeSessionId = null
        consecutiveMisses = 0
        return closed
    }

    @Synchronized
    fun closeActive(sessionId: Long): RideOffer? {
        if (activeSessionId != sessionId) return null
        return closeActive()
    }

    @Synchronized
    fun reset() {
        activeOffer = null
        activeSessionId = null
        closedOffers.clear()
        consecutiveMisses = 0
    }

    private fun rememberClosed(offer: RideOffer) {
        if (closedOffers.none { sameOffer(it, offer) }) {
            closedOffers.addLast(offer)
            while (closedOffers.size > maxClosedOffers) closedOffers.removeFirst()
        }
    }

    // A closed offer is suppressed only when both observations contain enough
    // route evidence to distinguish it from another ride with the same fare.
    // Fare/category alone are deliberately never considered a unique identity.
    private fun sameClosedOffer(a: RideOffer, b: RideOffer): Boolean {
        fun routeEvidence(offer: RideOffer): Int =
            (if (offer.pickupKm != null) 1 else 0) +
                (if (offer.tripKm != null) 1 else 0) +
                (if (!offer.pickupAddress.isNullOrBlank()) 1 else 0) +
                (if (!offer.destination.isNullOrBlank()) 1 else 0)
        return routeEvidence(a) >= 2 && routeEvidence(b) >= 2 &&
            a.serviceType == b.serviceType && a.isExclusive == b.isExclusive && sameOffer(a, b)
    }

    private fun sameOffer(a: RideOffer, b: RideOffer): Boolean {
        if (kotlin.math.abs(a.fareLei - b.fareLei) >= 0.02) return false
        if (a.isExclusive != b.isExclusive) return false
        if (a.serviceType != b.serviceType &&
            a.serviceType != "STANDARD" && b.serviceType != "STANDARD"
        ) return false

        if (!closeNullable(a.pickupKm, b.pickupKm, 0.3)) return false
        if (!closeNullable(a.tripKm, b.tripKm, 0.5)) return false
        if (!closeNullableInt(a.pickupDurationMinutes, b.pickupDurationMinutes, 2)) return false
        if (!closeNullableInt(a.durationMinutes, b.durationMinutes, 2)) return false
        if (!compatibleAddress(a.pickupAddress, b.pickupAddress)) return false
        if (!compatibleAddress(a.destination, b.destination)) return false
        return true
    }

    private fun merge(a: RideOffer, b: RideOffer): RideOffer = a.copy(
        pickupKm = b.pickupKm ?: a.pickupKm,
        tripKm = b.tripKm ?: a.tripKm,
        pickupDurationMinutes = b.pickupDurationMinutes ?: a.pickupDurationMinutes,
        durationMinutes = b.durationMinutes ?: a.durationMinutes,
        pickupAddress = if (a.pickupAddress.isNullOrBlank()) b.pickupAddress else a.pickupAddress,
        destination = if (a.destination.isNullOrBlank()) b.destination else a.destination,
        serviceType = if (b.serviceType != "STANDARD") b.serviceType else a.serviceType
    )

    private fun closeNullable(a: Double?, b: Double?, tolerance: Double): Boolean =
        a == null || b == null || kotlin.math.abs(a - b) <= tolerance

    private fun closeNullableInt(a: Int?, b: Int?, tolerance: Int): Boolean =
        a == null || b == null || kotlin.math.abs(a - b) <= tolerance

    private fun compatibleAddress(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return true
        val left = normalizeAddress(a)
        val right = normalizeAddress(b)
        if (left == right) return true
        val leftTokens = left.split(' ').filter { it.length > 2 || it.all(Char::isDigit) }.toSet()
        val rightTokens = right.split(' ').filter { it.length > 2 || it.all(Char::isDigit) }.toSet()
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) return false
        val overlap = leftTokens.intersect(rightTokens).size.toDouble() /
            minOf(leftTokens.size, rightTokens.size).toDouble()
        return overlap >= 0.7
    }

    private fun normalizeAddress(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { token ->
                token.isNotBlank() && token !in setOf(
                    "strada", "str", "soseaua", "sos",
                    "bulevardul", "bulevard", "bd"
                )
            }
            .joinToString(" ")

    companion object {
        const val DEFAULT_CLEAR_AFTER_MISSES = 3
    }
}

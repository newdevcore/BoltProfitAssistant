package ro.boltprofit.assistant.core

import java.util.Locale

/**
 * Rejects scheduled/reservation/history screens. RidePulse is intended to process
 * only incoming on-demand offer cards, never a list of future bookings.
 */
object DirectOfferContext {
    private val scheduledScreen = Regex(
        "\\b(programate|programata|programată|programări|programari|rezervări|rezervari|rezervare|rezervat|scheduled|schedule|upcoming rides|upcoming trips|bookings|reservations|precomenzi)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isEligible(text: String): Boolean {
        val normalized = text.lowercase(Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        return !scheduledScreen.containsMatchIn(normalized)
    }
}

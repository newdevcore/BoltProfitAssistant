package ro.boltprofit.assistant.core

/**
 * Parses the Uber Driver offer card from a larger Accessibility/OCR screen dump.
 * All distance fields are deliberately matched after the fare and in order, so
 * map labels or unrelated distances elsewhere on screen cannot be mixed in.
 */
object UberOfferParser {
    private val farePattern = Regex(
        "(?<![\\d])((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)[,.]\\d{2})\\s*(?:RON|LEI)\\b",
        RegexOption.IGNORE_CASE
    )
    private val pickupPattern = Regex(
        "(?:la|în)\\s*\\d{1,3}\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)\\s*distan(?:ță|ta)",
        RegexOption.IGNORE_CASE
    )
    private val tripPattern = Regex(
        "curs[aă]\\s*:\\s*(\\d{1,3})\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)",
        RegexOption.IGNORE_CASE
    )
    private val destinationPattern = Regex(
        "curs[aă]\\s*:\\s*\\d{1,3}\\s*min[^\\n]*\\n\\s*([^\\n]+)",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): RideOffer? {
        val normalized = text
            .replace('\u00a0', ' ')
            .replace('\u202f', ' ')
            .replace('\r', '\n')

        val fareMatch = farePattern.find(normalized) ?: return null
        val fare = parseNumber(fareMatch.groupValues[1]) ?: return null
        if (fare <= 0.0) return null

        // Only inspect the offer-card text following the fare, not the map/header.
        val offerSection = normalized.substring(fareMatch.range.last + 1)
            .take(MAX_OFFER_SECTION_CHARS)

        val pickupMatch = pickupPattern.find(offerSection) ?: return null
        val tripMatch = tripPattern.find(offerSection, pickupMatch.range.last + 1) ?: return null

        val pickup = parseNumber(pickupMatch.groupValues[1]) ?: return null
        val duration = tripMatch.groupValues[1].toIntOrNull()
        val trip = parseNumber(tripMatch.groupValues[2]) ?: return null
        if (pickup < 0.0 || trip <= 0.0) return null

        // Defensive bounds reject common OCR matches from map labels or unrelated UI.
        if (pickup > MAX_PICKUP_KM || trip > MAX_TRIP_KM) return null

        val destination = destinationPattern.find(offerSection)
            ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

        return RideOffer(fare, pickup, trip, duration, destination)
    }

    private fun parseNumber(raw: String): Double? =
        raw.replace(',', '.').toDoubleOrNull()

    private const val MAX_OFFER_SECTION_CHARS = 900
    private const val MAX_PICKUP_KM = 100.0
    private const val MAX_TRIP_KM = 300.0
}

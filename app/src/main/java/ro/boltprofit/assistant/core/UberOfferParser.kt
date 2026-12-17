package ro.boltprofit.assistant.core

/** Strict parser for Uber Driver offer cards. Unknown/incomplete layouts are rejected. */
object UberOfferParser {
    private val farePattern = Regex("(?<![\\d])((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)[,.]\\d{2})\\s*(?:RON|LEI)\\b", RegexOption.IGNORE_CASE)
    private val pickupPattern = Regex("(?:la|în)\\s*\\d{1,3}\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)\\s*distan(?:ță|ta)", RegexOption.IGNORE_CASE)
    private val tripPattern = Regex("(?:curs[aă])\\s*:\\s*\\d{1,3}\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)", RegexOption.IGNORE_CASE)
    private val destinationPattern = Regex("(?:curs[aă])\\s*:[^\\n]*\\n[^\\n]*\\n([^\\n]+)", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ')
        val fareRaw = farePattern.find(normalized)?.groupValues?.get(1) ?: return null
        val pickupRaw = pickupPattern.find(normalized)?.groupValues?.get(1) ?: return null
        val tripRaw = tripPattern.find(normalized)?.groupValues?.get(1) ?: return null
        val fare = parseNumber(fareRaw) ?: return null
        val pickup = parseNumber(pickupRaw) ?: return null
        val trip = parseNumber(tripRaw) ?: return null
        if (fare <= 0.0 || pickup < 0.0 || trip <= 0.0) return null
        val duration = Regex("curs[aă]\\s*:\\s*(\\d{1,3})\\s*min", RegexOption.IGNORE_CASE)
            .find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        val destination = destinationPattern.find(normalized)?.groupValues?.get(1)?.trim()
        return RideOffer(fare, pickup, trip, duration, destination)
    }

    private fun parseNumber(raw: String): Double? = raw.replace(',', '.').toDoubleOrNull()
}

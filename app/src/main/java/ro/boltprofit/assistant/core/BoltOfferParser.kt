package ro.boltprofit.assistant.core

/** Parser pentru textul expus de Bolt Driver sau extras local prin OCR. */
object BoltOfferParser {
    private val money = Regex("(?<!\\d)(\\d{1,3}(?:[ .]\\d{3})*(?:[,.]\\d{1,2})?|\\d+(?:[,.]\\d{1,2})?)\\s*(?:lei|RON)", RegexOption.IGNORE_CASE)
    private val km = Regex("(\\d+(?:[,.]\\d+)?)\\s*km", RegexOption.IGNORE_CASE)
    private val minutes = Regex("(\\d{1,3})\\s*(?:min|minut|minute)", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ')
        val fare = money.findAll(normalized).mapNotNull { parseLocalizedNumber(it.groupValues[1]) }.firstOrNull()
            ?: return null
        val distances = km.findAll(normalized).mapNotNull { parseLocalizedNumber(it.groupValues[1]) }.toList()
        val duration = minutes.find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        if (distances.isEmpty()) return RideOffer(fare, null, null, duration)
        // If only one distance is visible, treat it as trip distance; do not duplicate it as pickup.
        val pickup = distances.getOrNull(0).takeIf { distances.size >= 2 }
        val trip = if (distances.size >= 2) distances[1] else distances[0]
        return RideOffer(fare, pickup, trip, duration)
    }

    private fun parseLocalizedNumber(raw: String): Double? {
        val value = raw.replace(" ", "")
        val lastComma = value.lastIndexOf(',')
        val lastDot = value.lastIndexOf('.')
        val normalized = when {
            lastComma >= 0 && lastDot >= 0 -> if (lastComma > lastDot) value.replace(".", "").replace(',', '.') else value.replace(",", "")
            lastComma >= 0 -> value.replace(".", "").replace(',', '.')
            else -> value
        }
        return normalized.toDoubleOrNull()
    }
}
package ro.boltprofit.assistant.core
object BoltOfferParser {
    private val money = Regex("(?<!\\d)(\\d{1,3}(?:[ .]\\d{3})*(?:[,.]\\d{1,2})?)\\s*(?:lei|RON)", RegexOption.IGNORE_CASE)
    private val km = Regex("(\\d+(?:[,.]\\d+)?)\\s*km", RegexOption.IGNORE_CASE)
    private val minutes = Regex("(\\d{1,3})\\s*(?:min|minut|minute)", RegexOption.IGNORE_CASE)
    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ')
        val fare = money.findAll(normalized).mapNotNull { parseNumber(it.groupValues[1]) }.firstOrNull() ?: return null
        val distances = km.findAll(normalized).mapNotNull { parseNumber(it.groupValues[1]) }.toList()
        if (distances.isEmpty()) return RideOffer(fare, null, null, minutes.find(normalized)?.groupValues?.get(1)?.toIntOrNull())
        val pickup = distances.getOrNull(0)
        val trip = distances.getOrNull(1) ?: distances.getOrNull(0)
        val duration = minutes.find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        return RideOffer(fare, pickup, trip, duration)
    }
    private fun parseNumber(raw: String): Double? {
        val value = raw.replace(" ", "")
        val comma = value.lastIndexOf(',')
        val dot = value.lastIndexOf('.')
        val normalized = when {
            comma >= 0 && dot >= 0 -> if (comma > dot) value.replace(".", "").replace(',', '.') else value.replace(",", "")
            comma >= 0 -> value.replace(',', '.')
            dot >= 0 -> if (value.length - dot - 1 == 3) value.replace(".", "") else value
            else -> value
        }
        return normalized.toDoubleOrNull()
    }
}
package ro.boltprofit.assistant.core

/** Parser for Romanian Bolt Driver offer text. Incomplete distance data is rejected. */
object BoltOfferParser {
    private val money = Regex("(?<![\\d])((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)(?:[,.]\\d{1,2})?)\\s*(?:lei|ron)", RegexOption.IGNORE_CASE)
    private val km = Regex("(\\d+(?:[,.]\\d+)?)\\s*km\\b", RegexOption.IGNORE_CASE)
    private val minutes = Regex("(\\d{1,3})\\s*(?:min|minut|minute)(?:\\s|$|[•,])", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ')
        val fare = money.findAll(normalized).mapNotNull { parseNumber(it.groupValues[1]) }.firstOrNull()
            ?: return null
        val distances = km.findAll(normalized).mapNotNull { parseNumber(it.groupValues[1]) }.toList()

        // Require both pickup and trip distances. A single distance is ambiguous,
        // so do not generate a profitability verdict from incomplete offer data.
        if (distances.size < 2) return null

        val pickup = distances[0]
        val trip = distances[1]
        val duration = minutes.find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        if (pickup < 0.0 || trip <= 0.0 || fare <= 0.0) return null

        return RideOffer(fare, pickup, trip, duration)
    }

    fun parseNumber(raw: String): Double? {
        val value = raw.replace(" ", "")
        val comma = value.lastIndexOf(',')
        val dot = value.lastIndexOf('.')
        val normalized = when {
            comma >= 0 && dot >= 0 -> if (comma > dot) value.replace(".", "").replace(',', '.') else value.replace(",", "")
            comma >= 0 -> value.replace(',', '.')
            dot >= 0 && value.length - dot - 1 == 3 -> value.replace(".", "")
            else -> value
        }
        return normalized.toDoubleOrNull()
    }
}

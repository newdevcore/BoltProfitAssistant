package ro.boltprofit.assistant.core

/** Parser for Romanian Bolt Driver offer text. Incomplete distance data is rejected. */
object BoltOfferParser {
    private val money = Regex("(?<![\\d])((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)(?:[,.]\\d{1,2})?)\\s*(?:lei|ron)", RegexOption.IGNORE_CASE)
    private val km = Regex("(\\d+(?:[,.]\\d+)?)\\s*km\\b", RegexOption.IGNORE_CASE)
    private val minutes = Regex("(\\d{1,3})\\s*(?:min|minut|minute)(?:\\s|$|[•,])", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ')
        val fareMatch = money.find(normalized) ?: return null
        val fare = parseNumber(fareMatch.groupValues[1]) ?: return null
        // Ignore map/route distances that appear before the actual offer fare.
        val card = normalized.substring(fareMatch.range.last + 1).take(1000)
        val distances = km.findAll(card).mapNotNull { parseNumber(it.groupValues[1]) }.toList()

        // Require both pickup and trip distances. A single distance is ambiguous,
        // so do not generate a profitability verdict from incomplete offer data.
        if (distances.size < 2) return null

        val pickup = distances[0]
        val trip = distances[1]
        val duration = minutes.find(card)?.groupValues?.get(1)?.toIntOrNull()
        if (pickup < 0.0 || trip <= 0.0 || fare <= 0.0) return null

        val lines = card.lines().map { it.trim() }.filter { it.isNotBlank() }
        val pickupIndex = lines.indexOfFirst { it.contains("preluare", true) || it.contains("pickup", true) }
        val tripIndex = lines.indexOfFirst { it.contains("curs", true) || it.contains("destina", true) || it.contains("dropoff", true) }
        val pickupAddress = if (pickupIndex >= 0) lines.getOrNull(pickupIndex + 1)?.takeIf(::looksLikeAddress) else null
        val destination = if (tripIndex >= 0) lines.getOrNull(tripIndex + 1)?.takeIf(::looksLikeAddress) else null
        val serviceType = classifyService(normalized)
        val exclusive = Regex("\\b(exclusiv|priority)\\b", RegexOption.IGNORE_CASE).containsMatchIn(normalized)
        return RideOffer(fare, pickup, trip, duration, destination, exclusive, pickupAddress, serviceType)
    }

    private fun classifyService(text: String): String {
        val value = text.lowercase(java.util.Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        return when {
            Regex("\\b(pet|animal|animale|transport animale)\\b").containsMatchIn(value) -> "PET"
            Regex("\\b(colet|colete|delivery|livrare|send|courier|package)\\b").containsMatchIn(value) -> "COLET"
            Regex("\\b(comfort|confort)\\b").containsMatchIn(value) -> "COMFORT"
            Regex("\\b(xl|6 locuri|7 locuri|van)\\b").containsMatchIn(value) -> "XL"
            Regex("\\b(electric|green)\\b").containsMatchIn(value) -> "GREEN"
            Regex("\\b(priority|prioritara|prioritara)\\b").containsMatchIn(value) -> "PRIORITY"
            Regex("\\b(women|femei)\\b").containsMatchIn(value) -> "WOMEN"
            else -> "STANDARD"
        }
    }

    private fun looksLikeAddress(value: String): Boolean {
        val normalized = value.trim().lowercase(java.util.Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        if (normalized in setOf("destinatie", "preluare", "pickup", "dropoff", "adresa", "address", "cursa", "cursă")) return false
        return value.length >= 4 && !Regex("\\d+(?:[,.]\\d+)?\\s*km", RegexOption.IGNORE_CASE).containsMatchIn(value) &&
            !Regex("\\d+\\s*(?:min|minut)", RegexOption.IGNORE_CASE).containsMatchIn(value)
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

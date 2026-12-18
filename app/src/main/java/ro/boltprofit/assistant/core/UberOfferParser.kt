package ro.boltprofit.assistant.core

/** Parses Uber Driver offer cards from a larger Accessibility/OCR screen dump. */
object UberOfferParser {
    private val farePattern = Regex("(?<![\\d])((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)[,.]\\d{2})\\s*(?:RON|LEI)\\b", RegexOption.IGNORE_CASE)
    private val pickupPattern = Regex("(?:la|în)?\\s*\\d{1,3}\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)(?:\\s*distan(?:ță|ta))?", RegexOption.IGNORE_CASE)
    private val tripPattern = Regex("curs[aă]?\\s*:?\\s*(\\d{1,3})\\s*min(?:\\.|ut(?:e)?)?\\s*\\(\\s*(\\d+(?:[,.]\\d+)?)\\s*km\\s*\\)", RegexOption.IGNORE_CASE)
    private val destinationPattern = Regex("curs[aă]?\\s*:?\\s*\\d{1,3}\\s*min[^\\n]*\\n\\s*([^\\n]+)", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ').replace('\r', '\n')
        val fareMatch = farePattern.find(normalized) ?: return null
        val fare = parseNumber(fareMatch.groupValues[1]) ?: return null
        if (fare <= 0.0) return null

        // Parse distances only in the card section after its fare; map distances above
        // the card must never be mistaken for pickup/trip distances.
        val card = normalized.substring(fareMatch.range.last + 1).take(900)
        val pickupMatch = pickupPattern.find(card) ?: return null
        val tripMatch = tripPattern.find(card, pickupMatch.range.last + 1) ?: return null
        val pickup = parseNumber(pickupMatch.groupValues[1]) ?: return null
        val duration = tripMatch.groupValues[1].toIntOrNull()
        val trip = parseNumber(tripMatch.groupValues[2]) ?: return null
        if (pickup < 0.0 || trip <= 0.0 || pickup > 100.0 || trip > 300.0) return null

        fun validAddress(value: String?): String? {
            val candidate = value?.trim()?.takeIf { it.length >= 4 } ?: return null
            val normalizedAddress = candidate.lowercase(java.util.Locale.ROOT)
                .replace("ă", "a").replace("â", "a").replace("î", "i")
                .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
            return candidate.takeUnless { normalizedAddress in setOf("destinatie", "preluare", "pickup", "dropoff", "adresa", "address") }
        }
        val destination = validAddress(destinationPattern.find(card)?.groupValues?.get(1))
        val pickupAddress = validAddress(Regex("distan(?:ță|ta)[^\\n]*\\n\\s*([^\\n]+)", RegexOption.IGNORE_CASE)
            .find(card)?.groupValues?.get(1))
        val offerHeader = normalized.take(fareMatch.range.first + 1)
        // Uber Priority is a priority pickup/offer variant; keep it flagged like an exclusive offer.
        val exclusive = Regex("\\b(exclusiv(?:ă|a)?|priority)\\b", RegexOption.IGNORE_CASE).containsMatchIn(offerHeader)
        return RideOffer(fare, pickup, trip, duration, destination, exclusive, pickupAddress, classifyService(normalized))
    }

    private fun classifyService(text: String): String {
        val value = text.lowercase(java.util.Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        return when {
            Regex("\\b(pet|animal|animale|uber pet)\\b").containsMatchIn(value) -> "PET"
            Regex("\\b(connect|courier|package|colet|colete|delivery|livrare|uber package)\\b").containsMatchIn(value) -> "COLET"
            Regex("\\b(priority|prioritara)\\b").containsMatchIn(value) -> "PRIORITY"
            Regex("\\b(comfort|confort)\\b").containsMatchIn(value) -> "COMFORT"
            Regex("\\b(uberxl|xl|xxl|6 locuri|7 locuri)\\b").containsMatchIn(value) -> "XL"
            Regex("\\b(green|electric)\\b").containsMatchIn(value) -> "GREEN"
            Regex("\\b(black|lux|premium)\\b").containsMatchIn(value) -> "PREMIUM"
            Regex("\\b(share|pool)\\b").containsMatchIn(value) -> "SHARED"
            Regex("\\b(assist|access)\\b").containsMatchIn(value) -> "ASSIST"
            else -> "STANDARD"
        }
    }

    private fun parseNumber(raw: String): Double? = raw.replace(',', '.').toDoubleOrNull()
}

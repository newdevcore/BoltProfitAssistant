package ro.boltprofit.assistant.core

import java.util.Locale

/** Parser for Romanian Bolt Driver offer text. Missing OCR fields remain null. */
object BoltOfferParser {
    private val money = Regex(
        "((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)(?:[,.]\\d{1,2})?)\\s*(?:lei|ron)\\b|" +
            "\\b(?:lei|ron)\\s*((?:\\d{1,3}(?:[ .]\\d{3})+|\\d+)(?:[,.]\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )
    private val km = Regex("(\\d+(?:[,.]\\d+)?)\\s*km\\b", RegexOption.IGNORE_CASE)
    private val minutes = Regex("(\\d{1,3})\\s*(?:min(?:ut(?:e)?)?)(?:\\.|\\s|$|[•,])", RegexOption.IGNORE_CASE)
    private val offerContext = Regex(
        "\\b(preluare|pickup|curs[aă]?|trip|destina(?:ție|tie)|dropoff|accept[aă]?|ofert[aă]?|\\d+(?:[,.]\\d+)?\\s*km|\\d+\\s*min)\\b",
        RegexOption.IGNORE_CASE
    )

    private data class DistanceHit(val value: Double, val prefix: String)

    fun parse(text: String): RideOffer? {
        if (!DirectOfferContext.isEligible(text)) return null
        val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ').replace('\r', '\n')
        // Bolt can show a separate Priority/bonus amount (for example
        // "+2,92 lei inclus") before the actual ride fare. Select the fare
        // associated with the NET/taxes-included label, not the first currency
        // amount encountered in the accessibility/OCR text.
        val fareMatch = money.findAll(normalized).maxByOrNull { match ->
            val before = normalized.substring((match.range.first - 24).coerceAtLeast(0), match.range.first).lowercase(Locale.ROOT)
            val after = normalized.substring(match.range.last + 1, (match.range.last + 65).coerceAtMost(normalized.length)).lowercase(Locale.ROOT)
            var score = 0
            if (Regex("\\bnet\\b").containsMatchIn(after)) score += 8
            if (Regex("taxe\\s+incluse|net,?\\s*taxe").containsMatchIn(after)) score += 6
            if (before.trimEnd().endsWith("+")) score -= 12
            if (Regex("\\binclus(?:a|e)?\\b").containsMatchIn(after)) score -= 8
            if (Regex("\\bprioritate\\b|\\bpriority\\b").containsMatchIn(before)) score -= 5
            score
        } ?: return null
        val rawFare = fareMatch.groupValues[1].ifBlank { fareMatch.groupValues[2] }
        val fare = parseNumber(rawFare) ?: return null
        if (!fare.isFinite() || fare <= 0.0 || fare > 10000.0) return null

        // OCR block order is not stable: some Bolt layouts expose route labels and
        // distances before the fare. Validate context across the full recognized frame
        // and inspect a bounded region around the fare instead of assuming all fields
        // occur after the price.
        if (!offerContext.containsMatchIn(normalized)) return null
        val cardStart = (fareMatch.range.first - 600).coerceAtLeast(0)
        val card = normalized.substring(cardStart).take(2000)

        val distanceHits = km.findAll(card).mapNotNull { match ->
            val value = parseNumber(match.groupValues[1]) ?: return@mapNotNull null
            if (!value.isFinite() || value < 0.0 || value > 300.0) return@mapNotNull null
            val lineStart = card.lastIndexOf('\n', match.range.first).let { if (it < 0) 0 else it + 1 }
            DistanceHit(value, card.substring(lineStart, match.range.first).lowercase(Locale.ROOT))
        }.toList()

        fun isPickup(prefix: String): Boolean =
            prefix.contains("preluare") || prefix.contains("pickup") ||
                Regex("\\bla\\s+\\d+\\s*min").containsMatchIn(prefix)

        fun isTrip(prefix: String): Boolean =
            prefix.contains("curs") || prefix.contains("trip") ||
                prefix.contains("destina") || prefix.contains("dropoff")

        val explicitPickup = distanceHits.firstOrNull { isPickup(it.prefix) }
        val explicitTrip = distanceHits.firstOrNull { isTrip(it.prefix) && it !== explicitPickup }
        if (distanceHits.size == 1 && explicitPickup == null && explicitTrip == null) return null
        val pickupHit = explicitPickup ?: if (distanceHits.size >= 2) {
            distanceHits.firstOrNull { it !== explicitTrip }
        } else null
        val tripHit = explicitTrip ?: if (distanceHits.size >= 2) {
            distanceHits.firstOrNull { it !== pickupHit }
        } else null

        val minuteValues = minutes.findAll(card).mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..300 }.toList()
        val pickupDuration = minuteValues.getOrNull(0).takeIf { minuteValues.size >= 2 }
        val duration = if (minuteValues.size >= 2) minuteValues[1] else minuteValues.firstOrNull()

        val lines = card.lines().map { it.trim() }.filter { it.isNotBlank() }
        val pickupIndex = lines.indexOfFirst { it.contains("preluare", true) || it.contains("pickup", true) }
        val tripIndex = lines.indexOfFirst { it.contains("curs", true) || it.contains("destina", true) || it.contains("dropoff", true) }
        val pickupAddress = if (pickupIndex >= 0) lines.getOrNull(pickupIndex + 1)?.takeIf(::looksLikeAddress) else null
        val destination = if (tripIndex >= 0) lines.getOrNull(tripIndex + 1)?.takeIf(::looksLikeAddress) else null
        val serviceType = classifyService(normalized)
        val exclusive = Regex("\\b(exclusiv|priority)\\b", RegexOption.IGNORE_CASE).containsMatchIn(normalized)

        return RideOffer(
            fareLei = fare,
            pickupKm = pickupHit?.value,
            tripKm = tripHit?.value,
            durationMinutes = duration,
            destination = destination,
            isExclusive = exclusive,
            pickupAddress = pickupAddress,
            serviceType = serviceType,
            pickupDurationMinutes = pickupDuration
        )
    }

    private fun classifyService(text: String): String {
        val value = text.lowercase(Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        return when {
            Regex("\\b(pet|animal|animale|transport animale)\\b").containsMatchIn(value) -> "PET"
            Regex("\\b(colet|colete|delivery|livrare|send|courier|package)\\b").containsMatchIn(value) -> "COLET"
            Regex("\\b(comfort|confort)\\b").containsMatchIn(value) -> "COMFORT"
            Regex("\\b(xl|6 locuri|7 locuri|van)\\b").containsMatchIn(value) -> "XL"
            Regex("\\b(electric|green)\\b").containsMatchIn(value) -> "GREEN"
            Regex("\\b(priority|prioritara)\\b").containsMatchIn(value) -> "PRIORITY"
            Regex("\\b(women|femei)\\b").containsMatchIn(value) -> "WOMEN"
            else -> "STANDARD"
        }
    }

    private fun looksLikeAddress(value: String): Boolean {
        val normalized = value.trim().lowercase(Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
        if (normalized in setOf("destinatie", "preluare", "pickup", "dropoff", "adresa", "address", "cursa", "cursă")) return false
        return value.length >= 4 &&
            !Regex("\\d+(?:[,.]\\d+)?\\s*km", RegexOption.IGNORE_CASE).containsMatchIn(value) &&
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

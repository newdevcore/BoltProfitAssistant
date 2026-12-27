package ro.boltprofit.assistant.core

/** Tolerant parser for Uber Driver offer cards. It keeps fare-only offers instead of dropping them
 * when OCR misses one of the distance/ETA fields. Such records are explicitly INCOMPLETE in the
 * calculator until both trip distances are available.
 */
object UberOfferParser {
    private val moneyPattern = Regex(
        "(?:(?:RON|LEI)\\s*)?((?:\\d{1,3}(?:[ .]\\d{3})+|\\d{1,4})(?:[,.]\\d{1,2})?)\\s*(?:RON|LEI)\\b|" +
            "\\b(?:RON|LEI)\\s*((?:\\d{1,3}(?:[ .]\\d{3})+|\\d{1,4})(?:[,.]\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )
    private val kmPattern = Regex("(\\d{1,3}(?:[,.]\\d{1,2})?)\\s*km\\b", RegexOption.IGNORE_CASE)
    private val minutePattern = Regex("(\\d{1,3})\\s*(?:min(?:ute)?|minutes?)\\b", RegexOption.IGNORE_CASE)
    private val destinationPattern = Regex("curs[aă]?\\s*:?\\s*\\d{1,3}\\s*min[^\\n]*\\n\\s*([^\\n]+)", RegexOption.IGNORE_CASE)
    private val offerContextPattern = Regex("\\b(accept[aă]?|ofert[aă]?|preluare|pickup|curs[aă]?|trip|minute|minutes|\\d+\\s*min)\\b", RegexOption.IGNORE_CASE)

    fun parse(text: String): RideOffer? {
        if (!DirectOfferContext.isEligible(text)) return null
        val normalized = text
            .replace('\u00a0', ' ')
            .replace('\u202f', ' ')
            .replace('\r', '\n')
        val fareMatch = moneyPattern.find(normalized) ?: return null
        val rawFare = fareMatch.groupValues.getOrNull(1).orEmpty().ifBlank {
            fareMatch.groupValues.getOrNull(2).orEmpty()
        }
        val fare = parseNumber(rawFare) ?: return null
        if (fare <= 0.0 || fare > 10000.0) return null
        if (!offerContextPattern.containsMatchIn(normalized)) return null

        // Restrict extraction to the offer body after the price to avoid map labels above it.
        val card = normalized.substring(fareMatch.range.last + 1).take(1400)
        val distances = kmPattern.findAll(card).mapNotNull { parseNumber(it.groupValues[1]) }
            .filter { it >= 0.0 && it <= 300.0 }.take(3).toList()

        val pickupKm: Double?
        val tripKm: Double?
        when {
            distances.size >= 2 -> {
                pickupKm = distances[0].takeIf { it <= 100.0 }
                tripKm = distances[1].takeIf { it > 0.0 }
            }
            distances.size == 1 -> {
                // Preserve the semantic role from the OCR line: "La ... distanță" is pickup,
                // while "Cursă" is the paid trip. Never relabel one as the other.
                val distanceLine = card.lines().firstOrNull { kmPattern.containsMatchIn(it) }.orEmpty()
                val isPickupDistance = Regex("\\bla\\b.*distan", RegexOption.IGNORE_CASE)
                    .containsMatchIn(distanceLine)
                if (isPickupDistance) {
                    pickupKm = distances[0].takeIf { it > 0.0 }
                    tripKm = null
                } else {
                    pickupKm = null
                    tripKm = distances[0].takeIf { it > 0.0 }
                }
            }
            else -> {
                pickupKm = null
                tripKm = null
            }
        }

        val minuteValues = minutePattern.findAll(card).mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..300 }.take(3).toList()
        val pickupDuration = if (distances.size >= 2) minuteValues.getOrNull(0) else null
        val duration = if (distances.size >= 2) minuteValues.getOrNull(1) else minuteValues.firstOrNull()

        fun validAddress(value: String?): String? {
            val candidate = value?.trim()?.takeIf { it.length >= 4 } ?: return null
            val normalizedAddress = candidate.lowercase(java.util.Locale.ROOT)
                .replace("ă", "a").replace("â", "a").replace("î", "i")
                .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
            return candidate.takeUnless {
                normalizedAddress in setOf("destinatie", "preluare", "pickup", "dropoff", "adresa", "address")
            }
        }

        val destination = validAddress(destinationPattern.find(card)?.groupValues?.get(1))
        val pickupAddress = validAddress(
            Regex("distan(?:ță|ta)[^\\n]*\\n\\s*([^\\n]+)", RegexOption.IGNORE_CASE)
                .find(card)?.groupValues?.get(1)
        )
        val offerHeader = normalized.take(fareMatch.range.first + 1)
        val exclusive = Regex("\\b(exclusiv(?:ă|a)?|priority)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(offerHeader)

        return RideOffer(
            fareLei = fare,
            pickupKm = pickupKm,
            tripKm = tripKm,
            durationMinutes = duration,
            destination = destination,
            isExclusive = exclusive,
            pickupAddress = pickupAddress,
            serviceType = classifyService(normalized),
            pickupDurationMinutes = pickupDuration
        )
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

    private fun parseNumber(raw: String): Double? {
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

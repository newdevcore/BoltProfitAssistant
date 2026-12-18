package ro.boltprofit.assistant.core

import ro.boltprofit.assistant.data.RideRecord
import java.util.Calendar
import java.util.Locale

/**
 * Deterministic recommendations computed only from offers actually captured by the
 * AccessibilityService. No generated/demo records and no external demand estimates.
 */
data class RideRecommendation(
    val title: String,
    val message: String,
    val evidence: String,
    val severity: RecommendationSeverity = RecommendationSeverity.INFO
)

enum class RecommendationSeverity { INFO, POSITIVE, WARNING }

object RideInsights {
    private const val LOOKBACK_DAYS = 30
    private const val MIN_ACCEPTED_FOR_PERSONAL_INSIGHTS = 8
    private const val MIN_GROUP_SAMPLE = 3

    fun recommendations(rides: List<RideRecord>, nowMillis: Long = System.currentTimeMillis()): List<RideRecommendation> {
        val since = nowMillis - LOOKBACK_DAYS * 24L * 60L * 60L * 1000L
        val recent = rides.filter { it.createdAt in since..nowMillis }
        val accepted = recent.filter {
            it.decisionStatus.equals("ACCEPTATĂ", ignoreCase = true) &&
                it.totalKm > 0.0 && it.netLei.isFinite() && it.netLeiPerKm.isFinite() &&
                it.verdict != "INCOMPLETE"
        }
        val result = mutableListOf<RideRecommendation>()
        val confirmedDecisions = recent.count {
            it.decisionStatus in listOf("ACCEPTATĂ", "REFUZATĂ", "NEACCEPTATĂ")
        }
        val rejected = recent.count { it.decisionStatus == "REFUZATĂ" }
        val notAccepted = recent.count { it.decisionStatus == "NEACCEPTATĂ" }

        if (accepted.size < MIN_ACCEPTED_FOR_PERSONAL_INSIGHTS) {
            result += RideRecommendation(
                title = "Încă strângem suficiente date",
                message = "Sunt necesare cel puțin " + MIN_ACCEPTED_FOR_PERSONAL_INSIGHTS +
                    " oferte acceptate și analizabile în ultimele " + LOOKBACK_DAYS +
                    " de zile pentru recomandări personale. Nu folosim date demonstrative.",
                evidence = accepted.size.toString() + " / " + MIN_ACCEPTED_FOR_PERSONAL_INSIGHTS + " curse acceptate analizabile"
            )
        } else {
            val platformGroups = accepted.groupBy { it.platform.uppercase(Locale.ROOT) }
                .mapNotNull { (platform, items) ->
                    val km = items.sumOf { it.totalKm }
                    if (items.size < MIN_GROUP_SAMPLE || km <= 0.0) null
                    else Triple(platform, items.size, items.sumOf { it.netLei } / km)
                }.sortedByDescending { it.third }

            if (platformGroups.size >= 2) {
                val best = platformGroups.first()
                val second = platformGroups[1]
                val difference = best.third - second.third
                result += RideRecommendation(
                    title = "Platforma cu randament mai bun",
                    message = if (difference > 0.0)
                        best.first + " are momentan un randament mediu mai mare decât " + second.first + "."
                    else "Randamentul mediu al platformelor este foarte apropiat.",
                    evidence = best.first + ": " + format(best.third) + " lei/km din " + best.second +
                        " acceptări; " + second.first + ": " + format(second.third) + " lei/km din " + second.second,
                    severity = if (difference > 0.15) RecommendationSeverity.POSITIVE else RecommendationSeverity.INFO
                )
            } else if (platformGroups.size == 1) {
                val p = platformGroups.first()
                result += RideRecommendation(
                    title = "Randament observat pe " + p.first,
                    message = "Nu există încă un eșantion suficient pe ambele platforme pentru o comparație corectă.",
                    evidence = format(p.third) + " lei/km din " + p.second + " acceptări"
                )
            }

            val hourGroups = accepted.groupBy { ride ->
                val hour = Calendar.getInstance().apply { timeInMillis = ride.createdAt }.get(Calendar.HOUR_OF_DAY)
                (hour / 3) * 3
            }.mapNotNull { (startHour, items) ->
                val km = items.sumOf { it.totalKm }
                if (items.size < MIN_GROUP_SAMPLE || km <= 0.0) null
                else Triple(startHour, items.size, items.sumOf { it.netLei } / km)
            }.sortedByDescending { it.third }

            if (hourGroups.isNotEmpty()) {
                val best = hourGroups.first()
                val end = (best.first + 3) % 24
                result += RideRecommendation(
                    title = "Interval cu randament bun",
                    message = "În istoricul recent, intervalul acesta a avut cel mai bun randament dintre intervalele cu suficiente observații.",
                    evidence = String.format(Locale("ro", "RO"), "%02d:00–%02d:00 • %.2f lei/km • %d acceptări",
                        best.first, end, best.third, best.second),
                    severity = RecommendationSeverity.POSITIVE
                )
            }

            val pickupGroups = accepted.mapNotNull { ride ->
                val address = ride.pickupAddress?.trim()?.takeIf { it.length >= 5 }
                address?.let { it.lowercase(Locale("ro", "RO")) to ride }
            }.groupBy({ it.first }, { it.second })
                .mapNotNull { (address, items) ->
                    val km = items.sumOf { it.totalKm }
                    if (items.size < MIN_GROUP_SAMPLE || km <= 0.0) null
                    else Triple(address, items.size, items.sumOf { it.netLei } / km)
                }.sortedByDescending { it.third }

            if (pickupGroups.isNotEmpty()) {
                val best = pickupGroups.first()
                result += RideRecommendation(
                    title = "Punct de preluare repetat cu randament bun",
                    message = "Acest punct apare suficient de des în cursele acceptate și are cel mai bun randament dintre punctele comparabile.",
                    evidence = best.first + " • " + format(best.third) + " lei/km • " + best.second + " acceptări",
                    severity = RecommendationSeverity.POSITIVE
                )
            } else {
                result += RideRecommendation(
                    title = "Îmbunătățește datele de localizare",
                    message = "Nu există încă cel puțin " + MIN_GROUP_SAMPLE +
                        " curse acceptate cu aceeași adresă de preluare. Recomandările pe zone vor apărea când aplicația poate extrage adrese repetate.",
                    evidence = accepted.count { !it.pickupAddress.isNullOrBlank() }.toString() +
                        " din " + accepted.size + " acceptări au adresă de preluare"
                )
            }

            val negative = accepted.filter { it.netLei < 0.0 }
            if (negative.isNotEmpty()) {
                result += RideRecommendation(
                    title = "Atenție la cursele cu net negativ",
                    message = "Unele oferte acceptate au avut un net estimat negativ după costurile configurate. Verifică dacă distanțele, comisioanele și costurile fixe sunt corecte.",
                    evidence = negative.size.toString() + " din " + accepted.size + " acceptări • net cumulat " +
                        format(negative.sumOf { it.netLei }) + " lei",
                    severity = RecommendationSeverity.WARNING
                )
            }
        }

        if (confirmedDecisions >= 5) {
            val acceptanceRate = (recent.count { it.decisionStatus == "ACCEPTATĂ" }.toDouble() /
                confirmedDecisions.toDouble()) * 100.0
            result += RideRecommendation(
                title = "Rata de acceptare",
                message = "Procentul este calculat numai din decizii confirmate în aplicație; ofertele neconfirmate nu intră în calcul.",
                evidence = String.format(Locale("ro", "RO"), "%.1f%% acceptate • %d refuzate • %d neacceptate",
                    acceptanceRate, rejected, notAccepted)
            )
        }

        return result
    }

    private fun format(value: Double): String = String.format(Locale("ro", "RO"), "%.2f", value)
}

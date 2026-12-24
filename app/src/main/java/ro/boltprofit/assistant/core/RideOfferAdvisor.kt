package ro.boltprofit.assistant.core

import ro.boltprofit.assistant.data.RideRecord
import java.util.Locale

/**
 * Explainable, on-device offer guidance.
 * It never accepts or rejects an offer; it compares the current estimate with
 * the driver's own confirmed accepted rides when enough history exists.
 */
data class RideOfferAdvice(
    val headline: String,
    val explanation: String,
    val evidence: String
)

object RideOfferAdvisor {
    private const val LOOKBACK_DAYS = 30
    private const val MIN_PERSONAL_SAMPLE = 5

    fun evaluate(
        offer: RideOffer,
        analysis: RideAnalysis,
        history: List<RideRecord>,
        now: Long = System.currentTimeMillis()
    ): RideOfferAdvice {
        if (analysis.verdict == Verdict.INCOMPLETE || offer.pickupKm == null || offer.tripKm == null) {
            val missing = buildList {
                if (offer.pickupKm == null) add("distanța până la preluare")
                if (offer.tripKm == null) add("distanța cursei")
                if (offer.durationMinutes == null) add("durata estimată")
            }
            val reason = when {
                missing.isNotEmpty() -> "Lipsesc: " + missing.joinToString(", ") + "."
                !analysis.netLei.isFinite() -> "Rezultatul financiar nu poate fi calculat."
                else -> "Datele cursei sunt citite, dar configurarea costurilor fixe este incompletă. Completează kilometrii estimați pe săptămână sau elimină costurile fixe nefolosite din setări."
            }
            return RideOfferAdvice(
                "Analiză incompletă",
                "Nu lua o decizie doar pe baza acestei estimări. " + reason,
                if (missing.isNotEmpty())
                    "Așteaptă completarea datelor; valorile lipsă nu sunt estimate artificial."
                else
                    "Verifică setările pentru chirie, contract și comision de flotă."
            )
        }

        val cutoff = now - LOOKBACK_DAYS * 24L * 60L * 60L * 1000L
        val accepted = history.filter {
            it.createdAt in cutoff..now &&
                it.decisionStatus.equals("ACCEPTATĂ", ignoreCase = true) &&
                it.totalKm > 0.0 && it.netLei.isFinite() && it.netLeiPerKm.isFinite() &&
                it.verdict != Verdict.INCOMPLETE.name
        }
        val personalAverage = if (accepted.size >= MIN_PERSONAL_SAMPLE) {
            val km = accepted.sumOf { it.totalKm }
            if (km > 0.0) accepted.sumOf { it.netLei } / km else null
        } else null

        val base = when (analysis.verdict) {
            Verdict.EXCELLENT -> RideOfferAdvice(
                "Randament estimat foarte bun",
                "Oferta depășește pragul de profitabilitate configurat. Verifică și timpul real de preluare.",
                "Estimare: " + format(analysis.netLeiPerKm) + " lei/km net"
            )
            Verdict.ACCEPTABLE -> RideOfferAdvice(
                "Randament estimat acceptabil",
                "Oferta se încadrează în pragul minim configurat. Compar-o și cu timpul de așteptare și traficul.",
                "Estimare: " + format(analysis.netLeiPerKm) + " lei/km net"
            )
            Verdict.REJECT -> RideOfferAdvice(
                "Randament estimat sub prag",
                "Oferta este sub pragul minim de profitabilitate configurat. Decizia îți aparține.",
                "Estimare: " + format(analysis.netLeiPerKm) + " lei/km net"
            )
            Verdict.INCOMPLETE -> error("Handled above")
        }

        if (personalAverage == null) {
            return base.copy(
                explanation = base.explanation + " RidePulse încă nu are suficiente curse acceptate pentru comparația personală.",
                evidence = base.evidence + " • Istoric personal: " + accepted.size + "/" + MIN_PERSONAL_SAMPLE + " curse"
            )
        }

        val delta = analysis.netLeiPerKm - personalAverage
        val comparison = when {
            delta >= 0.15 -> "Peste media ta recentă"
            delta <= -0.15 -> "Sub media ta recentă"
            else -> "Aproape de media ta recentă"
        }
        return base.copy(
            headline = comparison,
            explanation = base.explanation,
            evidence = base.evidence + " • Media ta: " + format(personalAverage) +
                " lei/km din " + accepted.size + " curse acceptate"
        )
    }

    private fun format(value: Double): String = String.format(Locale("ro", "RO"), "%.2f", value)
}

package ro.boltprofit.assistant.radar

import java.util.Calendar
import java.util.Locale
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

data class HotspotSample(val latitude: Double, val longitude: Double, val timestamp: Long, val valueLeiPerKm: Double)

data class HotspotInsight(
    val weekday: Int,
    val hour: Int,
    val centerLat: Double,
    val centerLon: Double,
    val averageLeiPerKm: Double,
    val sampleCount: Int,
    val dataCoveragePercent: Int = 0,
    val lastObservedAt: Long = 0L
)

data class HotspotRecommendation(
    val insight: HotspotInsight,
    val distanceKm: Double,
    val explanation: String
)

/**
 * Learns where the driver's accepted trips historically produced better net/km.
 * Samples are collected along paid-trip GPS segments, so this is route profitability,
 * not a claim about live demand or guaranteed future requests.
 */
object HotspotEngine {
    private const val LOOKBACK_DAYS = 28
    private const val MIN_GROUP_SAMPLE = 3
    private const val RECENCY_HALF_LIFE_DAYS = 14.0

    fun compute(samples: List<HotspotSample>, now: Long = System.currentTimeMillis()): List<HotspotInsight> {
        val cutoff = now - LOOKBACK_DAYS * 24L * 60L * 60L * 1000L
        return samples.filter {
            it.timestamp in cutoff..now &&
                it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 &&
                it.valueLeiPerKm.isFinite() && it.valueLeiPerKm > 0.0
        }.groupBy { sample ->
            val cal = Calendar.getInstance().apply { timeInMillis = sample.timestamp }
            val latCell = floor(sample.latitude / 0.005).toInt()
            val lonCell = floor(sample.longitude / 0.005).toInt()
            Triple(latCell * 100000 + lonCell, cal.get(Calendar.DAY_OF_WEEK), cal.get(Calendar.HOUR_OF_DAY))
        }.mapNotNull { (key, values) ->
            if (values.size < MIN_GROUP_SAMPLE) return@mapNotNull null
            val weighted = values.sumOf { sample ->
                val ageDays = ((now - sample.timestamp).coerceAtLeast(0L)).toDouble() / 86_400_000.0
                val weight = exp(-kotlin.math.ln(2.0) * ageDays / RECENCY_HALF_LIFE_DAYS)
                sample.valueLeiPerKm * weight
            }
            val weights = values.sumOf { sample ->
                val ageDays = ((now - sample.timestamp).coerceAtLeast(0L)).toDouble() / 86_400_000.0
                exp(-kotlin.math.ln(2.0) * ageDays / RECENCY_HALF_LIFE_DAYS)
            }
            val confidence = ((values.size.toDouble() / (values.size + 5.0)) * 100.0)
                .toInt().coerceIn(1, 95)
            HotspotInsight(
                weekday = key.second,
                hour = key.third,
                centerLat = values.map { it.latitude }.average(),
                centerLon = values.map { it.longitude }.average(),
                averageLeiPerKm = weighted / weights,
                sampleCount = values.size,
                dataCoveragePercent = confidence,
                lastObservedAt = values.maxOf { it.timestamp }
            )
        }.sortedWith(compareByDescending<HotspotInsight> {
            it.averageLeiPerKm * it.dataCoveragePercent / 100.0
        }.thenByDescending { it.sampleCount })
    }

    fun recommendNearby(
        samples: List<HotspotSample>,
        currentLatitude: Double,
        currentLongitude: Double,
        now: Long = System.currentTimeMillis(),
        maxDistanceKm: Double = 8.0
    ): HotspotRecommendation? {
        if (!currentLatitude.isFinite() || !currentLongitude.isFinite()) return null
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val weekday = calendar.get(Calendar.DAY_OF_WEEK)
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        return compute(samples, now)
            .filter { it.weekday == weekday && kotlin.math.abs(it.hour - hour) <= 1 }
            .map { insight ->
                val distance = distanceKm(currentLatitude, currentLongitude, insight.centerLat, insight.centerLon)
                HotspotRecommendation(
                    insight = insight,
                    distanceKm = distance,
                    explanation = "Randament observat pe cursele tale în acest interval; nu reprezintă o prognoză de cerere."
                )
            }
            .filter { it.distanceKm <= maxDistanceKm }
            .minByOrNull {
                it.distanceKm / (1.0 + it.insight.averageLeiPerKm * it.insight.dataCoveragePercent / 100.0)
            }
    }

    fun label(insight: HotspotInsight): String {
        val day = when (insight.weekday) {
            Calendar.MONDAY -> "Luni"; Calendar.TUESDAY -> "Marți"; Calendar.WEDNESDAY -> "Miercuri"
            Calendar.THURSDAY -> "Joi"; Calendar.FRIDAY -> "Vineri"; Calendar.SATURDAY -> "Sâmbătă"; else -> "Duminică"
        }
        return String.format(
            Locale("ro", "RO"),
            "%s %02d:00–%02d:00 • %.2f lei/km • %d observații • %d%% acoperire date",
            day, insight.hour, (insight.hour + 1) % 24, insight.averageLeiPerKm,
            insight.sampleCount, insight.dataCoveragePercent
        )
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return earthRadiusKm * 2.0 * kotlin.math.atan2(sqrt(a), sqrt(1.0 - a))
    }
}

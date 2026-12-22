package ro.boltprofit.assistant.radar

import java.util.Calendar
import java.util.Locale
import kotlin.math.floor

data class HotspotSample(val latitude: Double, val longitude: Double, val timestamp: Long, val valueLeiPerKm: Double)
data class HotspotInsight(val weekday: Int, val hour: Int, val centerLat: Double, val centerLon: Double, val averageLeiPerKm: Double, val sampleCount: Int)

object HotspotEngine {
    fun compute(samples: List<HotspotSample>, now: Long = System.currentTimeMillis()): List<HotspotInsight> {
        val cutoff = now - 28L * 24L * 60L * 60L * 1000L
        return samples.filter { it.timestamp >= cutoff && it.valueLeiPerKm.isFinite() && it.valueLeiPerKm > 0.0 }
            .groupBy { sample ->
                val cal = Calendar.getInstance().apply { timeInMillis = sample.timestamp }
                val latCell = floor(sample.latitude / 0.005).toInt()
                val lonCell = floor(sample.longitude / 0.005).toInt()
                Triple(latCell * 100000 + lonCell, cal.get(Calendar.DAY_OF_WEEK), cal.get(Calendar.HOUR_OF_DAY))
            }.mapNotNull { (key, values) ->
                if (values.size < 3) return@mapNotNull null
                HotspotInsight(key.second, key.third, values.map { it.latitude }.average(), values.map { it.longitude }.average(),
                    values.map { it.valueLeiPerKm }.average(), values.size)
            }.sortedByDescending { it.averageLeiPerKm }
    }

    fun label(insight: HotspotInsight): String {
        val day = when (insight.weekday) {
            Calendar.MONDAY -> "Luni"; Calendar.TUESDAY -> "Marți"; Calendar.WEDNESDAY -> "Miercuri"
            Calendar.THURSDAY -> "Joi"; Calendar.FRIDAY -> "Vineri"; Calendar.SATURDAY -> "Sâmbătă"; else -> "Duminică"
        }
        return String.format(Locale("ro", "RO"), "%s %02d:00–%02d:00 • %.2f lei/km • %d eșantioane",
            day, insight.hour, (insight.hour + 1) % 24, insight.averageLeiPerKm, insight.sampleCount)
    }
}

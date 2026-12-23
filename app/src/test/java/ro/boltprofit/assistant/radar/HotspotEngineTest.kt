package ro.boltprofit.assistant.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HotspotEngineTest {
    @Test
    fun buildsHotspotOnlyAfterMinimumSamples() {
        val samples = listOf(
            HotspotSample(44.4350, 26.1020, NOW, 3.2),
            HotspotSample(44.4352, 26.1021, NOW - 60_000L, 3.4),
            HotspotSample(44.4351, 26.1022, NOW - 120_000L, 3.1)
        )

        val insights = HotspotEngine.compute(samples, NOW)

        assertEquals(1, insights.size)
        assertEquals(3, insights.first().sampleCount)
        assertTrue(insights.first().averageLeiPerKm > 3.0)
        assertTrue(insights.first().dataCoveragePercent > 0)
    }

    @Test
    fun ignoresStaleAndInvalidSamples() {
        val samples = listOf(
            HotspotSample(44.4350, 26.1020, NOW - 40L * DAY, 3.2),
            HotspotSample(91.0, 26.1020, NOW, 3.4),
            HotspotSample(44.4351, 26.1022, NOW, Double.NaN)
        )

        assertTrue(HotspotEngine.compute(samples, NOW).isEmpty())
    }

    @Test
    fun nearbyRecommendationIsLimitedByDistanceAndCurrentTimeWindow() {
        val samples = listOf(
            HotspotSample(44.4350, 26.1020, NOW, 3.2),
            HotspotSample(44.4352, 26.1021, NOW - 60_000L, 3.4),
            HotspotSample(44.4351, 26.1022, NOW - 120_000L, 3.1)
        )

        val nearby = HotspotEngine.recommendNearby(samples, 44.4360, 26.1030, NOW, 2.0)
        val farAway = HotspotEngine.recommendNearby(samples, 45.0, 27.0, NOW, 2.0)

        assertNotNull(nearby)
        assertNull(farAway)
    }

    private companion object {
        const val NOW = 1_800_001_800_000L
        const val DAY = 24L * 60L * 60L * 1000L
    }
}

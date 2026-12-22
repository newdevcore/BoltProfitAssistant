package ro.boltprofit.assistant.state

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ro.boltprofit.assistant.widget.RidePulseWidgetProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RidePulsePhase { OFF_SHIFT, IDLE_MULTI_APP, PICKUP_EN_ROUTE, ON_TRIP_PAID, DEADHEAD_RETURN, PRIVACY_LOCKED }

data class RidePulseSnapshot(
    val phase: RidePulsePhase = RidePulsePhase.OFF_SHIFT,
    val activeProvider: String? = null,
    val needsOfflineProvider: String? = null,
    val paidKmToday: Double = 0.0,
    val deadheadKmToday: Double = 0.0,
    val grossEarningsLei: Double = 0.0,
    val fuelCostLei: Double = 0.0,
    val incidentRecording: Boolean = false,
    val activeNetLeiPerKm: Double = 0.0
) {
    val netBeforeTaxLei: Double get() = grossEarningsLei - fuelCostLei
}

object RidePulseState {
    private val mutable = MutableStateFlow(RidePulseSnapshot())
    val snapshot: StateFlow<RidePulseSnapshot> = mutable.asStateFlow()
    @Volatile private var appContext: Context? = null
    @Volatile private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences("ridepulse_daily_stats", Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val sameDay = prefs.getString("day", null) == today
        val current = if (sameDay) {
            mutable.value.copy(
                paidKmToday = prefs.getString("paid_km", "0")?.toDoubleOrNull() ?: 0.0,
                deadheadKmToday = prefs.getString("deadhead_km", "0")?.toDoubleOrNull() ?: 0.0,
                grossEarningsLei = prefs.getString("gross_lei", "0")?.toDoubleOrNull() ?: 0.0,
                fuelCostLei = prefs.getString("fuel_lei", "0")?.toDoubleOrNull() ?: 0.0
            )
        } else {
            RidePulseSnapshot()
        }
        mutable.value = current
        prefs.edit().putString("day", today).apply()
        initialized = true
        refreshWidget()
    }

    private fun publish(next: RidePulseSnapshot) {
        mutable.value = next
        appContext?.let { context ->
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            context.getSharedPreferences("ridepulse_daily_stats", Context.MODE_PRIVATE).edit()
                .putString("day", today)
                .putString("paid_km", next.paidKmToday.toString())
                .putString("deadhead_km", next.deadheadKmToday.toString())
                .putString("gross_lei", next.grossEarningsLei.toString())
                .putString("fuel_lei", next.fuelCostLei.toString())
                .apply()
        }
        refreshWidget()
    }

    private fun refreshWidget() {
        appContext?.let { context ->
            try { RidePulseWidgetProvider.updateAll(context) } catch (_: Exception) { }
        }
    }

    fun setPhase(phase: RidePulsePhase, provider: String? = mutable.value.activeProvider) {
        publish(mutable.value.copy(
            phase = phase,
            activeProvider = provider,
            needsOfflineProvider = if (phase == RidePulsePhase.OFF_SHIFT) null else mutable.value.needsOfflineProvider,
            activeNetLeiPerKm = if (phase == RidePulsePhase.ON_TRIP_PAID) mutable.value.activeNetLeiPerKm else 0.0
        ))
    }

    fun setPlatformOnline(provider: String) {
        publish(mutable.value.copy(
            phase = RidePulsePhase.IDLE_MULTI_APP,
            activeProvider = provider,
            needsOfflineProvider = if (provider == "UBER") "BOLT" else "UBER",
            activeNetLeiPerKm = 0.0
        ))
    }

    fun setPlatformOffline(provider: String) {
        val current = mutable.value
        if (current.activeProvider == null || current.activeProvider == provider) {
            publish(current.copy(
                phase = RidePulsePhase.OFF_SHIFT,
                activeProvider = null,
                needsOfflineProvider = null,
                activeNetLeiPerKm = 0.0
            ))
        }
    }

    fun tripAccepted(provider: String, netLeiPerKm: Double? = null) {
        val other = if (provider == "UBER") "BOLT" else "UBER"
        publish(mutable.value.copy(
            phase = RidePulsePhase.PICKUP_EN_ROUTE,
            activeProvider = provider,
            needsOfflineProvider = other,
            activeNetLeiPerKm = netLeiPerKm?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        ))
    }

    fun addDistance(paidKm: Double, deadheadKm: Double) {
        if (paidKm < 0 || deadheadKm < 0) return
        publish(mutable.value.copy(
            paidKmToday = mutable.value.paidKmToday + paidKm,
            deadheadKmToday = mutable.value.deadheadKmToday + deadheadKm
        ))
    }

    fun addEarnings(amount: Double) {
        if (amount >= 0 && amount.isFinite()) publish(mutable.value.copy(grossEarningsLei = mutable.value.grossEarningsLei + amount))
    }

    fun addFuelCost(amount: Double) {
        if (amount >= 0 && amount.isFinite()) publish(mutable.value.copy(fuelCostLei = mutable.value.fuelCostLei + amount))
    }

    fun setFuelCost(amount: Double) {
        if (amount >= 0 && amount.isFinite()) publish(mutable.value.copy(fuelCostLei = amount))
    }

    fun setIncidentRecording(value: Boolean) {
        publish(mutable.value.copy(incidentRecording = value))
    }

    fun clearOfflineReminder() {
        publish(mutable.value.copy(needsOfflineProvider = null))
    }
}

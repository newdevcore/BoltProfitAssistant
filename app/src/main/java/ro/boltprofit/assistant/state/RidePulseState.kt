package ro.boltprofit.assistant.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RidePulsePhase { OFF_SHIFT, IDLE_MULTI_APP, PICKUP_EN_ROUTE, ON_TRIP_PAID, DEADHEAD_RETURN, PRIVACY_LOCKED }

data class RidePulseSnapshot(
    val phase: RidePulsePhase = RidePulsePhase.OFF_SHIFT,
    val activeProvider: String? = null,
    val needsOfflineProvider: String? = null,
    val paidKmToday: Double = 0.0,
    val deadheadKmToday: Double = 0.0,
    val grossEarningsLei: Double = 0.0,
    val fuelCostLei: Double = 0.0,
    val incidentRecording: Boolean = false
) {
    val netBeforeTaxLei: Double get() = grossEarningsLei - fuelCostLei
}

object RidePulseState {
    private val mutable = MutableStateFlow(RidePulseSnapshot())
    val snapshot: StateFlow<RidePulseSnapshot> = mutable.asStateFlow()
    fun setPhase(phase: RidePulsePhase, provider: String? = mutable.value.activeProvider) {
        mutable.value = mutable.value.copy(phase = phase, activeProvider = provider)
    }
    fun tripAccepted(provider: String) {
        val other = if (provider == "UBER") "BOLT" else "UBER"
        mutable.value = mutable.value.copy(phase = RidePulsePhase.PICKUP_EN_ROUTE, activeProvider = provider, needsOfflineProvider = other)
    }
    fun addDistance(paidKm: Double, deadheadKm: Double) {
        if (paidKm < 0 || deadheadKm < 0) return
        mutable.value = mutable.value.copy(paidKmToday = mutable.value.paidKmToday + paidKm, deadheadKmToday = mutable.value.deadheadKmToday + deadheadKm)
    }
    fun addEarnings(amount: Double) { if (amount >= 0) mutable.value = mutable.value.copy(grossEarningsLei = mutable.value.grossEarningsLei + amount) }
    fun setFuelCost(amount: Double) { if (amount >= 0) mutable.value = mutable.value.copy(fuelCostLei = amount) }
    fun setIncidentRecording(value: Boolean) { mutable.value = mutable.value.copy(incidentRecording = value) }
    fun clearOfflineReminder() { mutable.value = mutable.value.copy(needsOfflineProvider = null) }
}

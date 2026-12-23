package ro.boltprofit.assistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import ro.boltprofit.assistant.state.RidePulsePhase
import ro.boltprofit.assistant.state.RidePulseState
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.HotspotSampleEntity
import ro.boltprofit.assistant.data.HotspotWaitSampleEntity

class LocationTelemetryService : Service() {
    private lateinit var fused: com.google.android.gms.location.FusedLocationProviderClient
    private var previous: Location? = null
    private var lastHotspotSampleAt = 0L
    private var lastWaitSampleAt = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::processLocation)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        RidePulseState.initialize(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("ridepulse_tracking", "RidePulse GPS", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            fused.removeLocationUpdates(callback)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!hasLocationPermission()) { stopSelf(); return START_NOT_STICKY }
        startForeground(501, NotificationCompat.Builder(this, "ridepulse_tracking")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("RidePulse")
            .setContentText("Monitorizare GPS activă • KM plătiți și în gol")
            .setOngoing(true).build())
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
            .setMinUpdateDistanceMeters(15f).setMaxUpdateDelayMillis(10000L).build()
        try { fused.requestLocationUpdates(request, callback, mainLooper) }
        catch (_: SecurityException) { stopSelf() }
        return START_STICKY
    }

    private fun processLocation(location: Location) {
        val old = previous
        previous = location
        if (old == null) return
        val distanceKm = old.distanceTo(location).toDouble() / 1000.0
        val elapsed = location.time - old.time
        if (distanceKm <= 0.001 || distanceKm > 0.25 || elapsed <= 0 || elapsed > 60000) return
        if (location.accuracy > 35f || old.accuracy > 35f) return
        val phase = RidePulseState.snapshot.value.phase
        val prefs = getSharedPreferences(BoltAccessibilityService.PREFS, MODE_PRIVATE)
        val consumption = prefs.getString("consumption", "7.0")?.toDoubleOrNull() ?: 7.0
        val fuelPrice = prefs.getString("fuel", "7.50")?.toDoubleOrNull() ?: 7.5
        val fuelCost = distanceKm * consumption.coerceAtLeast(0.0) / 100.0 * fuelPrice.coerceAtLeast(0.0)
        when (phase) {
            RidePulsePhase.ON_TRIP_PAID -> {
                RidePulseState.addFuelCost(fuelCost)
                RidePulseState.addDistance(distanceKm, 0.0)
                val now = location.time
                val estimatedNetPerKm = RidePulseState.snapshot.value.activeNetLeiPerKm
                if (estimatedNetPerKm > 0.0 && now - lastHotspotSampleAt >= 60_000L) {
                    lastHotspotSampleAt = now
                    scope.launch {
                        try {
                            AppDatabase.get(this@LocationTelemetryService).rideDao().insertHotspotSample(
                                HotspotSampleEntity(
                                    latitude = location.latitude,
                                    longitude = location.longitude,
                                    timestamp = now,
                                    valueLeiPerKm = estimatedNetPerKm
                                )
                            )
                        } catch (error: Exception) {
                            Log.w("RidePulseGPS", "Could not persist hotspot sample", error)
                        }
                    }
                }
            }
            RidePulsePhase.IDLE_MULTI_APP -> {
                RidePulseState.addFuelCost(fuelCost)
                RidePulseState.addDistance(0.0, distanceKm)
                val now = location.time
                val speed = if (location.hasSpeed()) location.speed.toDouble() else distanceKm * 1000.0 / (elapsed / 1000.0)
                // Record only slow/stationary availability observations, not ordinary transit.
                if (speed <= 2.5 && now - lastWaitSampleAt >= 5 * 60_000L) {
                    lastWaitSampleAt = now
                    scope.launch {
                        try {
                            AppDatabase.get(this@LocationTelemetryService).rideDao().insertHotspotWaitSample(
                                HotspotWaitSampleEntity(
                                    latitude = location.latitude,
                                    longitude = location.longitude,
                                    timestamp = now
                                )
                            )
                        } catch (error: Exception) {
                            Log.w("RidePulseGPS", "Could not persist waiting-zone sample", error)
                        }
                    }
                }
            }
            RidePulsePhase.PICKUP_EN_ROUTE, RidePulsePhase.DEADHEAD_RETURN -> {
                RidePulseState.addFuelCost(fuelCost)
                RidePulseState.addDistance(0.0, distanceKm)
            }
            else -> Unit
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        scope.cancel()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "ro.boltprofit.assistant.action.STOP_LOCATION_TELEMETRY"
    }
}

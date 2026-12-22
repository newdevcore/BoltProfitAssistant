package ro.boltprofit.assistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import ro.boltprofit.assistant.state.RidePulsePhase
import ro.boltprofit.assistant.state.RidePulseState

class LocationTelemetryService : Service() {
    private lateinit var fused: com.google.android.gms.location.FusedLocationProviderClient
    private var previous: Location? = null
    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::processLocation)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("ridepulse_tracking", "RidePulse GPS", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasLocationPermission()) { stopSelf(); return START_NOT_STICKY }
        startForeground(501, NotificationCompat.Builder(this, "ridepulse_tracking")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("RidePulse Launcher")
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
        when (RidePulseState.snapshot.value.phase) {
            RidePulsePhase.ON_TRIP_PAID -> RidePulseState.addDistance(distanceKm, 0.0)
            RidePulsePhase.IDLE_MULTI_APP, RidePulsePhase.PICKUP_EN_ROUTE, RidePulsePhase.DEADHEAD_RETURN ->
                RidePulseState.addDistance(0.0, distanceKm)
            else -> Unit
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() { fused.removeLocationUpdates(callback); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}

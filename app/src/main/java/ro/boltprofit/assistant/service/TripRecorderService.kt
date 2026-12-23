package ro.boltprofit.assistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.TripRoutePointEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Consent-gated trip recorder.
 * The service is armed from a visible activity after the driver confirms passenger consent.
 * Audio starts only after GPS confirms arrival at the OCR-derived pickup point.
 */
class TripRecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao by lazy { AppDatabase.get(this).rideDao() }
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var sessionId = -1L
    private var pickupAddress: String? = null
    private var destinationAddress: String? = null
    private var pickup: Location? = null
    private var destination: Location? = null
    private var recorder: MediaRecorder? = null
    private var audioFile: File? = null
    private var lastSavedPointAt = 0L
    private var pickupHits = 0
    private var destinationHits = 0
    private var recordingStartedAt = 0L
    private var isRecording = false
    private var finished = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach(::onLocation)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishRecording("STOPPED_MANUALLY", "Înregistrare oprită manual.")
                return START_NOT_STICKY
            }
            ACTION_ARM -> {
                sessionId = intent.getLongExtra(EXTRA_SESSION_ID, -1L)
                pickupAddress = intent.getStringExtra(EXTRA_PICKUP_ADDRESS)
                destinationAddress = intent.getStringExtra(EXTRA_DESTINATION_ADDRESS)
                if (sessionId <= 0L || !hasRequiredPermissions()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForeground(NOTIFICATION_ID, buildNotification("Aștept sosirea la punctul de preluare. Audio nu este încă pornit."))
                resolveAddressesAndTrack()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun resolveAddressesAndTrack() {
        scope.launch {
            val pickupPoint = geocode(pickupAddress)
            val destinationPoint = geocode(destinationAddress)
            pickup = pickupPoint
            destination = destinationPoint
            dao.setTripCoordinates(
                sessionId,
                pickupPoint?.latitude,
                pickupPoint?.longitude,
                destinationPoint?.latitude,
                destinationPoint?.longitude
            )
            if (pickupPoint == null) {
                finished = true
                dao.finishTripRecording(sessionId, "NEEDS_PICKUP_COORDINATES", System.currentTimeMillis(), null,
                    "Nu am putut identifica adresa de preluare din textul OCR.")
                withContext(Dispatchers.Main) { stopSelf() }
                return@launch
            }
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
                .setMinUpdateDistanceMeters(5f)
                .setMaxUpdateDelayMillis(5000L)
                .build()
            withContext(Dispatchers.Main) {
                try {
                    fused.requestLocationUpdates(request, locationCallback, mainLooper)
                    updateNotification(
                        if (destinationPoint == null)
                            "Aștept preluarea. Destinația nu a putut fi localizată; oprirea va necesita confirmare manuală."
                        else "Aștept preluarea și urmăresc ruta GPS."
                    )
                } catch (_: SecurityException) {
                    scope.launch {
                        dao.finishTripRecording(sessionId, "PERMISSION_ERROR", System.currentTimeMillis(), null,
                            "Permisiunea GPS a fost revocată.")
                        stopSelf()
                    }
                }
            }
        }
    }

    private suspend fun geocode(query: String?): Location? = withContext(Dispatchers.IO) {
        if (query.isNullOrBlank() || !Geocoder.isPresent()) return@withContext null
        try {
            @Suppress("DEPRECATION")
            val result: List<Address>? = Geocoder(this@TripRecorderService, Locale("ro", "RO"))
                .getFromLocationName(query, 1)
            result?.firstOrNull()?.let { address ->
                if (address.hasLatitude() && address.hasLongitude()) {
                    Location("ridepulse-geocoder").apply {
                        latitude = address.latitude
                        longitude = address.longitude
                    }
                } else null
            }
        } catch (_: Exception) { null }
    }

    private fun onLocation(location: Location) {
        if (finished || location.accuracy > 30f) return
        val pickupPoint = pickup ?: return
        if (!isRecording) {
            val distance = location.distanceTo(pickupPoint)
            pickupHits = if (distance <= PICKUP_RADIUS_METERS) pickupHits + 1 else 0
            if (pickupHits >= REQUIRED_GEOFENCE_HITS) startAudioAtPickup(location)
            return
        }

        val now = location.time.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (now - lastSavedPointAt >= ROUTE_SAMPLE_INTERVAL_MS) {
            lastSavedPointAt = now
            scope.launch {
                dao.insertRoutePoint(
                    TripRoutePointEntity(
                        sessionId = sessionId,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = location.accuracy,
                        speedMetersPerSecond = if (location.hasSpeed()) location.speed else null,
                        capturedAt = now
                    )
                )
            }
        }

        val destinationPoint = destination
        if (destinationPoint != null && SystemClock.elapsedRealtime() - recordingStartedAt >= MIN_RECORDING_DURATION_MS) {
            destinationHits = if (location.distanceTo(destinationPoint) <= DESTINATION_RADIUS_METERS) destinationHits + 1 else 0
            if (destinationHits >= REQUIRED_GEOFENCE_HITS) finishRecording("COMPLETED", null)
        }
    }

    private fun startAudioAtPickup(location: Location) {
        if (isRecording || finished) return
        try {
            val directory = File(filesDir, "trip-recorder").apply { mkdirs() }
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            audioFile = File(directory, "trip-$sessionId-$timestamp.m4a")
            recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            recorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                setOutputFile(audioFile!!.absolutePath)
                prepare()
                start()
            }
            isRecording = true
            recordingStartedAt = SystemClock.elapsedRealtime()
            val now = System.currentTimeMillis()
            scope.launch {
                dao.markTripRecordingStarted(sessionId, "RECORDING", now, audioFile!!.absolutePath)
                dao.insertRoutePoint(
                    TripRoutePointEntity(
                        sessionId = sessionId,
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = location.accuracy,
                        speedMetersPerSecond = if (location.hasSpeed()) location.speed else null,
                        capturedAt = now
                    )
                )
            }
            updateNotification("Înregistrare audio și traseu GPS active • oprire automată la destinație.")
        } catch (error: Exception) {
            finishRecording("RECORDING_ERROR", error.message ?: "Nu am putut porni înregistrarea audio.")
        }
    }

    private fun finishRecording(status: String, reason: String?) {
        if (finished) return
        finished = true
        fused.removeLocationUpdates(locationCallback)
        try { recorder?.stop() } catch (_: Exception) { }
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
        recorder = null
        isRecording = false
        if (sessionId > 0L) {
            scope.launch {
                dao.finishTripRecording(
                    sessionId,
                    if (status == "COMPLETED") "AUDIO_SAVED_TRANSCRIPTION_PENDING" else status,
                    System.currentTimeMillis(),
                    audioFile?.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
                    reason
                )
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun buildNotification(message: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("RidePulse Trip Recorder")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Oprește",
                PendingIntent.getService(
                    this, 781, Intent(this, TripRecorderService::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun hasRequiredPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "RidePulse Trip Recorder", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(locationCallback)
        if (!finished && sessionId > 0L) {
            finished = true
            try { recorder?.stop() } catch (_: Exception) { }
            try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
            recorder = null
            isRecording = false
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    dao.finishTripRecording(
                        sessionId,
                        "INTERRUPTED",
                        System.currentTimeMillis(),
                        audioFile?.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
                        "Serviciul a fost oprit înainte de finalizarea cursei."
                    )
                } catch (_: Exception) { }
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_ARM = "ro.boltprofit.assistant.triprecorder.ARM"
        const val ACTION_STOP = "ro.boltprofit.assistant.triprecorder.STOP"
        const val EXTRA_SESSION_ID = "session_id"
        const val EXTRA_PICKUP_ADDRESS = "pickup_address"
        const val EXTRA_DESTINATION_ADDRESS = "destination_address"
        private const val CHANNEL_ID = "ridepulse_trip_recorder"
        private const val NOTIFICATION_ID = 590
        private const val PICKUP_RADIUS_METERS = 65f
        private const val DESTINATION_RADIUS_METERS = 90f
        private const val REQUIRED_GEOFENCE_HITS = 3
        private const val ROUTE_SAMPLE_INTERVAL_MS = 4000L
        private const val MIN_RECORDING_DURATION_MS = 120_000L
    }
}

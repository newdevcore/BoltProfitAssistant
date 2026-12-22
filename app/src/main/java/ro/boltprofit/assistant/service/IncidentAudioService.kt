package ro.boltprofit.assistant.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import ro.boltprofit.assistant.incident.IncidentVaultManager
import ro.boltprofit.assistant.state.RidePulseState
import java.io.File

/** Visible, user-started audio recording. Never records covertly or in a hidden buffer. */
class IncidentAudioService : Service() {
    private var recorder: MediaRecorder? = null
    private var output: File? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> startRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (recorder != null) return
        val channel = "ridepulse_incident"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Înregistrare incident", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(502, NotificationCompat.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("RidePulse • Înregistrare incident activă")
            .setContentText("Înregistrarea audio este vizibilă și poate fi oprită din notificare.")
            .setOngoing(true).build())
        try {
            val dir = IncidentVaultManager.createIncidentDirectory(this)
            output = File(dir, "incident-audio.m4a")
            recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            recorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96000)
                setAudioSamplingRate(44100)
                setOutputFile(output!!.absolutePath)
                prepare()
                start()
            }
            RidePulseState.setIncidentRecording(true)
        } catch (_: Exception) { stopRecording() }
    }

    private fun stopRecording() {
        try { recorder?.stop() } catch (_: Exception) { }
        try { recorder?.reset(); recorder?.release() } catch (_: Exception) { }
        recorder = null
        RidePulseState.setIncidentRecording(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { if (recorder != null) stopRecording(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val ACTION_START = "ro.boltprofit.assistant.action.START_INCIDENT_AUDIO"
        const val ACTION_STOP = "ro.boltprofit.assistant.action.STOP_INCIDENT_AUDIO"
    }
}

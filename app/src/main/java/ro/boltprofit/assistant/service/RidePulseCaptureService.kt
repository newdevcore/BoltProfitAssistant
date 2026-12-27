package ro.boltprofit.assistant.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import ro.boltprofit.assistant.core.BoltOfferParser
import ro.boltprofit.assistant.core.OcrEngine
import ro.boltprofit.assistant.core.UberOfferParser
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-consented screen capture dedicated to live driver offer detection.
 * Accessibility remains the semantic/decision channel; this service supplies OCR
 * frames even when the driver app is not the foreground application.
 */
class RidePulseCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var ocr: OcrEngine? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val processing = AtomicBoolean(false)
    private var lastFrameAt = 0L
    private val diagnostics by lazy { getSharedPreferences("ridepulse_diagnostics", Context.MODE_PRIVATE) }
    private fun diag(key: String, value: String) { diagnostics.edit().putString(key, value).putLong("updated_at", System.currentTimeMillis()).apply() }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { Log.w(TAG, "MediaProjection stopped by Android/user"); stopCapture() }
    }

    override fun onCreate() {
        super.onCreate()
        captureThread = HandlerThread("RidePulse-OCR-Capture").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)
        ocr = OcrEngine()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        if (projection != null) return START_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (resultCode != android.app.Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        Log.i(TAG, "Starting MediaProjection capture; resultCode=$resultCode")
        diag("capture_state", "PORNIRE")
        startForegroundCapture(resultCode, data)
        return START_NOT_STICKY
    }

    private fun startForegroundCapture(resultCode: Int, data: Intent) {
        val channelId = "ridepulse_offer_capture"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channelId, "Detectare oferte RidePulse", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("RidePulse • Detectare oferte activă")
            .setContentText("Captura ecran este activă pentru citirea ofertelor Bolt și Uber.")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else startForeground(NOTIFICATION_ID, notification)

        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            Log.i(TAG, "Display metrics ${width}x${height} density=${metrics.densityDpi}")
            diag("capture_state", "ACTIVĂ")
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader?.setOnImageAvailableListener({ source ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrameAt < FRAME_INTERVAL_MS || !processing.compareAndSet(false, true)) {
                    source.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
                if (image == null) {
                    processing.set(false)
                    return@setOnImageAvailableListener
                }
                lastFrameAt = now
                diag("last_frame_at", System.currentTimeMillis().toString())
                processImage(image)
            }, captureHandler)
            projection?.registerCallback(projectionCallback, captureHandler)
            display = projection?.createVirtualDisplay(
                "RidePulseOfferOCR",
                width,
                height,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader?.surface,
                null,
                captureHandler
            )
            Log.i(TAG, "VirtualDisplay created=${display != null}; OCR reader ready=${reader != null}")
            if (display == null || reader == null) diag("capture_error", "VirtualDisplay sau ImageReader nu a pornit")
        } catch (error: Exception) {
            Log.e(TAG, "Could not initialize MediaProjection capture", error)
            diag("capture_error", error.javaClass.simpleName + ": " + (error.message ?: "eroare necunoscută"))
            diag("capture_state", "EROARE")
            stopCapture()
        }
    }

    private fun processImage(image: Image) {
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddedWidth = image.width + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(buffer)
            val bitmap = if (paddedWidth == image.width) padded else
                Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
            image.close()
            ocr?.read(bitmap, { text ->
                bitmap.recycle()
                if (text.isNotBlank()) {
                    Log.d(TAG, "OCR frame completed; chars=${text.length}")
                    diag("last_ocr_at", System.currentTimeMillis().toString())
                    diag("last_ocr_chars", text.length.toString())
                    publishOfferText(text)
                } else {
                    Log.d(TAG, "OCR frame completed with no text")
                    diag("last_ocr_at", System.currentTimeMillis().toString())
                    diag("last_ocr_chars", "0")
                }
                processing.set(false)
            }, { error ->
                Log.e(TAG, "ML Kit OCR failed", error)
                diag("capture_error", "ML Kit: " + (error.message ?: error.javaClass.simpleName))
                bitmap.recycle()
                processing.set(false)
            })
        } catch (error: Exception) {
            Log.e(TAG, "Could not process captured frame", error)
            diag("capture_error", "Cadru: " + (error.message ?: error.javaClass.simpleName))
            try { image.close() } catch (_: Exception) { }
            processing.set(false)
        }
    }

    private fun publishOfferText(text: String) {
        // Send OCR frames only inside this app. The Accessibility service is the
        // single authority that validates direct-offer context and invokes the parser.
        // This avoids silently losing frames here before the receiver can diagnose them.
        Log.d(TAG, "Forwarding OCR frame to offer validator; chars=${text.length}")
        diag("last_forward_at", System.currentTimeMillis().toString())
        sendBroadcast(Intent(ACTION_OFFER_OCR).setPackage(packageName).apply {
            putExtra(EXTRA_PLATFORM, "AUTO")
            putExtra(EXTRA_OCR_TEXT, text.take(MAX_OCR_CHARS))
        })
    }

    private fun stopCapture() {
        diag("capture_state", "OPRITĂ")
        try { display?.release() } catch (_: Exception) { }
        display = null
        try { reader?.setOnImageAvailableListener(null, null); reader?.close() } catch (_: Exception) { }
        reader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        processing.set(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (projection != null || reader != null) stopCapture()
        ocr?.close()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "ro.boltprofit.assistant.action.START_OFFER_CAPTURE"
        const val ACTION_STOP = "ro.boltprofit.assistant.action.STOP_OFFER_CAPTURE"
        const val ACTION_OFFER_OCR = "ro.boltprofit.assistant.action.OFFER_OCR_RESULT"
        const val EXTRA_RESULT_CODE = "offer_capture_result_code"
        const val EXTRA_DATA = "offer_capture_result_data"
        const val EXTRA_PLATFORM = "offer_platform"
        private const val TAG = "RidePulseCapture"
        const val EXTRA_OCR_TEXT = "offer_ocr_text"
        private const val NOTIFICATION_ID = 504
        private const val FRAME_INTERVAL_MS = 650L
        private const val MAX_OCR_CHARS = 6000
    }
}

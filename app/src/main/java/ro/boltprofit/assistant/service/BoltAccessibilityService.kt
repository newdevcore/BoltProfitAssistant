package ro.boltprofit.assistant.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import ro.boltprofit.assistant.core.OcrEngine
import ro.boltprofit.assistant.core.BoltOfferParser
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.VehicleCosts
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.RideRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class BoltAccessibilityService : AccessibilityService() {
    private var lastFingerprint = ""
    private var lastScreenshotAt = 0L
    private val worker = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var ocr: OcrEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        ocr = OcrEngine()
        Log.i(TAG, "Accessibility service connected; target=$BOLT_PACKAGE")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != BOLT_PACKAGE) return
        val text = buildString { collectText(rootInActiveWindow, this) }
        val offer = if (text.isNotBlank()) BoltOfferParser.parse(text) else null
        if (offer != null) {
            handleOffer(offer, text)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastScreenshotAt >= SCREENSHOT_INTERVAL_MS) {
                lastScreenshotAt = now
                takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hardware = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace)
                        val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        hardware.close()
                        wrapped?.recycle()
                        if (bitmap == null) return
                        ocr.read(bitmap, { recognized ->
                            bitmap.recycle()
                            val parsed = BoltOfferParser.parse(recognized)
                            if (parsed != null) handleOffer(parsed, recognized)
                            else Log.d(TAG, "OCR found no complete offer: ${recognized.take(160)}")
                        }, {
                            bitmap.recycle()
                            Log.e(TAG, "OCR failed", it)
                        })
                    }
                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "Screenshot failed: $errorCode")
                    }
                })
            }
        }
    }

    private fun handleOffer(offer: ro.boltprofit.assistant.core.RideOffer, rawText: String) {
        val fingerprint = "${offer.fareLei}|${offer.pickupKm}|${offer.tripKm}|${offer.durationMinutes}"
        if (fingerprint == lastFingerprint) return
        lastFingerprint = fingerprint
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val costs = VehicleCosts(
            consumptionLitersPer100Km = prefs.getString("consumption", "7.0")!!.toDoubleOrNull() ?: 7.0,
            fuelPriceLeiPerLiter = prefs.getString("fuel", "7.50")!!.toDoubleOrNull() ?: 7.5,
            platformCommissionPercent = prefs.getString("commission", "0")!!.toDoubleOrNull() ?: 0.0,
            otherCostLeiPerKm = prefs.getString("other_cost", "0")!!.toDoubleOrNull() ?: 0.0,
            minimumLeiPerKm = prefs.getString("minimum", "2.0")!!.toDoubleOrNull() ?: 2.0,
            excellentLeiPerKm = prefs.getString("excellent", "3.0")!!.toDoubleOrNull() ?: 3.0
        )
        val analysis = RideCalculator.calculate(offer, costs)
        OfferOverlay.show(this, offer, rawText, costs)
        scope.launch {
            try {
                AppDatabase.get(this@BoltAccessibilityService).rideDao().insert(
                    RideRecord(
                        fareLei = offer.fareLei, pickupKm = offer.pickupKm, tripKm = offer.tripKm,
                        totalKm = analysis.totalKm, fuelCostLei = analysis.fuelCostLei,
                        commissionLei = analysis.commissionLei, netLei = analysis.netLei,
                        netLeiPerKm = analysis.netLeiPerKm, verdict = analysis.verdict.name,
                        rawOcrText = rawText.take(4000)
                    )
                )
            } catch (e: Exception) { Log.e(TAG, "Could not save ride", e) }
        }
        Log.i(TAG, "Offer handled: fare=${offer.fareLei}; km=${analysis.totalKm}; verdict=${analysis.verdict}")
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    override fun onInterrupt() = Unit
    override fun onDestroy() {
        if (::ocr.isInitialized) ocr.close()
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val BOLT_PACKAGE = "ee.mtakso.driver"
        const val PREFS = "bolt_profit_settings"
        private const val TAG = "BoltProfitAssistant"
        private const val SCREENSHOT_INTERVAL_MS = 1200L
    }
}
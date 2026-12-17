package ro.boltprofit.assistant.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent\nimport android.os.Handler\nimport android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import ro.boltprofit.assistant.core.OcrEngine
import ro.boltprofit.assistant.core.BoltOfferParser
import ro.boltprofit.assistant.core.UberOfferParser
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
    private var lastScreenshotAt = 0L\n    private var lastOfferSeenAt = 0L\n    private var lastOfferId: Long? = null\n    private var lastOfferPlatform: String? = null\n    private val mainHandler = Handler(Looper.getMainLooper())\n    private var offerExpiry: Runnable? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var ocr: OcrEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        ocr = OcrEngine()
        Log.i(TAG, "Accessibility service connected; targets=$SUPPORTED_PACKAGES")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (packageName !in SUPPORTED_PACKAGES) return
        val platform = if (packageName == UBER_PACKAGE) PLATFORM_UBER else PLATFORM_BOLT
        val text = buildString { collectText(rootInActiveWindow, this) }
        parseOffer(platform, text)?.let {
            handleOffer(platform, it, text)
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
                            val parsed = parseOffer(platform, recognized)
                            if (parsed != null) handleOffer(platform, parsed, recognized)
                            else Log.d(TAG, "$platform OCR found no complete offer: ${recognized.take(160)}")
                        }, {
                            bitmap.recycle()
                            Log.e(TAG, "$platform OCR failed", it)
                        })
                    }
                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "$platform screenshot failed: $errorCode")
                    }
                })
            }
        }
    }

    private fun parseOffer(platform: String, text: String) =
        if (platform == PLATFORM_UBER) UberOfferParser.parse(text) else BoltOfferParser.parse(text)

    private fun handleOffer(platform: String, offer: ro.boltprofit.assistant.core.RideOffer, rawText: String) {
        val fingerprint = "$platform|${offer.fareLei}|${offer.pickupKm}|${offer.tripKm}|${offer.durationMinutes}"
        if (fingerprint == lastFingerprint) return
        lastFingerprint = fingerprint
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val commissionKey = if (platform == PLATFORM_UBER) "commission_uber" else "commission_bolt"
        val legacyCommission = prefs.getString("commission", "0")!!.toDoubleOrNull() ?: 0.0
        val costs = VehicleCosts(
            consumptionLitersPer100Km = prefs.getString("consumption", "7.0")!!.toDoubleOrNull() ?: 7.0,
            fuelPriceLeiPerLiter = prefs.getString("fuel", "7.50")!!.toDoubleOrNull() ?: 7.5,
            platformCommissionPercent = prefs.getString(commissionKey, legacyCommission.toString())!!.toDoubleOrNull() ?: legacyCommission,
            commissionConfigured = platform != PLATFORM_UBER || prefs.getBoolean("commission_uber_configured", false),
            otherCostLeiPerKm = prefs.getString("other_cost", "0")!!.toDoubleOrNull() ?: 0.0,
            minimumLeiPerKm = prefs.getString("minimum", "2.0")!!.toDoubleOrNull() ?: 2.0,
            excellentLeiPerKm = prefs.getString("excellent", "3.0")!!.toDoubleOrNull() ?: 3.0
        )
        val analysis = RideCalculator.calculate(offer, costs)
        OfferOverlay.show(this, offer, rawText, costs, platform)
        scope.launch {
            try {
                AppDatabase.get(this@BoltAccessibilityService).rideDao().insert(
                    RideRecord(
                        fareLei = offer.fareLei, pickupKm = offer.pickupKm, tripKm = offer.tripKm,
                        totalKm = analysis.totalKm, fuelCostLei = analysis.fuelCostLei,
                        commissionLei = analysis.commissionLei, netLei = analysis.netLei,
                        netLeiPerKm = analysis.netLeiPerKm, verdict = analysis.verdict.name,
                        rawOcrText = rawText.take(4000), platform = platform
                    )
                )
            } catch (e: Exception) { Log.e(TAG, "Could not save $platform offer", e) }
        }
        Log.i(TAG, "$platform offer handled: fare=${offer.fareLei}; km=${analysis.totalKm}; verdict=${analysis.verdict}")
    }

    private fun resolveOfferDecision(platform: String, eventText: String, eventType: Int) {
        val normalized = eventText.lowercase(java.util.Locale.ROOT)
        if (lastOfferPlatform != platform || lastOfferId == null) return
        val clicked = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val rejected = clicked && listOf("refuz", "reject", "decline", "nu accept", "dismiss").any { normalized.contains(it) }
        val accepted = clicked && listOf("acceptă", "accepta", "accept", "confirmă", "confirma").any { normalized.contains(it) }
        val acceptedScreen = listOf("cursă în desfășurare", "cursa in desfasurare", "în drum spre pasager", "in drum spre pasager", "start trip", "trip started", "pasagerul", "navighează către").any { normalized.contains(it) }
        val expired = listOf("ofertă expirată", "oferta expirata", "request expired", "offer expired").any { normalized.contains(it) }
        when {
            rejected -> updateDecision(lastOfferId!!, "REFUZATĂ")
            accepted || acceptedScreen -> updateDecision(lastOfferId!!, "ACCEPTATĂ")
            expired -> updateDecision(lastOfferId!!, "NEACCEPTATĂ")
        }
    }

    private fun finalizePreviousOfferAsNotAccepted(newPlatform: String) {
        val previousId = lastOfferId ?: return
        if (lastOfferPlatform == newPlatform) updateDecision(previousId, "NEACCEPTATĂ")
        offerExpiry?.let { mainHandler.removeCallbacks(it) }
        lastOfferId = null
        lastOfferPlatform = null
    }

    private fun scheduleOfferExpiry(id: Long, platform: String) {
        offerExpiry?.let { mainHandler.removeCallbacks(it) }
        val task = Runnable {
            if (lastOfferId == id && lastOfferPlatform == platform) {
                updateDecision(id, "NECONFIRMATĂ")
                lastOfferId = null
                lastOfferPlatform = null
            }
        }
        offerExpiry = task
        mainHandler.postDelayed(task, OFFER_DECISION_TIMEOUT_MS)
    }

    private fun updateDecision(id: Long, status: String) {
        offerExpiry?.let { mainHandler.removeCallbacks(it) }
        offerExpiry = null
        scope.launch {
            try { AppDatabase.get(this@BoltAccessibilityService).rideDao().updateDecisionStatus(id, status) }
            catch (e: Exception) { Log.e(TAG, "Could not update offer decision", e) }
        }
        lastOfferId = null
        lastOfferPlatform = null
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    override fun onInterrupt() = Unit
    override fun onDestroy() {
        offerExpiry?.let { mainHandler.removeCallbacks(it) }\n        if (::ocr.isInitialized) ocr.close()
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val BOLT_PACKAGE = "ee.mtakso.driver"
        const val UBER_PACKAGE = "com.ubercab.driver"
        const val PLATFORM_BOLT = "BOLT"
        const val PLATFORM_UBER = "UBER"
        val SUPPORTED_PACKAGES = setOf(BOLT_PACKAGE, UBER_PACKAGE)
        const val PREFS = "bolt_profit_settings"
        private const val TAG = "BoltProfitAssistant"
        private const val SCREENSHOT_INTERVAL_MS = 1200L\n        private const val DUPLICATE_WINDOW_MS = 8000L\n        private const val OFFER_DECISION_TIMEOUT_MS = 60000L
    }
}

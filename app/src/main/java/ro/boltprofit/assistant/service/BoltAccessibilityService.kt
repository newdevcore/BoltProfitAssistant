package ro.boltprofit.assistant.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ro.boltprofit.assistant.core.BoltOfferParser
import ro.boltprofit.assistant.core.OcrEngine
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.RideOffer
import ro.boltprofit.assistant.core.UberOfferParser
import ro.boltprofit.assistant.core.VehicleCosts
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.RideRecord
import java.util.Locale
import java.util.concurrent.Executors

class BoltAccessibilityService : AccessibilityService() {
    // Cache normalized offer identities because accessibility and OCR can see the same card.
    private val recentOfferFingerprints = LinkedHashMap<String, Long>()
    private var lastScreenshotAt = 0L
    private var pendingOfferId: Long? = null
    private var pendingPlatform: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var decisionTimeout: Runnable? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var ocr: OcrEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        ocr = OcrEngine()
        Log.i(TAG, "Accessibility service connected; targets=$SUPPORTED_PACKAGES")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPackage = event?.packageName?.toString().orEmpty()
        val eventText = buildString {
            event?.text?.forEach { append(it).append(' ') }
            event?.contentDescription?.toString()?.let { append(it).append(' ') }
        }

        // Driver offer cards may be exposed through a floating/system window while
        // another app is foreground. Listen globally, but process only attributable offers.
        val windowsText = StringBuilder()
        var detectedPlatform: String? = platformForPackage(eventPackage)
        windows?.forEach { window ->
            val root = window.root ?: return@forEach
            val windowText = StringBuilder()
            collectText(root, windowText)
            windowsText.append(windowText).append('\n')
            if (detectedPlatform == null) {
                detectedPlatform = platformForPackage(root.packageName?.toString().orEmpty())
            }
            root.recycle()
        }
        if (windowsText.isEmpty()) collectText(rootInActiveWindow, windowsText)
        val combinedText = "$eventText\n$windowsText"
        // Do not require the Uber/Bolt package to be the foreground app. Some
        // offer cards are rendered in system/overlay windows, and package attribution
        // can be missing. First try accessible text, then OCR the display and infer
        // the platform from the offer itself.
        val platform = detectedPlatform ?: platformForOfferText(combinedText)
        if (platform != null) {
            resolveOfferDecision(platform, eventText, combinedText, event?.eventType ?: -1)
            parseOffer(platform, combinedText)?.let {
                handleOffer(platform, it, combinedText)
                return
            }
        } else {
            parseOfferWithDetection(combinedText)?.let { (inferredPlatform, offer) ->
                handleOffer(inferredPlatform, offer, combinedText)
                return
            }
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
                            val parsed = parseOfferWithDetection(recognized, platform)
                            if (parsed != null) {
                                handleOffer(parsed.first, parsed.second, recognized)
                            } else {
                                Log.d(TAG, "${platform ?: "UNKNOWN"} OCR found no complete offer: ${recognized.take(240)}")
                            }
                        }, {
                            bitmap.recycle()
                            Log.e(TAG, "${platform ?: "UNKNOWN"} screenshot OCR failed", it)
                        })
                    }
                    override fun onFailure(errorCode: Int) {
                        Log.w(TAG, "${platform ?: "UNKNOWN"} screenshot failed: $errorCode")
                    }
                })
            }
        }
    }

    private fun platformForPackage(packageName: String): String? = when (packageName) {
        UBER_PACKAGE -> PLATFORM_UBER
        BOLT_PACKAGE -> PLATFORM_BOLT
        else -> null
    }

    private fun platformForOfferText(text: String): String? {
        val value = text.lowercase(Locale.ROOT)
        return when {
            listOf("uberx", "uber comfort", "uber green", "uberx share", "uber driver").any(value::contains) -> PLATFORM_UBER
            listOf("bolt driver", "bolt comfort", "bolt electric", "bolt standard").any(value::contains) -> PLATFORM_BOLT
            else -> null
        }
    }

    private fun parseOffer(platform: String, text: String): RideOffer? =
        if (platform == PLATFORM_UBER) UberOfferParser.parse(text) else BoltOfferParser.parse(text)

    private fun parseOfferWithDetection(text: String, preferredPlatform: String? = null): Pair<String, RideOffer>? {
        if (preferredPlatform == PLATFORM_UBER) {
            UberOfferParser.parse(text)?.let { return PLATFORM_UBER to it }
            return null
        }
        if (preferredPlatform == PLATFORM_BOLT) {
            BoltOfferParser.parse(text)?.let { return PLATFORM_BOLT to it }
            return null
        }
        UberOfferParser.parse(text)?.let { return PLATFORM_UBER to it }
        BoltOfferParser.parse(text)?.let { return PLATFORM_BOLT to it }
        return null
    }

    private fun handleOffer(platform: String, offer: RideOffer, rawText: String) {
        val now = SystemClock.elapsedRealtime()
        fun normalizedAddress(value: String?): String =
            value.orEmpty().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
        val fingerprint = listOf(
            platform,
            String.format(Locale.US, "%.2f", offer.fareLei),
            offer.pickupKm?.let { String.format(Locale.US, "%.1f", it) } ?: "?",
            offer.tripKm?.let { String.format(Locale.US, "%.1f", it) } ?: "?",
            normalizedAddress(offer.pickupAddress),
            normalizedAddress(offer.destination),
            offer.serviceType,
            "exclusive=${offer.isExclusive}"
        ).joinToString("|")
        synchronized(recentOfferFingerprints) {
            val iterator = recentOfferFingerprints.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value > DUPLICATE_CACHE_TTL_MS) iterator.remove()
            }
            val previousAt = recentOfferFingerprints[fingerprint]
            if (previousAt != null && now - previousAt < DUPLICATE_WINDOW_MS) {
                Log.d(TAG, "Ignored duplicate $platform offer event")
                return
            }
            recentOfferFingerprints[fingerprint] = now
            while (recentOfferFingerprints.size > MAX_RECENT_FINGERPRINTS) {
                recentOfferFingerprints.remove(recentOfferFingerprints.keys.first())
            }
        }
        finalizePreviousOfferAsNotAccepted(platform)

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val commissionKey = if (platform == PLATFORM_UBER) "commission_uber" else "commission_bolt"
        val legacyCommission = prefs.getString("commission", "0")?.toDoubleOrNull() ?: 0.0
        val costs = VehicleCosts(
            consumptionLitersPer100Km = prefs.getString("consumption", "7.0")?.toDoubleOrNull() ?: 7.0,
            fuelPriceLeiPerLiter = prefs.getString("fuel", "7.50")?.toDoubleOrNull() ?: 7.5,
            // Uber offer cards in this format show earnings excluding Uber commission;
            // subtracting the configured commission again would understate net income.
            platformCommissionPercent = if (platform == PLATFORM_UBER) 0.0
                else prefs.getString(commissionKey, legacyCommission.toString())?.toDoubleOrNull() ?: legacyCommission,
            // Uber's displayed offer amount is already shown as earnings excluding Uber's
            // commission. Do not block or deduct a second Uber commission here.
            // Fixed weekly/monthly costs still require an expected weekly distance
            // so that their per-kilometre allocation is mathematically valid.
            commissionConfigured = (prefs.getString("expected_weekly_km", "")?.toDoubleOrNull()?.let { it > 0.0 } == true ||
                listOf("fleet_commission_weekly", "employment_weekly", "rent_weekly", "rent_monthly").all {
                    (prefs.getString(it, "0")?.toDoubleOrNull() ?: 0.0) == 0.0
                }),
            fleetCommissionWeeklyLei = prefs.getString("fleet_commission_weekly", "0")?.toDoubleOrNull() ?: 0.0,
            employmentContractWeeklyLei = prefs.getString("employment_weekly", "0")?.toDoubleOrNull() ?: 0.0,
            carRentWeeklyLei = prefs.getString("rent_weekly", "0")?.toDoubleOrNull() ?: 0.0,
            carRentMonthlyLei = prefs.getString("rent_monthly", "0")?.toDoubleOrNull() ?: 0.0,
            expectedWeeklyKm = prefs.getString("expected_weekly_km", "0")?.toDoubleOrNull() ?: 0.0,
            otherCostLeiPerKm = prefs.getString("other_cost", "0")?.toDoubleOrNull() ?: 0.0,
            minimumLeiPerKm = prefs.getString("minimum", "2.0")?.toDoubleOrNull() ?: 2.0,
            excellentLeiPerKm = prefs.getString("excellent", "3.0")?.toDoubleOrNull() ?: 3.0
        )
        val analysis = RideCalculator.calculate(offer, costs)
        OfferOverlay.show(this, offer, rawText, costs, platform)

        scope.launch {
            try {
                val id = AppDatabase.get(this@BoltAccessibilityService).rideDao().insert(
                    RideRecord(
                        fareLei = offer.fareLei,
                        pickupKm = offer.pickupKm,
                        tripKm = offer.tripKm,
                        totalKm = analysis.totalKm,
                        fuelCostLei = analysis.fuelCostLei,
                        commissionLei = analysis.commissionLei,
                        netLei = analysis.netLei,
                        netLeiPerKm = analysis.netLeiPerKm,
                        verdict = analysis.verdict.name,
                        rawOcrText = rawText.take(4000),
                        platform = platform,
                        decisionStatus = "ÎN AȘTEPTARE",
                        isExclusive = offer.isExclusive,
                        pickupAddress = offer.pickupAddress,
                        destinationAddress = offer.destination,
                        serviceType = offer.serviceType
                    )
                )
                mainHandler.post {
                    pendingOfferId = id
                    pendingPlatform = platform
                    scheduleDecisionTimeout(id, platform)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Could not save $platform offer", e)
            }
        }
        Log.i(TAG, "$platform offer recorded: fare=${offer.fareLei}; km=${analysis.totalKm}; verdict=${analysis.verdict}")
    }

    private fun resolveOfferDecision(platform: String, eventText: String, screenText: String, eventType: Int) {
        val id = pendingOfferId ?: return
        if (pendingPlatform != platform) return
        val event = eventText.lowercase(Locale.ROOT)
        val screen = screenText.lowercase(Locale.ROOT)
        val clicked = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val rejected = clicked && listOf("refuz", "reject", "decline", "nu accept", "dismiss").any(event::contains)
        val accepted = clicked && listOf("acceptă", "accepta", "accept", "confirmă", "confirma").any(event::contains)
        val acceptedScreen = listOf(
            "cursă în desfășurare", "cursa in desfasurare",
            "în drum spre pasager", "in drum spre pasager",
            "mergi la pasager", "start trip", "trip started",
            "navighează către pasager", "navigate to pickup"
        ).any(screen::contains)
        val expired = listOf("ofertă expirată", "oferta expirata", "request expired", "offer expired").any(screen::contains)
        when {
            rejected -> updateDecision(id, "REFUZATĂ")
            accepted || acceptedScreen -> updateDecision(id, "ACCEPTATĂ")
            expired -> updateDecision(id, "NEACCEPTATĂ")
        }
    }

    private fun finalizePreviousOfferAsNotAccepted(newPlatform: String) {
        val id = pendingOfferId ?: return
        if (pendingPlatform == newPlatform) updateDecision(id, "NEACCEPTATĂ")
    }

    private fun scheduleDecisionTimeout(id: Long, platform: String) {
        decisionTimeout?.let(mainHandler::removeCallbacks)
        val task = Runnable {
            if (pendingOfferId == id && pendingPlatform == platform) {
                updateDecision(id, "NECONFIRMATĂ")
            }
        }
        decisionTimeout = task
        mainHandler.postDelayed(task, OFFER_DECISION_TIMEOUT_MS)
    }

    private fun updateDecision(id: Long, status: String) {
        decisionTimeout?.let(mainHandler::removeCallbacks)
        decisionTimeout = null
        pendingOfferId = null
        pendingPlatform = null
        scope.launch {
            try {
                AppDatabase.get(this@BoltAccessibilityService).rideDao().updateDecisionStatus(id, status)
            } catch (e: Exception) {
                Log.e(TAG, "Could not update offer decision", e)
            }
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        decisionTimeout?.let(mainHandler::removeCallbacks)
        if (::ocr.isInitialized) ocr.close()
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
        private const val SCREENSHOT_INTERVAL_MS = 1200L
        private const val DUPLICATE_WINDOW_MS = 20000L
        private const val DUPLICATE_CACHE_TTL_MS = 120000L
        private const val MAX_RECENT_FINGERPRINTS = 100
        private const val OFFER_DECISION_TIMEOUT_MS = 60000L
    }
}

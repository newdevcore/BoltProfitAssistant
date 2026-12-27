package ro.boltprofit.assistant.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.core.content.ContextCompat
import ro.boltprofit.assistant.core.BoltOfferParser
import ro.boltprofit.assistant.core.OcrEngine
import ro.boltprofit.assistant.core.OcrFrameValidator
import ro.boltprofit.assistant.core.OfferSessionTracker
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.RideOfferAdvisor
import ro.boltprofit.assistant.core.RideOffer
import ro.boltprofit.assistant.core.UberOfferParser
import ro.boltprofit.assistant.core.VehicleCosts
import ro.boltprofit.assistant.state.RidePulseState
import ro.boltprofit.assistant.state.RidePulsePhase
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.RideRecord
import java.util.Locale
import java.util.concurrent.Executors

class BoltAccessibilityService : AccessibilityService() {
    // Each provider has an independent visual offer lifecycle. No fare-only time blacklist:
    // a new ride with the same price is allowed after the previous card disappears.
    private val boltOfferSessions = OfferSessionTracker()
    private val uberOfferSessions = OfferSessionTracker()
    private var overlayPlatform: String? = null

    private fun offerSessions(platform: String): OfferSessionTracker =
        if (platform == PLATFORM_UBER) uberOfferSessions else boltOfferSessions

    private var lastScreenshotAt = 0L
    private var pendingOfferId: Long? = null
    private var pendingPlatform: String? = null
    private var pendingOfferSessionId: Long? = null
    private var pendingFareLei: Double = 0.0
    private var pendingNetLeiPerKm: Double = 0.0
    private var pendingOffer: RideOffer? = null
    private var pendingCosts: VehicleCosts? = null
    private var pendingOfferAt: Long = 0L
    private val appPairReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val secondaryPackage = intent?.getStringExtra(EXTRA_SECONDARY_PACKAGE) ?: return
            mainHandler.postDelayed({
                val splitActionAvailable = getSystemActions().any {
                    it.id == AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
                }
                if (!splitActionAvailable) {
                    Toast.makeText(this@BoltAccessibilityService,
                        "Pixel nu a expus comanda automată de split-screen. Deschide Recents, ține apăsată aplicația secundară și selectează Split screen.",
                        Toast.LENGTH_LONG).show()
                    return@postDelayed
                }
                if (!performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)) {
                    Toast.makeText(this@BoltAccessibilityService,
                        "Android a refuzat split-screen. Selectează manual a doua aplicație din Recents.",
                        Toast.LENGTH_LONG).show()
                    return@postDelayed
                }
                // Recents is rendered asynchronously. Retry several times because Pixel
                // Quickstep may expose the task cards only after the split dock animation.
                attemptSelectSecondaryTask(secondaryPackage, 0)
            }, 350L)
        }
    }

    private fun attemptSelectSecondaryTask(packageName: String, attempt: Int) {
        mainHandler.postDelayed({
            if (selectTaskInRecents(packageName)) return@postDelayed
            if (attempt == 0 || attempt == 2) {
                performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            }
            if (attempt < 4) {
                attemptSelectSecondaryTask(packageName, attempt + 1)
            } else {
                Toast.makeText(this,
                    "Nu am putut selecta automat a doua aplicație. În ecranul Recents, atinge ${appLabel(packageName)} pentru a completa split-screen.",
                    Toast.LENGTH_LONG).show()
            }
        }, if (attempt == 0) 850L else 650L)
    }

    private fun appLabel(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) { packageName }

    private val incidentScreenshotReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { captureIncidentScreenshot() }
    }
    private val offerOcrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val requestedPlatform = intent?.getStringExtra(RidePulseCaptureService.EXTRA_PLATFORM) ?: return
            val text = intent.getStringExtra(RidePulseCaptureService.EXTRA_OCR_TEXT).orEmpty()
            if (text.isBlank()) return
            val detected = if (requestedPlatform == PLATFORM_BOLT || requestedPlatform == PLATFORM_UBER) {
                parseOffer(requestedPlatform, text)?.let { requestedPlatform to it }
            } else {
                parseOfferWithDetection(text)
            }
            val diagnostics = getSharedPreferences("ridepulse_diagnostics", MODE_PRIVATE)
            if (detected == null) {
                diagnostics.edit().putString("last_parser_result", "RESPINSĂ (" + text.length + " caractere)").putLong("updated_at", System.currentTimeMillis()).apply()
                Log.d(TAG, "MediaProjection OCR frame rejected by direct-offer parser; chars=" + text.length)
            } else {
                diagnostics.edit().putString("last_parser_result", "OFERTĂ " + detected.first + " • " + detected.second.fareLei + " lei").putLong("updated_at", System.currentTimeMillis()).apply()
                Log.i(TAG, "MediaProjection recognized " + detected.first + " offer; fare=" + detected.second.fareLei)
                queueOffer(detected.first, detected.second, text)
            }
        }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var decisionTimeout: Runnable? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var ocr: OcrEngine

    override fun onServiceConnected() {
        super.onServiceConnected()
        ocr = OcrEngine()
        RidePulseState.initialize(this)
        ContextCompat.registerReceiver(
            this,
            incidentScreenshotReceiver,
            android.content.IntentFilter(ACTION_CAPTURE_INCIDENT_SCREENSHOT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            appPairReceiver,
            IntentFilter(ACTION_START_APP_PAIR),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            offerOcrReceiver,
            IntentFilter(RidePulseCaptureService.ACTION_OFFER_OCR),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        Log.i(TAG, "Accessibility service connected; targets=$SUPPORTED_PACKAGES")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventPackage = event.packageName?.toString().orEmpty()
        val eventPlatform = platformForPackage(eventPackage)
        if (eventPlatform == null) {
            // Uber/Bolt may display a real driver-owned offer window above another app.
            // Keep OCR alive only while such a window is actually visible; do not infer
            // that the driver app is gone merely because the foreground package changed.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) {
                val visibleDriverWindows = findVisibleDriverWindows()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && visibleDriverWindows.isNotEmpty()) {
                    startDriverWindowPolling()
                    Log.d(TAG, "Driver-owned overlay visible above $eventPackage; continuing OCR")
                } else if (visibleDriverWindows.isEmpty()) {
                    handleDriverWindowsGone()
                }
            }
            return
        }

        // RideGo-style Accessibility collection: inspect event source, active root,
        // and every visible window belonging to the driver package.
        val eventMetaText = buildString {
            event.text?.forEach { append(it).append(' ') }
            event.contentDescription?.toString()?.let { append(it).append(' ') }
        }
        val textCandidates = ArrayList<String>(4)
        val eventSource = try { event.source } catch (_: Exception) { null }
        if (eventSource != null) {
            try {
                if (eventSource.packageName?.toString() == eventPackage) {
                    val text = StringBuilder()
                    collectRideGoTreeText(eventSource, text, 0, intArrayOf(0))
                    if (text.isNotBlank()) textCandidates.add(text.toString())
                }
            } catch (error: Exception) {
                Log.d(TAG, "Could not read event source tree", error)
            } finally { try { eventSource.recycle() } catch (_: Exception) { } }
        }

        val activeRoot = try { rootInActiveWindow } catch (_: Exception) { null }
        if (activeRoot != null) {
            try {
                if (activeRoot.packageName?.toString() == eventPackage) {
                    val text = StringBuilder()
                    collectRideGoTreeText(activeRoot, text, 0, intArrayOf(0))
                    if (text.isNotBlank()) textCandidates.add(text.toString())
                }
            } catch (error: Exception) {
                Log.d(TAG, "Could not read active driver window", error)
            } finally { try { activeRoot.recycle() } catch (_: Exception) { } }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                for (window in windows) {
                    val root = try { window.root } catch (_: Exception) { null } ?: continue
                    try {
                        if (root.packageName?.toString() == eventPackage && root.isVisibleToUser) {
                            val text = StringBuilder()
                            collectRideGoTreeText(root, text, 0, intArrayOf(0))
                            if (text.isNotBlank() && textCandidates.none { it == text.toString() }) {
                                textCandidates.add(text.toString())
                            }
                        }
                    } finally { try { root.recycle() } catch (_: Exception) { } }
                }
            } catch (error: Exception) {
                Log.d(TAG, "Could not enumerate driver windows", error)
            }
        }

        val combinedText = textCandidates.sortedByDescending { it.length }
            .joinToString("\\n").ifBlank { eventMetaText }
            .take(MAX_ACCESSIBILITY_TEXT_CHARS)
        val eventText = eventMetaText.ifBlank { combinedText }
        Log.d(TAG, "$"+"eventPlatform accessibility event=$"+"{event.eventType}; textChars=$"+"{combinedText.length}; windows=$"+"{textCandidates.size}")
        updateRidePhaseFromText(eventPlatform, combinedText)
        resolveOfferDecision(eventPlatform, eventText, combinedText, event.eventType)

        // Accessibility text is the fast path. Keep partial offers too; Uber and Bolt can
        // publish price, pickup and trip distance in separate view updates.
        parseOffer(eventPlatform, combinedText)?.let {
            queueOffer(eventPlatform, it, combinedText)
        }

        // Keep a low-rate OCR scan active while a supported driver window is visible.
        // Some offer cards are rendered in custom views and emit no useful text-change event.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            captureOfferScreenshot(eventPlatform, event.windowId)
            startDriverWindowPolling()
        }
    }

    private data class PendingOfferAssembly(
        var offer: RideOffer,
        var rawText: String,
        val startedAt: Long,
        var flush: Runnable? = null
    )

    private val pendingOfferAssemblies = mutableMapOf<String, PendingOfferAssembly>()

    private fun queueOffer(platform: String, offer: RideOffer, rawText: String) {
        mainHandler.post {
            val now = SystemClock.elapsedRealtime()
            val current = pendingOfferAssemblies[platform]
            if (current != null &&
                now - current.startedAt <= OFFER_ASSEMBLY_WINDOW_MS &&
                kotlin.math.abs(current.offer.fareLei - offer.fareLei) < 0.02
            ) {
                current.offer = mergeOfferFragments(current.offer, offer)
                if (rawText.isNotBlank() && !current.rawText.contains(rawText)) {
                    current.rawText = (current.rawText + "\n" + rawText).takeLast(4000)
                }
                return@post
            }

            if (current != null) {
                current.flush?.let(mainHandler::removeCallbacks)
                pendingOfferAssemblies.remove(platform)
                handleOffer(platform, current.offer, current.rawText)
            }

            val pending = PendingOfferAssembly(offer, rawText.take(4000), now)
            val flush = Runnable {
                if (pendingOfferAssemblies[platform] === pending) {
                    pendingOfferAssemblies.remove(platform)
                    handleOffer(platform, pending.offer, pending.rawText)
                }
            }
            pending.flush = flush
            pendingOfferAssemblies[platform] = pending
            mainHandler.postDelayed(flush, OFFER_ASSEMBLY_SETTLE_MS)
        }
    }

    private fun mergeOfferFragments(first: RideOffer, next: RideOffer): RideOffer =
        first.copy(
            fareLei = next.fareLei,
            pickupKm = next.pickupKm ?: first.pickupKm,
            tripKm = next.tripKm ?: first.tripKm,
            durationMinutes = next.durationMinutes ?: first.durationMinutes,
            destination = next.destination ?: first.destination,
            isExclusive = first.isExclusive || next.isExclusive,
            pickupAddress = next.pickupAddress ?: first.pickupAddress,
            serviceType = if (next.serviceType != "STANDARD") next.serviceType else first.serviceType,
            pickupDurationMinutes = next.pickupDurationMinutes ?: first.pickupDurationMinutes
        )

    private val boltOcrValidator = OcrFrameValidator()
    private val uberOcrValidator = OcrFrameValidator()

    private fun ocrFrameValidator(platform: String): OcrFrameValidator =
        if (platform == PLATFORM_UBER) uberOcrValidator else boltOcrValidator

    @Volatile private var screenshotInFlight = false

    private fun captureOfferScreenshot(platform: String, windowId: Int) {
        val now = SystemClock.elapsedRealtime()
        if (screenshotInFlight || now - lastScreenshotAt < SCREENSHOT_INTERVAL_MS) return
        screenshotInFlight = true
        lastScreenshotAt = now

        val callback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                screenshotInFlight = false
                val hardware = screenshot.hardwareBuffer
                val wrapped = try { Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace) }
                    catch (error: Exception) {
                        hardware.close()
                        Log.e(TAG, "$platform screenshot bitmap conversion failed", error)
                        return
                    }
                val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                hardware.close()
                wrapped?.recycle()
                if (bitmap == null) {
                    Log.w(TAG, "$platform screenshot returned an empty bitmap")
                    return
                }
                try {
                    val capturedAt = SystemClock.elapsedRealtime()
                    ocr.read(bitmap, { recognized ->
                        try {
                            if (SystemClock.elapsedRealtime() - capturedAt > MAX_OCR_AGE_MS) {
                                Log.d(TAG, "$platform discarded stale OCR result")
                                return@read
                            }
                            updateRidePhaseFromText(platform, recognized)
                            val recognizedOffer = parseOffer(platform, recognized)
                            if (recognizedOffer != null && ocrFrameValidator(platform).confirm(recognizedOffer, recognized, capturedAt)) {
                                queueOffer(platform, recognizedOffer, recognized)
                            } else if (recognizedOffer == null) {
                                ocrFrameValidator(platform).observeMiss()
                                recordNoOfferObservation(platform, recognized)
                                Log.d(TAG, "$platform OCR found no offer; chars=${recognized.length}")
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }, { error ->
                        bitmap.recycle()
                        Log.e(TAG, "$platform screenshot OCR failed", error)
                    })
                } catch (error: Exception) {
                    bitmap.recycle()
                    Log.e(TAG, "$platform could not start OCR", error)
                }
            }

            override fun onFailure(errorCode: Int) {
                screenshotInFlight = false
                Log.w(TAG, "$platform screenshot failed: $errorCode")
                // Some windows cannot be captured individually. A display screenshot is a
                // fallback on Android 11–13 and for transient invalid-window errors.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    captureDisplayFallback(platform)
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= 34 && windowId >= 0) {
                takeScreenshotOfWindow(windowId, worker, callback)
            } else {
                takeScreenshot(Display.DEFAULT_DISPLAY, worker, callback)
            }
        } catch (error: Exception) {
            screenshotInFlight = false
            Log.w(TAG, "$platform window screenshot request failed; trying display capture", error)
            captureDisplayFallback(platform)
        }
    }

    private var screenScanRunnable: Runnable? = null
    private var nextWindowScanIndex = 0

    private fun startDriverWindowPolling() {
        if (screenScanRunnable != null) return
        val task = object : Runnable {
            override fun run() {
                val visibleTargets = findVisibleDriverWindows()
                if (visibleTargets.isEmpty()) {
                    handleDriverWindowsGone()
                    return
                }
                val target = visibleTargets[nextWindowScanIndex % visibleTargets.size]
                nextWindowScanIndex = (nextWindowScanIndex + 1) % visibleTargets.size
                captureOfferScreenshot(target.first, target.second)
                mainHandler.postDelayed(this, SCREEN_SCAN_INTERVAL_MS)
            }
        }
        screenScanRunnable = task
        mainHandler.post(task)
    }

    private fun findVisibleDriverWindows(): List<Pair<String, Int>> {
        val visibleWindows = try { windows.toList() } catch (_: Exception) { return emptyList() }
        return visibleWindows.mapNotNull { window ->
            val root = try { window.root } catch (_: Exception) { null } ?: return@mapNotNull null
            val platform = platformForPackage(root.packageName?.toString().orEmpty())
            try { root.recycle() } catch (_: Exception) { }
            platform?.let { it to window.id }
        }.distinct()
    }

    private fun stopDriverWindowPolling() {
        screenScanRunnable?.let(mainHandler::removeCallbacks)
        screenScanRunnable = null
        nextWindowScanIndex = 0
    }

    private fun captureVisibleDriverWindows() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        startDriverWindowPolling()
    }

    private fun recordNoOfferObservation(platform: String, recognizedText: String) {
        if (recognizedText.isBlank()) return
        val cleared = offerSessions(platform).observeNoOffer()
        if (!cleared) return

        pendingOfferAssemblies.remove(platform)?.flush?.let(mainHandler::removeCallbacks)
        val activeId = pendingOfferId
        if (activeId != null && pendingPlatform == platform) {
            // The complete driver window no longer contains an offer card.
            // Close the record, but the tracker has already released its visual session.
            updateDecision(activeId, "NEACCEPTATĂ")
        } else if (overlayPlatform == platform) {
            OfferOverlay.hide(this@BoltAccessibilityService)
            overlayPlatform = null
        }
        Log.i(TAG, "$platform offer card absent in consecutive OCR frames; session cleared")
    }

    private fun handleDriverWindowsGone() {
        stopDriverWindowPolling()
        pendingOfferAssemblies.values.forEach { it.flush?.let(mainHandler::removeCallbacks) }
        pendingOfferAssemblies.clear()
        boltOfferSessions.reset()
        uberOfferSessions.reset()
        boltOcrValidator.reset()
        uberOcrValidator.reset()
        val activeId = pendingOfferId
        if (activeId != null) updateDecision(activeId, "NEACCEPTATĂ")
        else {
            OfferOverlay.hide(this@BoltAccessibilityService)
            overlayPlatform = null
        }
        Log.d(TAG, "No visible Uber/Bolt window; visual offer sessions reset")
    }

    private fun captureDisplayFallback(platform: String) {
        if (screenshotInFlight) return
        screenshotInFlight = true
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    screenshotInFlight = false
                    val hardware = screenshot.hardwareBuffer
                    val wrapped = try { Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace) }
                        catch (error: Exception) {
                            hardware.close()
                            Log.e(TAG, "$platform display screenshot conversion failed", error)
                            return
                        }
                    val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                    hardware.close()
                    wrapped?.recycle()
                    if (bitmap == null) return
                    // A display-wide fallback also captures RidePulse's own overlay.
                    // Its fare and route labels can be mistaken for a fresh Bolt/Uber offer,
                    // recreating a stale card indefinitely. Never parse a full-display frame
                    // while our HUD is visible; the provider-window capture remains primary.
                    if (overlayPlatform == platform) {
                        bitmap.recycle()
                        Log.d(TAG, "$platform display fallback skipped while RidePulse HUD is visible")
                        return
                    }
                    try {
                        val capturedAt = SystemClock.elapsedRealtime()
                        ocr.read(bitmap, { recognized ->
                            try {
                                if (SystemClock.elapsedRealtime() - capturedAt > MAX_OCR_AGE_MS) return@read
                                val offer = parseOffer(platform, recognized)
                                if (offer != null && ocrFrameValidator(platform).confirm(offer, recognized, capturedAt)) {
                                    queueOffer(platform, offer, recognized)
                                } else if (offer == null) {
                                    ocrFrameValidator(platform).observeMiss()
                                    recordNoOfferObservation(platform, recognized)
                                }
                            } finally { bitmap.recycle() }
                        }, { error ->
                            bitmap.recycle()
                            Log.e(TAG, "$platform fallback OCR failed", error)
                        })
                    } catch (error: Exception) {
                        bitmap.recycle()
                        Log.e(TAG, "$platform fallback OCR could not start", error)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    screenshotInFlight = false
                    Log.w(TAG, "$platform display screenshot failed: $errorCode")
                }
            })
        } catch (error: Exception) {
            screenshotInFlight = false
            Log.e(TAG, "$platform display screenshot request failed", error)
        }
    }

    private fun offerCompleteness(offer: RideOffer): Int =
        (if (offer.pickupKm != null) 2 else 0) +
            (if (offer.tripKm != null) 2 else 0) +
            (if (offer.pickupDurationMinutes != null) 1 else 0) +
            (if (offer.durationMinutes != null) 1 else 0) +
            (if (offer.pickupAddress != null) 1 else 0) +
            (if (offer.destination != null) 1 else 0)

    private fun selectTaskInRecents(packageName: String): Boolean {
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0))
                .toString().trim().lowercase(Locale.ROOT)
        } catch (_: Exception) {
            packageName.substringAfterLast('.').lowercase(Locale.ROOT)
        }
        val brandTerms = when (packageName) {
            UBER_PACKAGE -> setOf("uber", "uber driver")
            BOLT_PACKAGE -> setOf("bolt", "bolt driver")
            "com.waze" -> setOf("waze")
            else -> emptySet()
        }
        val candidates = (brandTerms + label).filter { it.length >= 3 }

        for (window in windows) {
            val root = try { window.root } catch (_: Exception) { null } ?: continue
            val rootPackage = root.packageName?.toString()?.lowercase(Locale.ROOT).orEmpty()
            // Avoid matching the primary app's own screen. Recents is rendered by the
            // launcher/Quickstep or System UI window on Pixel devices.
            val isTaskSwitcher = rootPackage.contains("launcher") ||
                rootPackage.contains("quickstep") || rootPackage.contains("systemui")
            val clicked = if (isTaskSwitcher) {
                try { clickTaskNode(root, candidates) } catch (_: Exception) { false }
            } else false
            root.recycle()
            if (clicked) {
                Toast.makeText(this, "Aplicațiile au fost trimise către split-screen.", Toast.LENGTH_SHORT).show()
                return true
            }
        }
        return false
    }

    private fun clickTaskNode(node: AccessibilityNodeInfo, candidates: List<String>): Boolean {
        val visibleText = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
            .joinToString(" ").lowercase(Locale.ROOT)
        if (candidates.any { visibleText.contains(it) }) {
            var current: AccessibilityNodeInfo? = node
            var depth = 0
            while (current != null && depth < 6) {
                if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                val parent = current.parent
                if (current !== node) current.recycle()
                current = parent
                depth++
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val clicked = clickTaskNode(child, candidates)
            child.recycle()
            if (clicked) return true
        }
        return false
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
        val tracker = offerSessions(platform)
        val sessionResult = tracker.observeOffer(offer)
        val sessionId = tracker.activeSessionId() ?: return
        if (sessionResult == OfferSessionTracker.Result.UPDATED &&
            (pendingOfferId == null || pendingPlatform != platform)
        ) {
            // The first observation is already being persisted asynchronously.
            // Do not create a second row while that initial insert is still in flight.
            Log.d(TAG, "Merged OCR refinement while initial $platform offer save is pending")
            return
        }
        when (sessionResult) {
            OfferSessionTracker.Result.DUPLICATE -> {
                Log.d(TAG, "Ignored repeated OCR frame for active $platform offer")
                return
            }
            OfferSessionTracker.Result.SUPPRESSED -> {
                Log.d(TAG, "Ignored closed $platform offer until its card disappears")
                return
            }
            OfferSessionTracker.Result.NEW -> Log.d(TAG, "Started new $platform offer session")
            OfferSessionTracker.Result.UPDATED -> Log.d(TAG, "Updated active $platform offer from OCR")
        }

        // If a fare was already saved but OCR later reveals the other route fields,
        // update the same pending database row and refresh the HUD instead of creating
        // a second record for the same offer.
        val existingId = pendingOfferId
        val existingOffer = pendingOffer
        val withinRefinementWindow = existingId != null &&
            pendingPlatform == platform &&
            pendingOfferSessionId == sessionId &&
            now - pendingOfferAt <= PENDING_OFFER_REFINE_WINDOW_MS
        if (withinRefinementWindow && existingOffer != null && existingId != null) {
            val merged = mergeOfferFragments(existingOffer, offer)
            if (merged != existingOffer) {
                val costs = pendingCosts
                if (costs != null) {
                    val refinedAnalysis = RideCalculator.calculate(merged, costs)
                    pendingOffer = merged
                    pendingOfferAt = now
                    pendingFareLei = merged.fareLei
                    pendingNetLeiPerKm = refinedAnalysis.netLeiPerKm
                    scope.launch {
                        try {
                            val dao = AppDatabase.get(this@BoltAccessibilityService).rideDao()
                            dao.updatePendingOffer(
                                id = existingId,
                                pickupKm = merged.pickupKm,
                                tripKm = merged.tripKm,
                                totalKm = refinedAnalysis.totalKm,
                                fuelCostLei = refinedAnalysis.fuelCostLei,
                                commissionLei = refinedAnalysis.commissionLei,
                                netLei = refinedAnalysis.netLei,
                                netLeiPerKm = refinedAnalysis.netLeiPerKm,
                                verdict = refinedAnalysis.verdict.name,
                                pickupAddress = merged.pickupAddress,
                                destinationAddress = merged.destination,
                                serviceType = merged.serviceType,
                                isExclusive = merged.isExclusive,
                                rawOcrText = offerSummary(merged)
                            )
                            val history = dao.observeAll().first()
                            val advice = RideOfferAdvisor.evaluate(merged, refinedAnalysis, history)
                            mainHandler.post {
                                if (pendingOfferId == existingId && pendingOfferSessionId == sessionId) {
                                    overlayPlatform = platform
                                    OfferOverlay.show(this@BoltAccessibilityService, merged, refinedAnalysis, platform, advice) { dismissOfferFromOverlay(platform) }
                                }
                            }
                            Log.i(TAG, "$platform offer refined: pickup=${merged.pickupKm}; trip=${merged.tripKm}")
                        } catch (error: Exception) {
                            Log.e(TAG, "Could not update OCR-refined $platform offer", error)
                        }
                    }
                }
            }
            return
        }
        // OfferSessionTracker distinguishes repeated frames from a new visual card
        // using route evidence and card lifecycle, not fare/category-only time windows.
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
        pendingFareLei = offer.fareLei
        pendingNetLeiPerKm = analysis.netLeiPerKm

        // Render immediately. A Room migration/write problem must not suppress the
        // live offer HUD; persistence and personal-history advice are secondary operations.
        val immediateAdvice = RideOfferAdvisor.evaluate(offer, analysis, emptyList())
        mainHandler.post {
            overlayPlatform = platform
            OfferOverlay.show(this@BoltAccessibilityService, offer, analysis, platform, immediateAdvice) { dismissOfferFromOverlay(platform) }
        }

        scope.launch {
            try {
                val dao = AppDatabase.get(this@BoltAccessibilityService).rideDao()
                val id = dao.insert(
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
                        rawOcrText = offerSummary(offer),
                        platform = platform,
                        decisionStatus = "ÎN AȘTEPTARE",
                        isExclusive = offer.isExclusive,
                        pickupAddress = offer.pickupAddress,
                        destinationAddress = offer.destination,
                        serviceType = offer.serviceType
                    )
                )
                // OCR may have refined the same offer while Room was inserting the
                // first snapshot. Read the latest offer from this exact session, not
                // the stale local value captured when the insert began.
                val latestOffer = tracker.activeOffer(sessionId)
                if (latestOffer == null) {
                    dao.updateDecisionStatus(id, "NEACCEPTATĂ")
                    return@launch
                }
                val latestAnalysis = RideCalculator.calculate(latestOffer, costs)
                if (latestOffer != offer) {
                    dao.updatePendingOffer(
                        id = id,
                        pickupKm = latestOffer.pickupKm,
                        tripKm = latestOffer.tripKm,
                        totalKm = latestAnalysis.totalKm,
                        fuelCostLei = latestAnalysis.fuelCostLei,
                        commissionLei = latestAnalysis.commissionLei,
                        netLei = latestAnalysis.netLei,
                        netLeiPerKm = latestAnalysis.netLeiPerKm,
                        verdict = latestAnalysis.verdict.name,
                        pickupAddress = latestOffer.pickupAddress,
                        destinationAddress = latestOffer.destination,
                        serviceType = latestOffer.serviceType,
                        isExclusive = latestOffer.isExclusive,
                        rawOcrText = offerSummary(latestOffer)
                    )
                }
                val history = try { dao.observeAll().first() } catch (error: Exception) {
                    Log.w(TAG, "Offer saved but personal history could not be loaded", error)
                    emptyList()
                }
                val advice = RideOfferAdvisor.evaluate(latestOffer, latestAnalysis, history)
                mainHandler.post {
                    // Only this visual session may own the pending decision and HUD.
                    if (tracker.isActive(sessionId)) {
                        overlayPlatform = platform
                        OfferOverlay.show(this@BoltAccessibilityService, latestOffer, latestAnalysis, platform, advice) { dismissOfferFromOverlay(platform) }
                    } else {
                        scope.launch {
                            try {
                                dao.updateDecisionStatus(id, "NEACCEPTATĂ")
                            } catch (error: Exception) {
                                Log.e(TAG, "Could not close stale offer row", error)
                            }
                        }
                        return@post
                    }
                    pendingOfferId = id
                    pendingPlatform = platform
                    pendingOfferSessionId = sessionId
                    pendingOffer = latestOffer
                    pendingCosts = costs
                    pendingOfferAt = SystemClock.elapsedRealtime()
                    pendingFareLei = latestOffer.fareLei
                    pendingNetLeiPerKm = latestAnalysis.netLeiPerKm
                    scheduleDecisionTimeout(id, platform)
                }
            } catch (error: Exception) {
                Log.e(TAG, "HUD shown, but $platform offer could not be persisted", error)
                mainHandler.post {
                    Toast.makeText(
                        this@BoltAccessibilityService,
                        "RidePulse a citit oferta, dar nu a putut salva istoricul. Verifică baza de date.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        Log.i(TAG, "$platform offer recorded: fare=${offer.fareLei}; km=${analysis.totalKm}; verdict=${analysis.verdict}")
    }

    private fun offerSummary(offer: RideOffer): String =
        "fare=${offer.fareLei};pickupKm=${offer.pickupKm};tripKm=${offer.tripKm};" +
            "pickupMin=${offer.pickupDurationMinutes};tripMin=${offer.durationMinutes};" +
            "service=${offer.serviceType};exclusive=${offer.isExclusive}"

    private fun resolveOfferDecision(platform: String, eventText: String, screenText: String, eventType: Int) {
        val id = pendingOfferId ?: return
        if (pendingPlatform != platform) return
        val event = eventText.lowercase(Locale.ROOT)
        val screen = screenText.lowercase(Locale.ROOT)
        val clicked = eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val rejected = clicked && listOf("refuz", "reject", "decline", "nu accept", "dismiss").any(event::contains)
        val accepted = clicked && listOf("acceptă", "accepta", "accept", "confirmă", "confirma").any(event::contains)
        val tripStartedScreen = listOf(
            "cursă în desfășurare", "cursa in desfasurare",
            "pasager la bord", "start trip", "trip started"
        ).any(screen::contains)
        val acceptedScreen = tripStartedScreen || listOf(
            "în drum spre pasager", "in drum spre pasager",
            "mergi la pasager", "navighează către pasager", "navigate to pickup"
        ).any(screen::contains)
        val expired = listOf("ofertă expirată", "oferta expirata", "request expired", "offer expired").any(screen::contains)
        when {
            rejected -> updateDecision(id, "REFUZATĂ", closeSession = true)
            accepted || acceptedScreen -> {
                RidePulseState.tripAccepted(platform, pendingNetLeiPerKm)
                if (tripStartedScreen) RidePulseState.setPhase(RidePulsePhase.ON_TRIP_PAID, platform)
                updateDecision(id, "ACCEPTATĂ", closeSession = true)
            }
            expired -> updateDecision(id, "NEACCEPTATĂ", closeSession = true)
        }
    }

    private fun finalizePreviousOfferAsNotAccepted(newPlatform: String) {
        val id = pendingOfferId ?: return
        val previousPlatform = pendingPlatform ?: return
        Log.d(TAG, "Closing previous pending $previousPlatform offer before handling $newPlatform")
        pendingOfferSessionId?.let { offerSessions(previousPlatform).closeActive(it) }
        updateDecision(id, "NEACCEPTATĂ")
    }

    private fun scheduleDecisionTimeout(id: Long, platform: String) {
        decisionTimeout?.let(mainHandler::removeCallbacks)
        val task = Runnable {
            if (pendingOfferId == id && pendingPlatform == platform) {
                updateDecision(id, "NECONFIRMATĂ", closeSession = true)
            }
        }
        decisionTimeout = task
        mainHandler.postDelayed(task, OFFER_DECISION_TIMEOUT_MS)
    }

    /** A manual HUD dismissal must close both the window and its offer session. */
    private fun dismissOfferFromOverlay(platform: String) {
        mainHandler.post {
            val id = pendingOfferId
            if (id != null && pendingPlatform == platform) {
                updateDecision(id, "NEACCEPTATĂ", closeSession = true)
            } else {
                offerSessions(platform).closeActive()
                if (overlayPlatform == platform) overlayPlatform = null
                OfferOverlay.hide(this@BoltAccessibilityService)
            }
            Log.i(TAG, "$platform offer dismissed manually by driver")
        }
    }

    private fun updateDecision(id: Long, status: String, closeSession: Boolean = false) {
        if (closeSession) {
            val platform = pendingPlatform
            val sessionId = pendingOfferSessionId
            if (platform != null && sessionId != null) {
                offerSessions(platform).closeActive(sessionId)
            }
        }
        decisionTimeout?.let(mainHandler::removeCallbacks)
        decisionTimeout = null
        if (status == "ACCEPTATĂ" && pendingFareLei > 0.0) {
            RidePulseState.addEarnings(pendingFareLei)
        }
        pendingOfferId = null
        pendingPlatform = null
        pendingOfferSessionId = null
        pendingFareLei = 0.0
        pendingNetLeiPerKm = 0.0
        pendingOffer = null
        pendingCosts = null
        pendingOfferAt = 0L
        // A decision closes the offer card immediately; it must not remain over
        // the next screen while the driver app returns to its searching state.
        OfferOverlay.hide(this@BoltAccessibilityService)
        overlayPlatform = null
        scope.launch {
            try {
                AppDatabase.get(this@BoltAccessibilityService).rideDao().updateDecisionStatus(id, status)
            } catch (e: Exception) {
                Log.e(TAG, "Could not update offer decision", e)
            }
        }
    }

    private fun updateRidePhaseFromText(platform: String, rawText: String) {
        val text = rawText.lowercase(Locale.ROOT)
            .replace("ă", "a").replace("â", "a").replace("î", "i")
            .replace("ș", "s").replace("ş", "s").replace("ț", "t").replace("ţ", "t")
            .replace("’", "'")

        // Explicit call-to-action labels reveal the current connection state:
        // "Go offline" means the driver is online; "Go online" means offline.
        val searchingForOffers = listOf(
            "se cauta curse", "cautam curse", "searching for trips",
            "looking for trips", "finding trips", "waiting for requests",
            "waiting for trips", "looking for rides", "searching for rides"
        ).any(text::contains)
        if (searchingForOffers) {
            val activeOfferId = pendingOfferId
            if (activeOfferId != null && pendingPlatform == platform) {
                updateDecision(activeOfferId, "NEACCEPTATĂ", closeSession = true)
            } else {
                offerSessions(platform).closeActive()
                if (overlayPlatform == platform) {
                    OfferOverlay.hide(this@BoltAccessibilityService)
                    overlayPlatform = null
                }
            }
            Log.d(TAG, "$platform returned to searching state; closing active offer and hiding overlay")
        }

        val offlineActionVisible = listOf(
            "go online", "become online", "conecteaza-te", "conecteaza te",
            "devino online", "esti offline", "you're offline", "you are offline",
            "offline mode", "start driving", "incepe sa conduci"
        ).any(text::contains)
        val onlineActionVisible = listOf(
            "go offline", "become unavailable", "devino indisponibil",
            "esti online", "you're online", "you are online",
            "stop accepting", "nu mai accepta curse", "deconecteaza-te"
        ).any(text::contains)

        when {
            listOf("cursa in desfasurare", "trip in progress", "trip started", "pasager la bord", "incepe cursa", "start trip").any(text::contains) ->
                RidePulseState.setPhase(RidePulsePhase.ON_TRIP_PAID, platform)
            listOf("cursa finalizata", "trip completed", "ride completed", "pasagerul a coborat", "finish trip").any(text::contains) ->
                RidePulseState.setPhase(RidePulsePhase.IDLE_MULTI_APP, platform)
            listOf("in drum spre pasager", "navigate to pickup", "en route to pickup", "mergi la pasager").any(text::contains) ->
                RidePulseState.setPhase(RidePulsePhase.PICKUP_EN_ROUTE, platform)
            offlineActionVisible && !onlineActionVisible ->
                RidePulseState.setPlatformOffline(platform)
            onlineActionVisible && !offlineActionVisible ->
                RidePulseState.setPlatformOnline(platform)
        }
    }

    private fun captureIncidentScreenshot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "Incident screenshots require Android 11 or newer")
            return
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                val hardware = screenshot.hardwareBuffer
                val wrapped = Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace)
                val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                hardware.close()
                wrapped?.recycle()
                if (bitmap == null) return
                try {
                    val dir = ro.boltprofit.assistant.incident.IncidentVaultManager.createIncidentDirectory(this@BoltAccessibilityService)
                    val file = java.io.File(dir, "incident-screen.jpg")
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    Log.i(TAG, "Incident screenshot saved: ${file.name}")
                } catch (error: Exception) {
                    Log.e(TAG, "Could not save incident screenshot", error)
                } finally {
                    bitmap.recycle()
                }
            }
            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "Incident screenshot failed: $errorCode")
            }
        })
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null || out.length >= MAX_ACCESSIBILITY_TEXT_CHARS) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let {
            if (out.length < MAX_ACCESSIBILITY_TEXT_CHARS) out.append(it).append('\n')
        }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let {
            if (out.length < MAX_ACCESSIBILITY_TEXT_CHARS) out.append(it).append('\n')
        }
        for (i in 0 until node.childCount) {
            if (out.length >= MAX_ACCESSIBILITY_TEXT_CHARS) break
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            try { collectText(child, out) } finally {
                try { child.recycle() } catch (_: Exception) { }
            }
        }
    }

    /** RideGo-style bounded Accessibility traversal: depth 18, at most 160 nodes/root. */
    private fun collectRideGoTreeText(
        node: AccessibilityNodeInfo?,
        out: StringBuilder,
        depth: Int,
        visited: IntArray
    ) {
        if (node == null || depth > 18 || visited[0] >= 160 ||
            out.length >= MAX_ACCESSIBILITY_TEXT_CHARS
        ) return
        visited[0]++
        val nodePackage = node.packageName?.toString()
        if (nodePackage != null && nodePackage != BOLT_PACKAGE && nodePackage != UBER_PACKAGE) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (out.length < MAX_ACCESSIBILITY_TEXT_CHARS) out.append(it).append('\n')
        }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (out.length < MAX_ACCESSIBILITY_TEXT_CHARS) out.append(it).append('\n')
        }
        val childCount = minOf(node.childCount, 160 - visited[0])
        for (index in 0 until childCount) {
            if (out.length >= MAX_ACCESSIBILITY_TEXT_CHARS || visited[0] >= 160) break
            val child = try { node.getChild(index) } catch (_: Exception) { null } ?: continue
            try { collectRideGoTreeText(child, out, depth + 1, visited) }
            finally { try { child.recycle() } catch (_: Exception) { } }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        decisionTimeout?.let(mainHandler::removeCallbacks)
        stopDriverWindowPolling()
        OfferOverlay.hide(this)
        pendingOfferAssemblies.values.forEach { it.flush?.let(mainHandler::removeCallbacks) }
        pendingOfferAssemblies.clear()
        if (::ocr.isInitialized) ocr.close()
        try { unregisterReceiver(incidentScreenshotReceiver) } catch (_: Exception) { }
        try { unregisterReceiver(appPairReceiver) } catch (_: Exception) { }
        try { unregisterReceiver(offerOcrReceiver) } catch (_: Exception) { }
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
        const val ACTION_CAPTURE_INCIDENT_SCREENSHOT = "ro.boltprofit.assistant.action.CAPTURE_INCIDENT_SCREENSHOT"
        const val ACTION_START_APP_PAIR = "ro.boltprofit.assistant.action.START_APP_PAIR"
        const val EXTRA_SECONDARY_PACKAGE = "secondary_package"
        private const val TAG = "BoltProfitAssistant"
        private const val SCREENSHOT_INTERVAL_MS = 350L
        private const val MAX_OCR_AGE_MS = 1800L
        private const val OFFER_ASSEMBLY_WINDOW_MS = 8000L
        private const val OFFER_ASSEMBLY_SETTLE_MS = 250L
        private const val SCREEN_SCAN_INTERVAL_MS = 500L
        private const val PENDING_OFFER_REFINE_WINDOW_MS = 45000L
        private const val MAX_ACCESSIBILITY_TEXT_CHARS = 6000
        private const val OFFER_DECISION_TIMEOUT_MS = 60000L
    }
}
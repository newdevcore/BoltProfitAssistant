package ro.boltprofit.assistant.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import ro.boltprofit.assistant.core.RideAnalysis
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.RideOffer
import ro.boltprofit.assistant.core.VehicleCosts
import ro.boltprofit.assistant.core.RideOfferAdvice
import java.util.Locale

/**
 * Compact, touchable offer card. It intentionally does not cover the whole screen:
 * the driver can still see the platform offer and can dismiss this card explicitly.
 */
object OfferOverlay {
    private const val PREFS = "bolt_profit_settings"
    private const val DEFAULT_TIMEOUT_SECONDS = 15
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var windowManager: WindowManager? = null
    private var dismissRunnable: Runnable? = null
    // Refreshes of the same offer must never extend the HUD lifetime indefinitely.
    private var activeDeadlineAt: Long = 0L

    fun show(context: Context, offer: RideOffer, sourceText: String, costs: VehicleCosts, platform: String = "BOLT") {
        showAnalysis(context, offer, RideCalculator.calculate(offer, costs), platform, null, null)
    }

    fun show(context: Context, offer: RideOffer, analysis: RideAnalysis) {
        showAnalysis(context, offer, analysis, "BOLT", null, null)
    }

    fun show(context: Context, offer: RideOffer, analysis: RideAnalysis, platform: String, advice: RideOfferAdvice) {
        showAnalysis(context, offer, analysis, platform, advice, null)
    }

    fun show(context: Context, offer: RideOffer, analysis: RideAnalysis, platform: String, advice: RideOfferAdvice, onDismiss: () -> Unit) {
        showAnalysis(context, offer, analysis, platform, advice, onDismiss)
    }

    private fun showAnalysis(context: Context, offer: RideOffer, analysis: RideAnalysis, platform: String, advice: RideOfferAdvice?, onDismiss: (() -> Unit)?) {
        if (!android.provider.Settings.canDrawOverlays(context)) return
        mainHandler.post {
            val now = android.os.SystemClock.elapsedRealtime()
            val previousDeadline = activeDeadlineAt
            // A repeated OCR refinement may redraw the same offer, but it cannot keep
            // the overlay alive forever. Once its original deadline passes, stay hidden.
            if (previousDeadline > 0L && now >= previousDeadline) {
                hideNow()
                return@post
            }
            hideNow()
            val appContext = context.applicationContext
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val accent = when (analysis.verdict) {
                ro.boltprofit.assistant.core.Verdict.EXCELLENT -> Color.rgb(32, 196, 119)
                ro.boltprofit.assistant.core.Verdict.ACCEPTABLE -> Color.rgb(245, 184, 55)
                ro.boltprofit.assistant.core.Verdict.REJECT -> Color.rgb(255, 104, 104)
                ro.boltprofit.assistant.core.Verdict.INCOMPLETE -> Color.rgb(255, 174, 76)
            }
            val verdict = when (analysis.verdict) {
                ro.boltprofit.assistant.core.Verdict.EXCELLENT -> "EXCELENTĂ"
                ro.boltprofit.assistant.core.Verdict.ACCEPTABLE -> "ACCEPTABILĂ"
                ro.boltprofit.assistant.core.Verdict.REJECT -> "NERENTABILĂ"
                ro.boltprofit.assistant.core.Verdict.INCOMPLETE -> "DATE INCOMPLETE"
            }
            val card = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(appContext, 16), dp(appContext, 13), dp(appContext, 12), dp(appContext, 14))
                background = GradientDrawable().apply {
                    setColor(Color.argb(238, 18, 25, 22))
                    cornerRadius = dp(appContext, 18).toFloat()
                    setStroke(dp(appContext, 2), accent)
                }
                elevation = dp(appContext, 12).toFloat()
            }

            val header = LinearLayout(appContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val heading = TextView(appContext).apply {
                text = "${platform} • ${serviceTypeLabel(offer.serviceType)}${if (offer.isExclusive) " • EXCLUSIVĂ" else ""}"
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            }
            header.addView(heading, LinearLayout.LayoutParams(0, dp(appContext, 38), 1f))
            val close = ImageButton(appContext).apply {
                contentDescription = "Închide analiza"
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                setColorFilter(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.rgb(65, 65, 65))
                    cornerRadius = dp(appContext, 24).toFloat()
                }
                isClickable = true
                isFocusable = true
                elevation = dp(appContext, 8).toFloat()
                setPadding(dp(appContext, 10), dp(appContext, 10), dp(appContext, 10), dp(appContext, 10))
                setOnClickListener {
                    hide(appContext)
                    onDismiss?.invoke()
                }
            }
            header.addView(close, LinearLayout.LayoutParams(dp(appContext, 52), dp(appContext, 52)))
            card.addView(header)

            val fare = TextView(appContext).apply {
                text = String.format(Locale("ro", "RO"), "%.2f lei%s", offer.fareLei, if (offer.isExclusive) " • EXCLUSIV" else "")
                setTextColor(Color.WHITE)
                textSize = 27f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(appContext, 4), 0, dp(appContext, 2))
            }
            card.addView(fare)

            val perKm = TextView(appContext).apply {
                text = if (analysis.verdict == ro.boltprofit.assistant.core.Verdict.INCOMPLETE) "— lei/km • DATE / COSTURI INCOMPLETE" else String.format(Locale("ro", "RO"), "%.2f lei/km • %s", analysis.netLeiPerKm, verdict)
                setTextColor(accent)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            }
            card.addView(perKm)

            if (offer.totalDurationMinutes > 0 && analysis.verdict != ro.boltprofit.assistant.core.Verdict.INCOMPLETE) {
                val hourly = TextView(appContext).apply {
                    text = String.format(Locale("ro", "RO"), "%.2f lei/oră net estimat", analysis.netLeiPerHour)
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(appContext, 3), 0, 0)
                }
                card.addView(hourly)
            }

            val divider = View(appContext).apply { setBackgroundColor(Color.argb(70, 255, 255, 255)) }
            val dividerParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(appContext, 1)).apply {
                topMargin = dp(appContext, 10); bottomMargin = dp(appContext, 9)
            }
            card.addView(divider, dividerParams)

            val distance = TextView(appContext).apply {
                text = String.format(
                    Locale("ro", "RO"),
                    "Preluare  %s • %s\nCursă  %s • %s\nTotal  %s • %s",
                    offer.pickupKm?.let { String.format(Locale("ro", "RO"), "%.1f km", it) } ?: "—",
                    offer.pickupDurationMinutes?.let { "$it min" } ?: "—",
                    offer.tripKm?.let { String.format(Locale("ro", "RO"), "%.1f km", it) } ?: "—",
                    offer.durationMinutes?.let { "$it min" } ?: "—",
                    if (offer.pickupKm != null && offer.tripKm != null) String.format(Locale("ro", "RO"), "%.1f km", analysis.totalKm) else "—",
                    if (offer.totalDurationMinutes > 0) "${offer.totalDurationMinutes} min" else "—"
                )
                setTextColor(Color.WHITE)
                textSize = 14f
                setLineSpacing(dp(appContext, 3).toFloat(), 1f)
            }
            card.addView(distance)

            val net = TextView(appContext).apply {
                text = if (analysis.verdict == ro.boltprofit.assistant.core.Verdict.INCOMPLETE)
                    if (offer.pickupKm != null && offer.tripKm != null) "Net estimat: verifică setările costurilor fixe" else "Net estimat: indisponibil până la citirea tuturor distanțelor"
                else String.format(Locale("ro", "RO"), "Net estimat: %.2f lei", analysis.netLei)
                setTextColor(accent)
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(appContext, 9), 0, 0)
            }
            card.addView(net)

            advice?.let { recommendation ->
                val adviceTitle = TextView(appContext).apply {
                    text = recommendation.headline
                    setTextColor(accent)
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(appContext, 10), 0, dp(appContext, 2))
                }
                card.addView(adviceTitle)

                val adviceBody = TextView(appContext).apply {
                    text = recommendation.explanation + "\n" + recommendation.evidence
                    setTextColor(Color.rgb(190, 202, 195))
                    textSize = 12f
                    setLineSpacing(dp(appContext, 2).toFloat(), 1f)
                }
                card.addView(adviceBody)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = dp(appContext, 12)
                y = dp(appContext, 105)
                width = appContext.resources.displayMetrics.widthPixels - dp(appContext, 24)
            }

            try {
                wm.addView(card, params)
                overlayView = card
                windowManager = wm

                // Preferences can be Int or numeric String across app versions.
                // getInt() throws for String values and previously left an untimed window.
                val rawTimeout = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .all["overlay_timeout_seconds"]
                val timeout = (rawTimeout?.toString()?.toIntOrNull() ?: DEFAULT_TIMEOUT_SECONDS)
                    .coerceIn(3, 120)
                val deadline = if (previousDeadline > 0L) previousDeadline
                    else now + timeout * 1000L
                activeDeadlineAt = deadline
                val remaining = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                val runnable = Runnable { hideNow() }
                dismissRunnable = runnable
                mainHandler.postDelayed(runnable, remaining)
            } catch (error: Exception) {
                dismissRunnable?.let { mainHandler.removeCallbacks(it) }
                dismissRunnable = null
                try { if (card.isAttachedToWindow) wm.removeViewImmediate(card) } catch (_: Exception) { }
                overlayView = null
                windowManager = null
                android.util.Log.e("OfferOverlay", "Could not display/timeout overlay", error)
            }
        }
    }

    fun hide(context: Context) {
        mainHandler.post { hideNow() }
    }

    private fun hideNow() {
        activeDeadlineAt = 0L
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        val view = overlayView
        val wm = windowManager
        overlayView = null
        windowManager = null
        if (view != null && wm != null) {
            try {
                if (view.isAttachedToWindow) wm.removeViewImmediate(view)
            } catch (firstError: Exception) {
                try { wm.removeView(view) } catch (_: Exception) {
                    android.util.Log.w("OfferOverlay", "Overlay already detached or could not be removed", firstError)
                }
            }
        }
    }

    private fun serviceTypeLabel(type: String): String = when (type) {
        "PET" -> "PET"
        "COLET" -> "COLET / LIVRARE"
        "COMFORT" -> "COMFORT"
        "XL" -> "XL"
        "GREEN" -> "GREEN / ELECTRIC"
        "PRIORITY" -> "PRIORITY"
        "PREMIUM" -> "PREMIUM"
        "SHARED" -> "SHARED"
        "ASSIST" -> "ASSIST"
        "WOMEN" -> "WOMEN"
        else -> "CURSĂ STANDARD"
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

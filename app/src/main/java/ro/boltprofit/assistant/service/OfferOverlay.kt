package ro.boltprofit.assistant.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import ro.boltprofit.assistant.core.RideAnalysis
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.RideOffer
import ro.boltprofit.assistant.core.VehicleCosts
import java.util.Locale

/**
 * Displays the local profitability analysis over Bolt Driver.
 *
 * Both overloads are kept intentionally: the maintained AccessibilityService
 * passes source text + costs, while the source-archive OfferProcessor passes
 * an already calculated RideAnalysis.
 */
object OfferOverlay {
    private var view: TextView? = null

    fun show(context: Context, offer: RideOffer, sourceText: String, costs: VehicleCosts) {
        showAnalysis(context, offer, RideCalculator.calculate(offer, costs))
    }

    /** Compatibility overload for OfferProcessor in the source archive. */
    fun show(context: Context, offer: RideOffer, analysis: RideAnalysis) {
        showAnalysis(context, offer, analysis)
    }

    private fun showAnalysis(context: Context, offer: RideOffer, analysis: RideAnalysis) {
        if (!android.provider.Settings.canDrawOverlays(context)) return

        val verdict = when (analysis.verdict) {
            ro.boltprofit.assistant.core.Verdict.EXCELLENT -> "EXCELENTĂ"
            ro.boltprofit.assistant.core.Verdict.ACCEPTABLE -> "ACCEPTABILĂ"
            ro.boltprofit.assistant.core.Verdict.REJECT -> "NERENTABILĂ"
            ro.boltprofit.assistant.core.Verdict.INCOMPLETE -> "DATE INCOMPLETE"
        }

        val label = TextView(context).apply {
            text = String.format(
                Locale("ro", "RO"),
                "BOLT PROFIT  |  %.2f lei\nPickup: %.1f km + cursa: %.1f km\nTotal: %.1f km  |  %.2f lei/km\nNet estimat: %.2f lei  |  %s",
                offer.fareLei,
                offer.pickupKm ?: 0.0,
                offer.tripKm ?: 0.0,
                analysis.totalKm,
                analysis.netLeiPerKm,
                analysis.netLei,
                verdict
            )
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(22, 16, 22, 16)
            setBackgroundColor(
                when (analysis.verdict) {
                    ro.boltprofit.assistant.core.Verdict.EXCELLENT -> Color.rgb(14, 120, 75)
                    ro.boltprofit.assistant.core.Verdict.ACCEPTABLE -> Color.rgb(150, 105, 0)
                    else -> Color.rgb(150, 45, 45)
                }
            )
        }

        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = 90
        }

        hide(context)
        try {
            windowManager.addView(label, params)
            view = label
        } catch (_: Exception) {
            view = null
        }
    }

    fun hide(context: Context) {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            view?.let { windowManager.removeView(it) }
        } catch (_: Exception) {
            // The window may already have been detached by Android.
        } finally {
            view = null
        }
    }
}

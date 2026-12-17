package ro.boltprofit.assistant.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import ro.boltprofit.assistant.core.RideCalculator
import ro.boltprofit.assistant.core.RideOffer
import ro.boltprofit.assistant.core.VehicleCosts
import java.util.Locale

object OfferOverlay {
    private var view: TextView? = null

    fun show(context: Context, offer: RideOffer, sourceText: String, costs: VehicleCosts) {
        if (!android.provider.Settings.canDrawOverlays(context)) return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val analysis = RideCalculator.calculate(offer, costs)
        val verdict = when (analysis.verdict.name) {
            "EXCELLENT" -> "EXCELENTA"
            "ACCEPTABLE" -> "ACCEPTABILA"
            "REJECT" -> "NERENTABILA"
            else -> "DATE INCOMPLETE"
        }
        val label = TextView(context).apply {
            text = String.format(
                Locale("ro", "RO"),
                "BOLT PROFIT  |  %.2f lei\nPickup: %.1f km + cursa: %.1f km\nTotal: %.1f km  |  %.2f lei/km\nNet estimat: %.2f lei  |  %s",
                offer.fareLei, offer.pickupKm ?: 0.0, offer.tripKm ?: 0.0,
                analysis.totalKm, analysis.netLeiPerKm, analysis.netLei, verdict
            )
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(22, 16, 22, 16)
            setBackgroundColor(when (analysis.verdict.name) {
                "EXCELLENT" -> Color.rgb(14, 120, 75)
                "ACCEPTABLE" -> Color.rgb(150, 105, 0)
                else -> Color.rgb(150, 45, 45)
            })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP; y = 90 }
        try { view?.let { wm.removeView(it) } } catch (_: Exception) { }
        view = label
        try { wm.addView(label, params) } catch (_: Exception) { view = null }
    }

    fun hide(context: Context) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try { view?.let { wm.removeView(it) } } catch (_: Exception) { }
        view = null
    }
}
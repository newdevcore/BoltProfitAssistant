package ro.boltprofit.assistant.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import ro.boltprofit.assistant.R
import ro.boltprofit.assistant.RidePulseDashboardActivity
import ro.boltprofit.assistant.launcher.RidePulseIntents
import ro.boltprofit.assistant.state.RidePulseState
import java.util.Locale

class RidePulseWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it) }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, RidePulseWidgetProvider::class.java)
            manager.getAppWidgetIds(component).forEach { updateOne(context, manager, it) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val state = RidePulseState.snapshot.value
            val views = RemoteViews(context.packageName, R.layout.widget_ridepulse)
            val phase = when (state.phase.name) {
                "OFF_SHIFT" -> "În afara programului"
                "IDLE_MULTI_APP" -> "Disponibil"
                "PICKUP_EN_ROUTE" -> "În drum spre preluare"
                "ON_TRIP_PAID" -> "Cursă activă"
                "DEADHEAD_RETURN" -> "Deplasare fără client"
                "PRIVACY_LOCKED" -> "Mod confidențial"
                else -> "RidePulse"
            }
            views.setTextViewText(R.id.ridepulse_widget_phase, phase)
            views.setTextViewText(
                R.id.ridepulse_widget_stats,
                String.format(
                    Locale("ro", "RO"),
                    "%.1f km plătiți  •  %.1f km în gol\n%.2f lei acceptate  •  %.2f lei combustibil",
                    state.paidKmToday,
                    state.deadheadKmToday,
                    state.grossEarningsLei,
                    state.fuelCostLei
                )
            )
            val dashboard = Intent(context, RidePulseDashboardActivity::class.java)
            views.setOnClickPendingIntent(
                R.id.ridepulse_widget_open,
                PendingIntent.getActivity(context, widgetId, dashboard, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            views.setOnClickPendingIntent(R.id.ridepulse_widget_uber, launchPending(context, RidePulseIntents.UBER, widgetId * 10 + 1))
            views.setOnClickPendingIntent(R.id.ridepulse_widget_bolt, launchPending(context, RidePulseIntents.BOLT, widgetId * 10 + 2))
            views.setOnClickPendingIntent(R.id.ridepulse_widget_waze, launchPending(context, RidePulseIntents.WAZE, widgetId * 10 + 3))
            manager.updateAppWidget(widgetId, views)
        }


        private fun money(value: Double): String =
            String.format(Locale("ro", "RO"), "%.2f lei", value)

        private fun km(value: Double): String =
            String.format(Locale("ro", "RO"), "%.1f km", value)

        private fun launchPending(context: Context, packageName: String, requestCode: Int): PendingIntent {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(context, RidePulseDashboardActivity::class.java)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, requestCode, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
            views.setTextViewText(R.id.ridepulse_widget_phase, phase)
            views.setTextViewText(R.id.ridepulse_widget_earnings, money(state.grossEarningsLei))
            views.setTextViewText(R.id.ridepulse_widget_net, money(state.netBeforeTaxLei))
            views.setTextViewText(R.id.ridepulse_widget_paid_km, km(state.paidKmToday) + " cu pasager")
            views.setTextViewText(R.id.ridepulse_widget_deadhead_km, km(state.deadheadKmToday) + " în gol")
            val dashboard = Intent(context, RidePulseDashboardActivity::class.java)
            views.setOnClickPendingIntent(
                R.id.ridepulse_widget_open,
                PendingIntent.getActivity(context, widgetId, dashboard, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            views.setOnClickPendingIntent(R.id.ridepulse_widget_uber, launchPending(context, RidePulseIntents.UBER, widgetId * 10 + 1))
            views.setOnClickPendingIntent(R.id.ridepulse_widget_bolt, launchPending(context, RidePulseIntents.BOLT, widgetId * 10 + 2))
            views.setOnClickPendingIntent(R.id.ridepulse_widget_waze, launchPending(context, RidePulseIntents.WAZE, widgetId * 10 + 3))
            manager.updateAppWidget(widgetId, views)
        }

        private fun launchPending(context: Context, packageName: String, requestCode: Int): PendingIntent {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(context, RidePulseDashboardActivity::class.java)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, requestCode, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
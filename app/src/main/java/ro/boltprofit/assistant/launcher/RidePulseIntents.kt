package ro.boltprofit.assistant.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityManager

object RidePulseIntents {
    const val UBER = "com.ubercab.driver"
    const val BOLT = "ee.mtakso.driver"
    const val WAZE = "com.waze"

    enum class TripleTilingResult { UNSUPPORTED_ON_STANDARD_ANDROID, APP_MISSING }

    fun launch(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun launchUberBoltSplit(activity: Activity): Boolean = launchSplit(activity, UBER, BOLT)
    fun launchUberWazeSplit(activity: Activity): Boolean = launchSplit(activity, UBER, WAZE)
    fun launchBoltWazeSplit(activity: Activity): Boolean = launchSplit(activity, BOLT, WAZE)

    /**
     * Three side-by-side/stacked app windows are not available through Android's public
     * multi-window API on standard Pixel firmware. Freeform bounds are only a request and
     * do not enable a third window, so don't report a false success.
     */
    fun launchTripleTiling(activity: Activity): TripleTilingResult {
        val packages = listOf(UBER, BOLT, WAZE)
        return if (packages.any { activity.packageManager.getLaunchIntentForPackage(it) == null }) {
            TripleTilingResult.APP_MISSING
        } else {
            // Standard Android/Pixel split-screen has two stages only. Do not send three
            // freeform bounds that the window manager is free to ignore.
            TripleTilingResult.UNSUPPORTED_ON_STANDARD_ANDROID
        }
    }

    private fun launchSplit(activity: Activity, primaryPackage: String, secondaryPackage: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val primary = activity.packageManager.getLaunchIntentForPackage(primaryPackage) ?: return false
        val secondary = activity.packageManager.getLaunchIntentForPackage(secondaryPackage) ?: return false

        return try {
            // Android's supported app-pair mechanism is LAUNCH_ADJACENT + NEW_TASK.
            // Start the first driver app, then request the second in the adjacent pane.
            // On Android 12L+ the system can enter split-screen from a full-screen task.
            secondary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            activity.startActivity(secondary)
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    activity.startActivity(primary)
                } catch (_: Exception) {
                    // The system may deny adjacent launch on OEM builds; the first app
                    // remains open and Android keeps control of the multi-window decision.
                }
            }, 500L)
            true
        } catch (_: Exception) {
            false
        }
    }


}

package ro.boltprofit.assistant.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

object RidePulseIntents {
    const val UBER = "com.ubercab.driver"
    const val BOLT = "ee.mtakso.driver"
    const val WAZE = "com.waze"

    enum class TripleTilingResult { LAUNCHED, FREEFORM_DISABLED, APP_MISSING, FAILED }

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
     * Three independent app windows are not supported by Android's standard split-screen API.
     * On devices with freeform windowing enabled, request three separate task bounds:
     * Uber and Bolt share the upper half; Waze occupies the lower half.
     */
    fun launchTripleTiling(activity: Activity): TripleTilingResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !isFreeformEnabled(activity)) {
            return TripleTilingResult.FREEFORM_DISABLED
        }

        val packages = listOf(UBER, BOLT, WAZE)
        val intents = packages.map { activity.packageManager.getLaunchIntentForPackage(it) }
        if (intents.any { it == null }) return TripleTilingResult.APP_MISSING

        return try {
            val size = Point()
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay.getRealSize(size)
            val width = size.x
            val height = size.y
            if (width < 2 || height < 2) return TripleTilingResult.FAILED

            val topHeight = (height * 0.54f).toInt()
            val halfWidth = width / 2
            val bounds = listOf(
                Rect(0, 0, halfWidth, topHeight),
                Rect(halfWidth, 0, width, topHeight),
                Rect(0, topHeight, width, height)
            )

            val handler = Handler(Looper.getMainLooper())
            intents.forEachIndexed { index, intent ->
                intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                val options = ActivityOptions.makeBasic().setLaunchBounds(bounds[index])
                handler.postDelayed({
                    try {
                        activity.startActivity(intent, options.toBundle())
                    } catch (_: Exception) {
                        // The OS or target app may reject freeform launch despite the developer flag.
                    }
                }, index * 350L)
            }
            TripleTilingResult.LAUNCHED
        } catch (_: Exception) {
            TripleTilingResult.FAILED
        }
    }

    private fun isFreeformEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return try {
            Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) == 1
        } catch (_: Exception) {
            false
        }
    }

    private fun launchSplit(activity: Activity, firstPackage: String, secondPackage: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val first = activity.packageManager.getLaunchIntentForPackage(firstPackage) ?: return false
        val second = activity.packageManager.getLaunchIntentForPackage(secondPackage) ?: return false
        return try {
            first.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
            second.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(first)
            activity.startActivity(second)
            true
        } catch (_: Exception) { false }
    }
}

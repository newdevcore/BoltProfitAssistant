package ro.boltprofit.assistant.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager

object RidePulseIntents {
    const val UBER = "com.ubercab.driver"
    const val BOLT = "ee.mtakso.driver"
    const val WAZE = "com.waze"

    enum class TripleTilingResult { UNSUPPORTED_ON_STANDARD_ANDROID, FREEFORM_DISABLED, APP_MISSING, FAILED }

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
        if (packages.any { activity.packageManager.getLaunchIntentForPackage(it) == null }) {
            return TripleTilingResult.APP_MISSING
        }
        val freeform = try {
            Settings.Global.getInt(activity.contentResolver, "enable_freeform_support", 0) == 1
        } catch (_: Exception) { false }
        return if (freeform) TripleTilingResult.FAILED
        else TripleTilingResult.UNSUPPORTED_ON_STANDARD_ANDROID
    }

    private fun launchSplit(activity: Activity, primaryPackage: String, secondaryPackage: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val primary = activity.packageManager.getLaunchIntentForPackage(primaryPackage) ?: return false
        val secondary = activity.packageManager.getLaunchIntentForPackage(secondaryPackage) ?: return false
        if (!isRidePulseAccessibilityEnabled(activity)) return false

        return try {
            // Put the secondary app into Recents first. Launch the primary app last so Android's
            // split-screen docking action applies to it, then the accessibility service selects
            // the already-running secondary task from the system task switcher.
            secondary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(secondary)
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    activity.startActivity(primary)
                    Handler(Looper.getMainLooper()).postDelayed({
                        activity.sendBroadcast(
                            Intent("ro.boltprofit.assistant.action.START_APP_PAIR")
                                .setPackage(activity.packageName)
                                .putExtra("secondary_package", secondaryPackage)
                        )
                    }, 900L)
                } catch (_: Exception) { }
            }, 550L)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isRidePulseAccessibilityEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                info.resolveInfo.serviceInfo.packageName == context.packageName &&
                    info.resolveInfo.serviceInfo.name.endsWith("BoltAccessibilityService")
            }
    }
}

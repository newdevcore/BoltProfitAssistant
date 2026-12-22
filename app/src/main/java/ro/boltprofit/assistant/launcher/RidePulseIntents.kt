package ro.boltprofit.assistant.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build

object RidePulseIntents {
    const val UBER = "com.ubercab.driver"
    const val BOLT = "ee.mtakso.driver"
    const val WAZE = "com.waze"

    fun launch(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun launchRideAppsSplit(activity: Activity): Boolean = launchSplit(activity, UBER, BOLT)
    fun launchNavigationSplit(activity: Activity, activeProvider: String): Boolean =
        launchSplit(activity, WAZE, activeProvider)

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

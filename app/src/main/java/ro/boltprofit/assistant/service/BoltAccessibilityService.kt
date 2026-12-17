package ro.boltprofit.assistant.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.util.Log
import ro.boltprofit.assistant.core.BoltOfferParser

class BoltAccessibilityService : AccessibilityService() {
    private var lastFingerprint: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "Accessibility service connected; monitoring $BOLT_PACKAGE")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val sourcePackage = event.packageName?.toString()
        if (sourcePackage != BOLT_PACKAGE) return

        val text = buildString { collectText(rootInActiveWindow, this) }
        if (text.isBlank()) {
            Log.d(TAG, "Bolt event received but accessibility tree contained no text")
            return
        }

        val fingerprint = text.hashCode().toString()
        if (fingerprint == lastFingerprint) return
        lastFingerprint = fingerprint

        val offer = BoltOfferParser.parse(text)
        if (offer == null) {
            Log.d(TAG, "Bolt text received, but no complete fare offer could be parsed")
            return
        }

        Log.i(TAG, "Bolt offer parsed; showing profitability overlay")
        OfferOverlay.show(this, offer, text)
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }

    override fun onInterrupt() = Unit

    companion object {
        const val BOLT_PACKAGE = "ee.mtakso.driver"
        private const val TAG = "BoltProfitAssistant"
    }
}
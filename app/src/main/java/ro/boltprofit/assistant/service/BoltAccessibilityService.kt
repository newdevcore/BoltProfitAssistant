package ro.boltprofit.assistant.service
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import ro.boltprofit.assistant.core.BoltOfferParser
class BoltAccessibilityService : AccessibilityService() {
    private var lastFingerprint: String = ""
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != BOLT_PACKAGE) return
        val text = buildString { collectText(rootInActiveWindow, this) }
        if (text.isBlank()) return
        val fingerprint = text.hashCode().toString()
        if (fingerprint == lastFingerprint) return
        lastFingerprint = fingerprint
        val offer = BoltOfferParser.parse(text) ?: return
        OfferOverlay.show(this, offer, text)
    }
    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder) {
        if (node == null) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.append(it).append('\n') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out)
    }
    override fun onInterrupt() = Unit
    companion object { const val BOLT_PACKAGE = "ee.mtakso.client" }
}
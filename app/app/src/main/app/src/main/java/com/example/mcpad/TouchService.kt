package com.example.mcpad

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class TouchService : AccessibilityService() {
    companion object { var instance: TouchService? = null }

    private class Finger(val id: String, val x: Float, val y: Float) {
        var held = true
        var stroke: StrokeDescription? = null
    }
    private val fingers = mutableListOf<Finger>()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() = releaseAll()

    fun press(id: String, points: List<PointF>, hold: Boolean = true) {
        points.forEach { p -> fingers += Finger(id, p.x, p.y).apply { held = hold } }
        pump()
    }
    fun release(id: String) { fingers.filter { it.id == id }.forEach { it.held = false }; pump() }
    fun releaseAll() { fingers.forEach { it.held = false }; pump() }

    // All active fingers share one gesture, sent in 40 ms continued segments.
    private fun pump() {
        if (busy || fingers.isEmpty()) return
        val sent = fingers.take(GestureDescription.getMaxStrokeCount())
        val gesture = GestureDescription.Builder()
        sent.forEach { f ->
            val p = Path().apply { moveTo(f.x, f.y) }
            val s = f.stroke?.continueStroke(p, 0, 40, f.held) ?: StrokeDescription(p, 0, 40, f.held)
            f.stroke = s
            gesture.addStroke(s)
        }
        busy = true
        val callback = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) {
                busy = false
                fingers.removeAll { it.stroke?.willContinue() == false }
                pump()
            }
            override fun onCancelled(g: GestureDescription?) = retry()
        }
        if (!dispatchGesture(gesture.build(), callback, main)) retry()
    }

    // Android cancels injected gestures on some real touches: press held fingers again.
    private fun retry() {
        fingers.removeAll { !it.held }
        fingers.forEach { it.stroke = null }
        busy = true
        main.postDelayed({ busy = false; pump() }, 30)
    }
}

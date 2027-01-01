package com.example.mcpad

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import java.io.File
import kotlin.math.*

val BUTTONS = linkedMapOf("up" to "▲", "down" to "▼", "left" to "◀", "right" to "▶",
    "jump" to "⤒", "sneak" to "⤓", "inv" to "E", "eye" to "👁", "swap" to "F", "rc" to "RC")
val SMALL = setOf("inv", "eye", "swap", "rc")

// Default centres as fractions of a landscape screen.
private val DEFAULTS = mapOf("up" to (.16f to .49f), "down" to (.16f to .89f), "left" to (.07f to .69f),
    "right" to (.25f to .69f), "sneak" to (.16f to .69f), "jump" to (.89f to .76f), "rc" to (.81f to .80f),
    "inv" to (.93f to .21f), "eye" to (.93f to .36f), "swap" to (.93f to .51f))

class OverlayService : Service() {
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val prefs by lazy { getSharedPreferences("pad", MODE_PRIVATE) }
    private val buttons = mutableMapOf<String, View>()
    private val targets = mutableMapOf<String, View>()
    private val others = mutableListOf<View>()
    private var editing = true
    private var selected = "up"

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("pad", "Overlay", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "pad").setContentTitle("MCPad running")
            .setSmallIcon(android.R.drawable.ic_media_play).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        editing = true
        build()
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun clear() {
        TouchService.instance?.releaseAll()
        (buttons.values + targets.values + others).forEach { wm.removeView(it) }
        buttons.clear(); targets.clear(); others.clear()
    }

    private fun icon(label: String): Bitmap {
        val b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint()
        p.color = Color.DKGRAY; c.drawRect(0f, 0f, 32f, 32f, p)
        p.color = Color.GRAY; c.drawRect(2f, 2f, 30f, 30f, p)
        p.color = Color.LTGRAY; c.drawRect(2f, 2f, 30f, 26f, p)
        p.color = Color.BLACK; p.textSize = 14f; p.textAlign = Paint.Align.CENTER
        c.drawText(label, 16f, 20f, p)
        return b
    }

    private fun image(id: String): Bitmap {
        val path = File(filesDir, "$id.png").path
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        o.inSampleSize = max(1, max(o.outWidth, o.outHeight) / 512)
        o.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(path, o) ?: icon(BUTTONS.getValue(id))
    }

    private fun picture(bmp: Bitmap) = ImageView(this).apply {
        setImageDrawable(BitmapDrawable(resources, bmp).apply { isFilterBitmap = false })
    }

    private fun params(w: Int, h: Int): WindowManager.LayoutParams {
        // No FLAG_SECURE, on purpose.
        val lp = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return lp
    }

    @Suppress("DEPRECATION")
    private fun build() {
        clear()
        val m = DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }
        val w = max(m.widthPixels, m.heightPixels)
        val h = min(m.widthPixels, m.heightPixels)
        BUTTONS.keys.forEachIndexed { n, id ->
            val d = DEFAULTS.getValue(id)
            val size = dp(prefs.getInt("${id}_size", if (id in SMALL) 48 else 64))
            val v = picture(image(id))
            v.alpha = prefs.getInt("${id}_alpha", 70) / 100f
            place(id, v, size, size, d.first * w, d.second * h)
            buttons[id] = v
            // F uses the Sneak and Jump targets, so it has none of its own.
            if (editing && id != "swap") {
                val t = picture(icon("⌖" + BUTTONS.getValue(id)))
                place("${id}_t", t, dp(40), dp(40), w * .3f + n % 5 * dp(48), h * .25f + n / 5 * dp(48))
                targets[id] = t
            }
        }
        val toggle = TextView(this).apply {
            text = if (editing) "✓ DONE" else "✎ EDIT"
            gravity = Gravity.CENTER; setTextColor(Color.WHITE); setBackgroundColor(0xAA000000.toInt())
        }
        place("toggle", toggle, dp(90), dp(36), w * .5f, dp(22).toFloat())
        others += toggle
        if (editing) sizePanel(w)
    }

    private fun sizePanel(w: Int) {
        val row = LinearLayout(this)
        fun button(label: String, delta: Int) = row.addView(Button(this).apply {
            text = label
            setOnClickListener { resize(delta) }
        })
        button("- SIZE", -4)
        button("+ SIZE", 4)
        val lp = params(-2, -2)
        lp.x = w / 2 - dp(100); lp.y = dp(46)
        wm.addView(row, lp)
        others += row
    }

    private fun resize(delta: Int) {
        val v = buttons[selected] ?: return
        val size = (prefs.getInt("${selected}_size", if (selected in SMALL) 48 else 64) + delta).coerceIn(32, 160)
        val lp = v.layoutParams as WindowManager.LayoutParams
        val shift = (lp.width - dp(size)) / 2
        lp.x += shift; lp.y += shift; lp.width = dp(size); lp.height = dp(size)
        wm.updateViewLayout(v, lp)
        prefs.edit().putInt("${selected}_size", size).putInt("${selected}_x", lp.x)
            .putInt("${selected}_y", lp.y).apply()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun place(key: String, v: View, width: Int, height: Int, cx: Float, cy: Float) {
        val lp = params(width, height)
        lp.x = prefs.getInt("${key}_x", (cx - width / 2).toInt())
        lp.y = prefs.getInt("${key}_y", (cy - height / 2).toInt())
        var dx = 0f
        var dy = 0f
        var moved = false
        v.setOnTouchListener { _, e ->
            val play = !editing && key != "toggle"
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX - lp.x; dy = e.rawY - lp.y; moved = false
                    if (play && key != "swap") inject(key, listOf(key), true)
                }
                MotionEvent.ACTION_MOVE -> if (editing) {
                    val x = (e.rawX - dx).toInt()
                    val y = (e.rawY - dy).toInt()
                    if (moved || abs(x - lp.x) + abs(y - lp.y) > dp(6)) {
                        moved = true; lp.x = x; lp.y = y
                        wm.updateViewLayout(v, lp)
                        prefs.edit().putInt("${key}_x", x).putInt("${key}_y", y).apply()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val tapped = e.actionMasked == MotionEvent.ACTION_UP && !moved
                    if (play) {
                        if (key != "swap") TouchService.instance?.release(key)
                        else if (tapped) inject(key, listOf("sneak", "jump"), false)
                    } else if (tapped && key == "toggle") v.post { toggle() }
                    else if (tapped && key in BUTTONS) {
                        selected = key
                        Toast.makeText(this, "Resizing ${BUTTONS[key]}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            true
        }
        wm.addView(v, lp)
    }

    private fun inject(id: String, from: List<String>, hold: Boolean) {
        val points = from.map { PointF(prefs.getFloat("${it}_tx", -1f), prefs.getFloat("${it}_ty", -1f)) }
        if (points.all { it.x >= 0 && it.y >= 0 }) TouchService.instance?.press(id, points, hold)
    }

    private fun screenRect(v: View): Rect {
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        return Rect(at[0], at[1], at[0] + v.width, at[1] + v.height)
    }

    private fun toggle() {
        if (editing) {
            val error = when {
                TouchService.instance == null -> "Enable the accessibility service first"
                // A touch injected under an overlay button would hit the overlay, not the game.
                targets.values.any { t ->
                    val r = screenRect(t)
                    (buttons.values + others.first()).any { screenRect(it).contains(r.centerX(), r.centerY()) }
                } -> "Move every ⌖ out from under the overlay buttons"
                else -> null
            }
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                return
            }
            val edit = prefs.edit()
            targets.forEach { (id, t) ->
                val r = screenRect(t)
                edit.putFloat("${id}_tx", r.exactCenterX()).putFloat("${id}_ty", r.exactCenterY())
            }
            edit.apply()
        }
        editing = !editing
        build()
    }

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }
}

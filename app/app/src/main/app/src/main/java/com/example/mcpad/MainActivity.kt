package com.example.mcpad

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import java.io.File

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("pad", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 24) }
        fun button(text: String, action: () -> Unit) =
            list.addView(Button(this).apply { this.text = text; setOnClickListener { action() } })

        button("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button("2. Enable accessibility service") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("3. Start / apply overlay") {
            if (Settings.canDrawOverlays(this)) startForegroundService(Intent(this, OverlayService::class.java))
            else Toast.makeText(this, "Do step 1 first", Toast.LENGTH_SHORT).show()
        }
        button("Stop overlay") { stopService(Intent(this, OverlayService::class.java)) }
        button("Reset positions") {
            val e = prefs.edit()
            prefs.all.keys.filter { it.endsWith("_x") || it.endsWith("_y") }.forEach { e.remove(it) }
            e.apply()
        }

        BUTTONS.entries.forEachIndexed { n, (id, label) ->
            list.addView(TextView(this).apply { text = "$label  ($id)"; textSize = 20f })
            button("Choose PNG") {
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/png")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                startActivityForResult(pick, n)
            }
            button("Default icon") { File(filesDir, "$id.png").delete() }
            fun slider(name: String, key: String, lo: Int, hi: Int, def: Int) {
                list.addView(TextView(this).apply { text = name })
                list.addView(SeekBar(this).apply {
                    min = lo; max = hi; progress = prefs.getInt(key, def)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                            if (user) prefs.edit().putInt(key, v).apply()
                        }
                        override fun onStartTrackingTouch(s: SeekBar) {}
                        override fun onStopTrackingTouch(s: SeekBar) {}
                    })
                })
            }
            slider("Size", "${id}_size", 32, 160, if (id in listOf("inv", "eye", "swap", "rc")) 48 else 64)
            slider("Opacity %", "${id}_alpha", 15, 100, 70)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(list) })
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        val id = BUTTONS.keys.elementAt(request)
        contentResolver.openInputStream(uri)?.use { input ->
            File(filesDir, "$id.png").outputStream().use { input.copyTo(it) }
        }
        Toast.makeText(this, "Saved. Tap Start / apply overlay.", Toast.LENGTH_SHORT).show()
    }
}

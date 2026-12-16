package com.example.fnfpad

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private class Lane(val label: String, val code: Int, val color: Int)
    private class PadSet(val name: String, val lanes: List<Lane>)

    private val purple = 0xFFC24B99.toInt()
    private val blue = 0xFF00E5FF.toInt()
    private val green = 0xFF12FA05.toInt()
    private val red = 0xFFF9393F.toInt()

    // Kode HID: A=04 D=07 F=09 J=0D K=0E S=16 W=1A, Enter=28, kanan=4F kiri=50 bawah=51 atas=52
    private val sets = listOf(
        PadSet("WASD", listOf(Lane("A", 0x04, purple), Lane("S", 0x16, blue), Lane("W", 0x1A, green), Lane("D", 0x07, red))),
        PadSet("DFJK", listOf(Lane("D", 0x07, purple), Lane("F", 0x09, blue), Lane("J", 0x0D, green), Lane("K", 0x0E, red))),
        PadSet("PANAH", listOf(Lane("←", 0x50, purple), Lane("↓", 0x51, blue), Lane("↑", 0x52, green), Lane("→", 0x4F, red)))
    )

    private lateinit var pads: LinearLayout
    private lateinit var switchBtn: TextView
    private lateinit var status: TextView
    private var idx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        idx = getSharedPreferences("fnfpad", MODE_PRIVATE).getInt("layout", 0).coerceIn(0, sets.size - 1)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(0xFF0D0D14.toInt())
        root.setPadding(dp(12), dp(6), dp(12), dp(10))
        root.isMotionEventSplittingEnabled = true

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL

        switchBtn = chip("")
        switchBtn.setOnClickListener { nextLayout() }
        val sp = LinearLayout.LayoutParams(-2, -2)
        sp.rightMargin = dp(8)
        bar.addView(switchBtn, sp)

        val enter = chip("ENTER")
        bindKey(enter, 0x28, 0xFF424A5A.toInt(), 0xFF8892A6.toInt(), 10)
        val ep = LinearLayout.LayoutParams(-2, -2)
        ep.rightMargin = dp(8)
        bar.addView(enter, ep)

        status = TextView(this)
        status.textSize = 12f
        status.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        status.setPadding(dp(8), dp(8), dp(4), dp(8))
        status.setOnClickListener { showMenu() }
        bar.addView(status, LinearLayout.LayoutParams(0, -2, 1f))

        root.addView(bar, LinearLayout.LayoutParams(-1, -2))

        pads = LinearLayout(this)
        pads.orientation = LinearLayout.HORIZONTAL
        pads.isMotionEventSplittingEnabled = true
        val pp = LinearLayout.LayoutParams(-1, 0, 1f)
        pp.topMargin = dp(6)
        root.addView(pads, pp)

        setContentView(root)
        buildPads()

        HidKeyboard.onChange = { runOnUiThread { refreshStatus() } }
        refreshStatus()

        val need = missingPerms()
        if (need.isEmpty()) HidKeyboard.start(this) else requestPermissions(need, 1)
    }

    override fun onResume() {
        super.onResume()
        buildPads()
        if (missingPerms().isEmpty()) HidKeyboard.start(this)
        refreshStatus()
    }

    override fun onPause() {
        HidKeyboard.releaseAll()
        super.onPause()
    }

    override fun onDestroy() {
        HidKeyboard.onChange = null
        if (isFinishing) HidKeyboard.stop()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (missingPerms().isEmpty()) {
            HidKeyboard.start(this)
        } else {
            HidKeyboard.statusText = "Izin Bluetooth ditolak"
            refreshStatus()
        }
    }

    private fun missingPerms(): Array<String> {
        if (Build.VERSION.SDK_INT < 31) return emptyArray()
        return arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .toTypedArray()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, r: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(r).toFloat()
        return d
    }

    private fun dim(c: Int): Int =
        Color.rgb(Color.red(c) * 45 / 100, Color.green(c) * 45 / 100, Color.blue(c) * 45 / 100)

    private fun chip(t: String): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = 16f
        v.setTextColor(Color.WHITE)
        v.typeface = Typeface.DEFAULT_BOLD
        v.gravity = Gravity.CENTER
        v.setPadding(dp(16), dp(8), dp(16), dp(8))
        v.background = shape(0xFF2B3347.toInt(), 10)
        return v
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindKey(v: TextView, code: Int, idle: Int, down: Int, radius: Int) {
        v.background = shape(idle, radius)
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.background = shape(down, radius)
                    HidKeyboard.press(code)
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.background = shape(idle, radius)
                    HidKeyboard.release(code)
                }
            }
            true
        }
    }

    private fun buildPads() {
        HidKeyboard.releaseAll()
        pads.removeAllViews()
        val s = sets[idx]
        switchBtn.text = "⇄  " + s.name
        for (lane in s.lanes) {
            val v = TextView(this)
            v.text = lane.label
            v.textSize = 44f
            v.typeface = Typeface.DEFAULT_BOLD
            v.gravity = Gravity.CENTER
            v.setTextColor(Color.WHITE)
            bindKey(v, lane.code, dim(lane.color), lane.color, 16)
            val lp = LinearLayout.LayoutParams(0, -1, 1f)
            lp.setMargins(dp(4), 0, dp(4), 0)
            pads.addView(v, lp)
        }
    }

    private fun nextLayout() {
        idx = (idx + 1) % sets.size
        getSharedPreferences("fnfpad", MODE_PRIVATE).edit().putInt("layout", idx).apply()
        buildPads()
    }

    private fun refreshStatus() {
        status.text = HidKeyboard.statusText
        status.setTextColor(if (HidKeyboard.isConnected()) 0xFF69F0AE.toInt() else 0xFFFFD740.toInt())
    }

    private fun showMenu() {
        val items = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        items.add("👁  Jadikan terlihat (2 menit) agar bisa dipasangkan")
        actions.add({
            try {
                startActivity(
                    Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                )
            } catch (_: Throwable) {
            }
        })
        if (HidKeyboard.isConnected()) {
            items.add("Putuskan sambungan")
            actions.add({ HidKeyboard.disconnect() })
        }
        for (d in HidKeyboard.bonded()) {
            items.add("Hubungkan ke " + HidKeyboard.nameOf(d))
            actions.add({ HidKeyboard.connect(d) })
        }
        AlertDialog.Builder(this)
            .setTitle("Bluetooth")
            .setItems(items.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("Tutup", null)
            .show()
    }
}

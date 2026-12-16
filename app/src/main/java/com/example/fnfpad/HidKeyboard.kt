package com.example.fnfpad

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

@SuppressLint("MissingPermission")
object HidKeyboard {
    @Volatile var statusText = "Memulai..."
    var onChange: (() -> Unit)? = null
    var adapter: BluetoothAdapter? = null

    private var appCtx: Context? = null
    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var registered = false
    private var started = false
    private val pressed = LinkedHashSet<Int>()

    // Deskriptor keyboard HID standar (Report ID 1, 8 byte: modifier, reserved, 6 tombol)
    private val DESC: ByteArray = intArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
        0xC0
    ).map { it.toByte() }.toByteArray()

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidKeyboard.registered = registered
            updateStatus()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device
            } else if (state == BluetoothProfile.STATE_DISCONNECTED && device == host) {
                host = null
                pressed.clear()
            }
            updateStatus()
        }
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hid = proxy as? BluetoothHidDevice
                register()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hid = null
                host = null
                registered = false
                statusText = "Layanan keyboard Bluetooth terputus"
                notifyChange()
            }
        }
    }

    private fun notifyChange() {
        onChange?.invoke()
    }

    fun isConnected(): Boolean = host != null

    fun hostName(): String = try {
        host?.name ?: "perangkat"
    } catch (_: Throwable) {
        "perangkat"
    }

    fun nameOf(d: BluetoothDevice): String = try {
        d.name ?: d.address
    } catch (_: Throwable) {
        d.address
    }

    fun bonded(): List<BluetoothDevice> = try {
        adapter?.bondedDevices?.toList() ?: emptyList()
    } catch (_: Throwable) {
        emptyList()
    }

    private fun updateStatus() {
        statusText = when {
            host != null -> "● Terhubung ke " + hostName()
            registered -> "○ Siap, belum terhubung (ketuk di sini)"
            else -> "Mendaftar sebagai keyboard..."
        }
        notifyChange()
    }

    fun start(ctx: Context) {
        if (started) return
        appCtx = ctx.applicationContext
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val ad = bm.adapter
        adapter = ad
        if (ad == null) {
            statusText = "HP ini tidak punya Bluetooth"
            notifyChange()
            return
        }
        if (!ad.isEnabled) {
            statusText = "Nyalakan Bluetooth dulu, lalu buka ulang aplikasi"
            notifyChange()
            return
        }
        val ok = try {
            ad.getProfileProxy(ctx, serviceListener, BluetoothProfile.HID_DEVICE)
        } catch (t: Throwable) {
            false
        }
        if (!ok) {
            statusText = "HP ini tidak mendukung mode keyboard Bluetooth"
            notifyChange()
            return
        }
        started = true
        statusText = "Menyiapkan..."
        notifyChange()
    }

    private fun register() {
        val h = hid ?: return
        val c = appCtx ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "FNF Pad", "Keyboard FNF", "FNF Pad", BluetoothHidDevice.SUBCLASS1_KEYBOARD, DESC
        )
        val ok = try {
            h.registerApp(sdp, null, null, c.mainExecutor, callback)
        } catch (t: Throwable) {
            false
        }
        if (!ok) {
            statusText = "Gagal mendaftar sebagai keyboard (HP mungkin tidak mendukung)"
            notifyChange()
        }
    }

    fun connect(d: BluetoothDevice) {
        try {
            hid?.connect(d)
        } catch (_: Throwable) {
        }
    }

    fun disconnect() {
        val d = host ?: return
        try {
            hid?.disconnect(d)
        } catch (_: Throwable) {
        }
    }

    fun press(code: Int) {
        if (pressed.add(code)) send()
    }

    fun release(code: Int) {
        if (pressed.remove(code)) send()
    }

    fun releaseAll() {
        if (pressed.isNotEmpty()) {
            pressed.clear()
            send()
        }
    }

    private fun send() {
        val h = hid ?: return
        val d = host ?: return
        val r = ByteArray(8)
        var i = 2
        for (k in pressed) {
            if (i < 8) {
                r[i] = k.toByte()
                i++
            }
        }
        try {
            h.sendReport(d, 1, r)
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        try {
            hid?.unregisterApp()
        } catch (_: Throwable) {
        }
        try {
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (_: Throwable) {
        }
        hid = null
        host = null
        registered = false
        started = false
        pressed.clear()
    }
}

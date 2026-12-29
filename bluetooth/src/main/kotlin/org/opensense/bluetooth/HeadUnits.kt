package org.opensense.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Finds the car among devices already connected for calls, the way the original app does. */
object HeadUnits {
    private val NAMES = setOf("MAHINDRA", "XUV500")

    fun permitted(context: Context) = Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** A name is a hint about which device to try, not proof of what it is. */
    @SuppressLint("MissingPermission")
    fun isHeadUnit(context: Context, device: BluetoothDevice): Boolean = permitted(context) &&
        try { device.name?.trim()?.uppercase() in NAMES } catch (_: SecurityException) { false }

    /** Calls [found] once, on the main thread, if a head unit is connected for calls right now. */
    @SuppressLint("MissingPermission")
    fun findConnected(context: Context, found: (BluetoothDevice) -> Unit) {
        if (!permitted(context)) return
        val app = context.applicationContext
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        try {
            adapter.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    val car = try { proxy.connectedDevices.firstOrNull { isHeadUnit(app, it) } } catch (_: SecurityException) { null }
                    adapter.closeProfileProxy(profile, proxy)
                    car?.let(found)
                }
                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.HEADSET)
        } catch (_: SecurityException) { /* permission revoked */ }
    }
}

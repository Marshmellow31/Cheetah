package org.opensense.app.vehicle

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChangedBy
import org.opensense.app.MainActivity
import org.opensense.app.R
import org.opensense.core.protocol.ClimateSwitch
import org.opensense.core.session.VehicleLink
import org.opensense.core.session.VehicleLinkState

/** Keeps the car connection alive while the screen is off or another app is open. Stops itself with the connection. */
class VehicleService : Service() {
    companion object {
        private const val CHANNEL = "vehicle-connection"
        private const val NOTIFICATION = 7002
        private const val DISCONNECT = "DISCONNECT"; private const val COOLER = "COOLER"; private const val WARMER = "WARMER"; private const val REAR = "REAR"
        fun start(context: Context) {
            // Android can refuse a start from the background. The connection then lasts as long as the app does.
            runCatching { context.startForegroundService(Intent(context, VehicleService::class.java)) }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val hub = VehicleHub.get(this)
        if (intent?.action == DISCONNECT) { hub.disconnect(); if (!watching) stopSelf(); return START_NOT_STICKY }
        // Buttons of the notification. An old notification may still be pressed after the car has gone.
        if (intent?.action == COOLER || intent?.action == WARMER || intent?.action == REAR) {
            if (watching) when (intent.action) { COOLER -> hub.actions.warmer(-.5); WARMER -> hub.actions.warmer(.5); else -> hub.connection.state.value.vehicle.climate?.rear?.let { hub.actions.switch(ClimateSwitch.REAR, !it) } } else stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Car connection", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val shown = try {
            val first = notification(hub.connection.state.value)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(NOTIFICATION, first)
            true
        } catch (_: Exception) { false } // Bluetooth permission was withdrawn, or Android refused the start
        if (!shown) { stopSelf(); return START_NOT_STICKY }
        if (!watching) {
            watching = true
            scope.launch {
                hub.connection.state.distinctUntilChangedBy { listOf(it.link, it.message, it.vehicle.range, told(it)) }.collect { state ->
                    if (state.inProgress) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state))
                    else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
                }
            }
        }
        return START_NOT_STICKY
    }
    /** What is set now, in one line. */
    private fun told(state: VehicleLinkState) = state.vehicle.let { v -> val a = v.climate; val m = v.media
        listOfNotNull(a?.target?.let { "%.1f°".format(it) }, a?.fanLevel?.let { if (it == 0) "fan off" else "fan $it" }, if (m?.onRadio == true) m.station?.let { "$it FM" } else m?.title?.takeIf { it.isNotBlank() }, "rear AC".takeIf { a?.rear == true }).joinToString(", ") }
    private fun notification(state: VehicleLinkState): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 3, Intent(this, VehicleService::class.java).setAction(DISCONNECT), flags)
        val live = state.link == VehicleLink.ACTIVE; val range = state.vehicle.range?.takeIf { live }; val told = if (live) told(state) else ""
        fun press(action: String, id: Int) = PendingIntent.getService(this, id, Intent(this, VehicleService::class.java).setAction(action), flags)
        // Android shows three buttons at most. Disconnecting is also in the app, under Connection.
        val buttons = if (live && state.vehicle.climate?.target != null) listOfNotNull("Cooler" to press(COOLER, 4), "Warmer" to press(WARMER, 5), state.vehicle.climate?.rear?.let { (if (it) "Rear AC off" else "Rear AC") to press(REAR, 6) }) else listOf("Disconnect" to stop)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(if (range != null) "Connected, $range km left" else if (live) "Connected to your car" else "Connecting to your car")
            .setContentText(told.ifEmpty { state.message }).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .apply { buttons.forEach { (label, press) -> addAction(Notification.Action.Builder(null, label, press).build()) } }.build()
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

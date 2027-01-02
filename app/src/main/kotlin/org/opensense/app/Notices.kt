package org.opensense.app

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.opensense.core.alerts.AlertKind
import org.opensense.core.alerts.CarAlert
import org.opensense.core.control.Destination
import org.opensense.core.control.LastWords

/** Every notification about the car, in one place, so their sound, wording and buttons stay consistent. */
object Notices {
    private const val URGENT = "car-urgent"; private const val NORMAL = "car-alerts"; private const val QUIET = "car-quiet"
    const val SOS = "sos"
    fun allowed(context: Context) = (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        manager(context).areNotificationsEnabled()
    fun manager(context: Context): NotificationManager = context.getSystemService(NotificationManager::class.java)
    fun channels(context: Context) = manager(context).createNotificationChannels(listOf(
        NotificationChannel(URGENT, "Tyres, engine and open doors while driving", NotificationManager.IMPORTANCE_HIGH),
        NotificationChannel(NORMAL, "Car alerts", NotificationManager.IMPORTANCE_DEFAULT),
        NotificationChannel(QUIET, "Quiet notes", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel(SOS, "SOS", NotificationManager.IMPORTANCE_HIGH).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC; setSound(null, null) }))

    private const val GARAGES = "geo:0,0?q=car+repair"; private const val REST = "geo:0,0?q=petrol+pump+with+food"
    fun open(context: Context, route: String): PendingIntent = if (route.startsWith("geo:")) PendingIntent.getActivity(context, route.hashCode(), Intent(Intent.ACTION_VIEW, android.net.Uri.parse(route)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else PendingIntent.getActivity(context, route.hashCode(),
        Intent(context, MainActivity::class.java).setAction("open:$route").putExtra("route", route).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun action(label: String, intent: PendingIntent): Notification.Action = Notification.Action.Builder(null, label, intent).build()

    /** @param moving while driving, only what is urgent makes a sound. */
    fun alert(context: Context, alert: CarAlert, moving: Boolean) {
        val (route, label) = when (alert.kind) { AlertKind.TYRE -> "tyres" to "See tyres"; AlertKind.DOOR, AlertKind.LIGHTS -> "doors" to "See doors"; AlertKind.SERVICE -> "reminderadd" to "Add a reminder"; AlertKind.RANGE -> "car" to "Open"; AlertKind.SPEED -> "drive" to "Open"; AlertKind.HEALTH -> "healthproblem:${alert.key}" to if (alert.part == null) "Open" else "See it on the car" }
        val more = if (alert.kind != AlertKind.HEALTH) emptyList() else if (alert.stop || alert.key in setOf("health-engine", "health-airbag", "health-system")) listOf("Garages nearby" to GARAGES) else if (alert.key == "health-belt" || alert.key == "health-outside") emptyList() else listOf("Add a reminder" to "reminderadd")
        post(context, "alert", alert.key.hashCode(), alert.title, alert.detail, route, if (alert.urgent) URGENT else if (moving) QUIET else NORMAL, more + (label to route))
    }
    fun clearAlert(context: Context, key: String) = manager(context).cancel("alert", key.hashCode())
    fun fillUp(context: Context, km: Int) = post(context, "fill", 1, "Filled up?", "The range went up by $km km", "fueladd", NORMAL, listOf("Add fill-up" to "fueladd"))
    fun tripDone(context: Context, id: String, text: String) = post(context, "trip", 1, "Trip saved", text, "trip:$id", QUIET, emptyList())
    fun parked(context: Context) = post(context, "parked", 1, "Parked place saved", "Tap to find your way back", "find", QUIET, emptyList())
    fun notConnected(context: Context, reason: String) = post(context, "connection", 1, "Could not connect to your car", reason, "connect", NORMAL, listOf("Try again" to "connect"))
    /** What the car said last, once the phone has left it. */
    fun left(context: Context, doors: List<String>, lamps: Boolean) {
        if (doors.isNotEmpty()) post(context, "left-door", 1, if (doors.size == 1) "${doors[0]} was open" else "${doors.size} doors were open", (if (doors.size > 1) doors.joinToString() + ". " else "") + "That was the last thing your car said before you walked away.", "find", URGENT, listOf("Find my car" to "find"), listOf("It’s closed" to NoticeReceiver.away(context, "left-door")))
        if (lamps) post(context, "left-lamps", 1, "Your lights were still on", "They can empty the battery overnight.", "find", URGENT, listOf("Find my car" to "find"), listOf("They’re off" to NoticeReceiver.away(context, "left-lamps")))
    }
    fun clearLeft(context: Context) { listOf("left-door", "left-lamps", "timer").forEach { manager(context).cancel(it, 1) } }
    fun rest(context: Context, hours: Int, aloud: Boolean) = post(context, "break", 1, "$hours hours without a break", if (aloud) "Said aloud too, so you can keep your eyes on the road." else "A short stop keeps you awake.", "drive", QUIET, listOf("Petrol and food nearby" to REST), listOf("Later" to NoticeReceiver.later(context)))
    fun clearRest(context: Context) = manager(context).cancel("break", 1)
    fun directions(context: Context, to: Destination) = post(context, "directions", 1, if (to == Destination.HOME) "Going home?" else "Going to work?", "One tap opens the way in your maps app.", "go:${to.name.lowercase()}", NORMAL, listOf("Show the way" to "go:${to.name.lowercase()}"), listOf("Not now" to NoticeReceiver.away(context, "directions")))
    fun clearDirections(context: Context) = manager(context).cancel("directions", 1)
    fun askTimer(context: Context) = post(context, "timer", 1, "How long may you park here?", "You hear from Cheetah about ten minutes before the time is up.", "find", NORMAL, emptyList(), listOf("30 min" to 30, "1 hour" to 60, "2 hours" to 120).map { (label, minutes) -> label to NoticeReceiver.timer(context, minutes) })
    fun timerSet(context: Context, until: String) = post(context, "timer", 1, "Parking until $until", "You hear from Cheetah about ten minutes before.", "find", QUIET, listOf("Find my car" to "find"), listOf("Stop the timer" to NoticeReceiver.timer(context, 0)))
    fun timerOver(context: Context, minutes: Long) = post(context, "timer", 1, if (minutes > 0) "About $minutes min of parking left" else "Your parking time is up", "Time to walk back to your car.", "find", URGENT, listOf("Find my car" to "find"))
    fun clearNotConnected(context: Context) = manager(context).cancel("connection", 1)

    private fun post(context: Context, tag: String, id: Int, title: String, text: String, route: String, channel: String, buttons: List<Pair<String, String>>, more: List<Pair<String, PendingIntent>> = emptyList()) {
        if (!allowed(context)) return
        channels(context)
        val note = Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open(context, route)).setAutoCancel(true).setOnlyAlertOnce(true).setShowWhen(true)
        buttons.forEach { (label, target) -> note.addAction(action(label, open(context, target))) }; more.forEach { (label, intent) -> note.addAction(action(label, intent)) }
        try { manager(context).notify(tag, id, note.build()) } catch (_: SecurityException) { /* switched off meanwhile */ }
    }
}

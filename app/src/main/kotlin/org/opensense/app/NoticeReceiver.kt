package org.opensense.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.opensense.app.vehicle.VehicleHub
import java.text.DateFormat
import java.util.Date

/** The buttons under a notification that do something without opening the app, and the parking timer. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AWAY -> Notices.manager(context).cancel(intent.getStringExtra("tag") ?: return, 1)
            LATER -> { VehicleHub.get(context).laterBreak(); Notices.clearRest(context) }
            TIMER -> { val minutes = intent.getIntExtra("minutes", 0); val alarm = context.getSystemService(AlarmManager::class.java); val end = System.currentTimeMillis() + minutes * 60_000L
                if (minutes == 0) { alarm.cancel(over(context, 0)); Notices.manager(context).cancel("timer", 1) }
                // Android may be up to ten minutes late without the alarm-clock permission, which Cheetah does not ask for.
                else { alarm.setWindow(AlarmManager.RTC_WAKEUP, end - 15 * 60_000L, 10 * 60_000L, over(context, end)); Notices.timerSet(context, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(end))) } }
            OVER -> Notices.timerOver(context, (intent.getLongExtra("end", 0) - System.currentTimeMillis()) / 60_000)
        }
    }
    companion object {
        private const val AWAY = "AWAY"; private const val LATER = "LATER"; private const val TIMER = "TIMER"; private const val OVER = "OVER"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private fun send(context: Context, action: String, id: Int, fill: Intent.() -> Unit = {}) = PendingIntent.getBroadcast(context, id, Intent(context, NoticeReceiver::class.java).setAction(action).apply(fill), FLAGS)
        /** Puts the notification away. */
        fun away(context: Context, tag: String) = send(context, AWAY, tag.hashCode()) { putExtra("tag", tag) }
        fun later(context: Context) = send(context, LATER, 0)
        /** Starts the parking timer; 0 stops it. */
        fun timer(context: Context, minutes: Int) = send(context, TIMER, minutes) { putExtra("minutes", minutes) }
        private fun over(context: Context, end: Long) = send(context, OVER, 0) { putExtra("end", end) }
        fun stopTimer(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(over(context, 0))
    }
}

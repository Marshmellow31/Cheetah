package org.opensense.app.sos

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.opensense.app.Notices
import org.opensense.app.R
import org.opensense.app.garage.TripService
import org.opensense.app.storage.GarageStore
import org.opensense.core.sos.*
import java.text.DateFormat
import java.util.Date

/**
 * Gets a message with the place ready for chosen people. The phone's own messages app sends it, when the user presses Send there:
 * an app from the web that may send SMS by itself is blocked by Play Protect. Runs as a service so the place is still followed with the screen off.
 */
object Sos {
    internal val mutable = MutableStateFlow(SosState())
    val state = mutable.asStateFlow()
    /** @param only the phone number of the one person to tell, or null for everyone. */
    fun start(context: Context, practice: Boolean, only: String? = null) {
        if (state.value.active) return
        context.startForegroundService(Intent(context, SosService::class.java).setAction(SosService.START).putExtra("practice", practice).putExtra("only", only))
    }
    fun cancel(context: Context) = tell(context, SosService.CANCEL)
    fun sendNow(context: Context) = tell(context, SosService.NOW)
    fun safe(context: Context) = tell(context, SosService.SAFE)
    fun reset() { if (!state.value.active) mutable.value = SosState() }
    private fun tell(context: Context, action: String) { if (state.value.active) context.startService(Intent(context, SosService::class.java).setAction(action)) }
    fun clock(time: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))
    /** What to send now: the call for help first, and after that the new place. */
    fun text(setup: SosSetup, plate: String): String = state.value.let { s -> if (s.moved && s.opened && s.place != null) SosMessages.moved(s.place!!, ::clock) else SosMessages.first(setup, s.place, plate, ::clock) }
    /** The message in the phone's own messages app, ready to send. Samsung's separates numbers with commas. */
    fun compose(numbers: List<String>, text: String): Intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + numbers.joinToString(if (Build.MANUFACTURER.equals("samsung", true)) "," else ";") { Uri.encode(it) })).putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    /** The message was handed over for these people, with the place known now. */
    fun opened(phones: Collection<String>) = mutable.update { s -> val now = System.currentTimeMillis()
        s.copy(contacts = s.contacts.map { if (it.contact.phone in phones) it.copy(openedAt = now) else it }, told = s.place, toldAt = now, moved = false) }
}

class SosService : Service(), LocationListener {
    companion object {
        const val START = "START"; const val CANCEL = "CANCEL"; const val NOW = "NOW"; const val SAFE = "SAFE"
        private const val COUNTDOWN = 10; private const val NOTIFICATION = 7003
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var setup = SosSetup(); private var plate = ""
    private var skip = false
    private var tones: ToneGenerator? = null
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> {
                // Android expects this within seconds, whatever happens next.
                if (!foreground()) { Sos.mutable.value = SosState(); stopSelf(); return START_NOT_STICKY }
                if (job == null) job = scope.launch { run(intent.getBooleanExtra("practice", false), intent.getStringExtra("only")) }
            }
            CANCEL -> if (Sos.state.value.phase == SosPhase.COUNTDOWN) finish(SosState())
            NOW -> skip = true
            SAFE -> safe()
            else -> if (job == null) stopSelf()
        }
        return START_NOT_STICKY
    }
    private suspend fun run(practice: Boolean, only: String?) {
        val data = GarageStore.get(this).snapshot(); setup = data.sos; plate = data.owner.registration
        val people = setup.contacts.filter { only == null || it.phone == only }
        if (people.isEmpty()) { finish(SosState()); return }
        Sos.mutable.value = SosState(SosPhase.COUNTDOWN, practice, COUNTDOWN, people.map { ContactStatus(it) })
        listen()
        for (left in COUNTDOWN downTo 1) {
            Sos.mutable.update { it.copy(secondsLeft = left) }; show(); alarm(left)
            repeat(10) { if (!skip) delay(100) }
            if (skip) break
        }
        Sos.mutable.update { it.copy(phase = SosPhase.RUNNING, secondsLeft = 0, startedAt = System.currentTimeMillis()) }
        // The screen opens the messages app now. From here on only the place is watched.
        while (true) {
            show(); delay(1_000)
            val state = Sos.state.value; val place = state.place ?: continue
            if (state.opened && !state.moved && (setup.autoResend || state.told == null) && SosUpdates.due(state.told, state.toldAt, state.startedAt, place, System.currentTimeMillis())) Sos.mutable.update { it.copy(moved = true) }
        }
    }
    private fun safe() { val state = Sos.state.value; if (state.phase == SosPhase.RUNNING) finish(state.copy(phase = SosPhase.SAFE)) }
    private fun finish(end: SosState) {
        job?.cancel(); job = null
        Sos.mutable.value = end
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    @SuppressLint("MissingPermission") private fun listen() {
        if (!TripService.permitted(this)) { Sos.mutable.update { it.copy(searching = false) }; return }
        val manager = getSystemService(LocationManager::class.java)
        val providers = listOfNotNull(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null)
        for (provider in providers) runCatching {
            // The last known place is better than none, as long as it is recent; its time is in the message.
            manager.getLastKnownLocation(provider)?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }?.let(::onLocationChanged)
            if (manager.isProviderEnabled(provider)) manager.requestLocationUpdates(provider, 3_000L, 0f, this, Looper.getMainLooper())
        }
    }
    override fun onLocationChanged(location: Location) {
        if (!location.hasAccuracy()) return
        val next = SosPlace(location.latitude, location.longitude, location.accuracy, location.time)
        Sos.mutable.update { s ->
            val old = s.place
            // Keep a sharp fix for a while rather than swapping it for a vague newer one.
            if (old != null && (next.time < old.time || next.accuracy > old.accuracy * 2 && next.time - old.time < 30_000)) s else s.copy(place = next, searching = false)
        }
    }
    override fun onProviderDisabled(provider: String) {}
    override fun onProviderEnabled(provider: String) {}

    private fun alarm(left: Int) {
        runCatching { (tones ?: ToneGenerator(AudioManager.STREAM_ALARM, 80).also { tones = it }).startTone(ToneGenerator.TONE_PROP_BEEP, if (left <= 3) 350 else 140) }
        runCatching {
            @Suppress("DEPRECATION") val vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator else getSystemService(Vibrator::class.java)
            vibrator.vibrate(VibrationEffect.createOneShot(if (left <= 3) 300 else 120, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
    private fun foreground(): Boolean {
        Notices.channels(this)
        val note = notification()
        val kinds = if (Build.VERSION.SDK_INT < 29) listOf(0) else listOfNotNull(ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION.takeIf { TripService.permitted(this) }, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0)
        // Without location permission Android refuses a location service; a short one still gets the message ready.
        return kinds.any { kind -> runCatching { if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION, note, kind) else startForeground(NOTIFICATION, note) }.isSuccess }
    }
    override fun onTimeout(startId: Int) { finish(Sos.state.value.copy(phase = SosPhase.SAFE)) }
    private fun show() { runCatching { Notices.manager(this).notify(NOTIFICATION, notification()) } }
    private fun notification(): Notification {
        val state = Sos.state.value
        fun button(label: String, action: String) = Notices.action(label, PendingIntent.getService(this, action.hashCode(), Intent(this, SosService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val counting = state.phase != SosPhase.RUNNING
        val title = (if (state.practice) "Practice: " else "") + if (counting) "SOS in ${state.secondsLeft}" else "SOS is running"
        val body = if (counting) "Your message opens when this reaches zero" else if (!state.opened) "Your message is ready. Open it and press Send." else if (state.moved) "You have moved. Send your new location?" else "Press Send in your messages app"
        return Notification.Builder(this, Notices.SOS).setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle(title).setContentText(body)
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setOnlyAlertOnce(true).setColor(0xFFC9372C.toInt())
            .setContentIntent(Notices.open(this, if (counting) "count" else "running"))
            .apply { if (counting) { addAction(button("Cancel", CANCEL)); addAction(button("Now", NOW)) } else {
                if (!state.practice) addAction(Notices.action(if (state.opened) "New location" else "Open message", PendingIntent.getActivity(this@SosService, 77, Sos.compose(state.contacts.map { it.contact.phone }, Sos.text(setup, plate)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)))
                addAction(button("I’m safe", SAFE)) } }.build()
    }
    override fun onDestroy() {
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }
        tones?.release(); scope.cancel()
        if (Sos.state.value.active) Sos.mutable.value = SosState()
        super.onDestroy()
    }
}

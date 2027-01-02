package org.opensense.app.vehicle

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.opensense.app.CarWidget
import org.opensense.app.NoticeReceiver
import org.opensense.app.Notices
import org.opensense.app.garage.PhoneSpeed
import org.opensense.app.garage.TripService
import org.opensense.app.storage.GarageStore
import org.opensense.app.storage.SettingsStore
import org.opensense.bluetooth.HeadUnits
import org.opensense.bluetooth.VehicleConnection
import org.opensense.core.alerts.*
import org.opensense.core.control.*
import org.opensense.core.diagnostics.DiagnosticCode
import org.opensense.core.diagnostics.DiagnosticLog
import org.opensense.core.model.HealthSetup
import org.opensense.core.protocol.MediaAction
import org.opensense.core.protocol.VehicleCommands
import org.opensense.core.session.*

/** How long each step of the present connection took, in milliseconds. */
data class LinkSteps(val startedAt: Long = 0, val bluetooth: Long? = null, val headUnit: Long? = null, val readings: Long? = null)

/** The one vehicle connection of this process, and everything that listens to it. It outlives the screen; [VehicleService] keeps it running. */
class VehicleHub private constructor(private val app: Context) {
    companion object {
        @Volatile private var instance: VehicleHub? = null
        fun get(context: Context): VehicleHub = instance ?: synchronized(this) {
            instance ?: VehicleHub(context.applicationContext).also { instance = it }
        }
        private const val FILL_UP_KM = 150
        /** A connection that returns this soon only dropped for a moment: the trip goes on. */
        private const val GONE = 60_000L; private const val READY = 60_000L
        private val SOURCE_ACTIONS = mapOf(0 to MediaAction.IPOD, 1 to MediaAction.USB, 2 to MediaAction.AUX, 3 to MediaAction.BLUETOOTH, 4 to MediaAction.RADIO, 5 to MediaAction.CD)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store = SettingsStore(app)
    val log = DiagnosticLog()
    /** What each recent connection attempt did, kept so a failure in the car can still be looked into at home. */
    val history = ConnectionHistory(app)
    val memory = CarMemory(app)
    val connection = VehicleConnection(app, scope, log, history::add)
    private val demo = DemoCar()
    private val mutableDemo = MutableStateFlow(false)
    val demoRunning = mutableDemo.asStateFlow()
    /** What the screens show: the real car, or the demo while it runs. */
    val state: StateFlow<VehicleLinkState> = combine(connection.state, demo.state, demoRunning) { real, pretend, running -> if (running) pretend else real }
        .stateIn(scope, SharingStarted.Eagerly, VehicleLinkState())
    val actions = CarActions(scope, { state.value.vehicle }, state.map { it.vehicle }, { if (demoRunning.value) demo else connection.engine })
    private val demoHealth = MutableStateFlow(HealthSetup(true, DemoCar.NORMAL))
    /** Car health as it stands for the car on screen; what the demo learns is never kept. */
    val health: StateFlow<HealthSetup> = combine(memory.health, demoHealth, demoRunning) { real, pretend, running -> if (running) pretend else real }.stateIn(scope, SharingStarted.Eagerly, memory.health.value)
    fun changeHealth(change: (HealthSetup) -> HealthSetup) { if (mutableDemo.value) demoHealth.update(change) else memory.rememberHealth(change) }
    private var demoAnswer: Job? = null
    /** @return false if no car is connected to ask. */
    fun askHealth(): Boolean { if (!mutableDemo.value) return connection.engine.askHealth()
        demoAnswer?.cancel(); demo.health(HealthAsk.ASKING); demoAnswer = scope.launch { delay(2_600); demo.health(HealthAsk.ANSWERED) }; return true }
    fun stopAskingHealth() { demoAnswer?.cancel(); if (mutableDemo.value) demo.health(HealthAsk.IDLE) else connection.engine.stopAskingHealth() }
    private val mutableSteps = MutableStateFlow(LinkSteps())
    val steps = mutableSteps.asStateFlow()
    private val startSound = StartSound { store.startSource }
    // ---- Habits: what happens by itself when you get in, drive and get out ----
    val voice = Voice(app)
    private val climateOnce = OncePerDrive(); private val directionsOnce = OncePerDrive(); private val tripOnce = OncePerDrive(); private val breaks = BreakTimer(); private val louder = SpeedVolume(VehicleCommands.MAX_VOLUME); private val lastWords = LastWords()
    private val mutableDriven = MutableStateFlow<Long?>(null)
    /** How long you have been driving, once a break is due; null otherwise. */
    val breakDue = mutableDriven.asStateFlow()
    fun laterBreak() { breaks.later(SystemClock.elapsedRealtime()); mutableDriven.value = null; Notices.clearRest(app) }
    private var ending: Job? = null
    /** This trip was started by the car and not by the user, so it also ends with the car. */
    private var ownTrip = false
    /** The user disconnected on purpose: stay off until they connect again or rejoin the car. */
    private var declined = false

    init {
        scope.launch {
            var before = VehicleLinkState()
            connection.state.collect { now -> linkChanged(before, now); before = now }
        }
        scope.launch { memory.health.collect { connection.engine.watchHealth(it.watching) } }
        scope.launch { connection.state.map { it.link == VehicleLink.ACTIVE }.distinctUntilChanged().collectLatest { if (it) watch() } }
    }
    private fun linkChanged(before: VehicleLinkState, now: VehicleLinkState) {
        val time = System.currentTimeMillis(); val steps = mutableSteps.value
        if (now.inProgress) {
            stopDemo()
            if (now.link == VehicleLink.CONNECTING && before.link != VehicleLink.CONNECTING) mutableSteps.value = LinkSteps(time)
            if (now.link != VehicleLink.CONNECTING && steps.bluetooth == null) mutableSteps.update { it.copy(bluetooth = time - it.startedAt) }
            if (now.link == VehicleLink.ACTIVE && steps.headUnit == null) mutableSteps.update { it.copy(headUnit = time - it.startedAt - (it.bluetooth ?: 0)) }
            if (now.link == VehicleLink.ACTIVE && steps.readings == null && (now.vehicle.range != null || now.vehicle.doors != null || now.vehicle.climate != null))
                mutableSteps.update { it.copy(readings = time - it.startedAt - (it.bluetooth ?: 0) - (it.headUnit ?: 0)) }
        }
        // Once a car has answered, a quiet moment later does not undo that.
        if (now.health != before.health) { if (now.health == HealthAsk.ANSWERED) memory.rememberHealth { it.copy(answered = true) } else if (now.health == HealthAsk.SILENT) memory.rememberHealth { if (it.normal != null) it else it.copy(answered = false) } }
        if (now.link == VehicleLink.ACTIVE && before.link != VehicleLink.ACTIVE) Notices.clearNotConnected(app)
        if (now.link == VehicleLink.FAILED && before.link != VehicleLink.FAILED) scope.launch { if (limits().connection) Notices.notConnected(app, now.message) }
        if (before.link == VehicleLink.ACTIVE && now.link != VehicleLink.ACTIVE) { before.vehicle.ecoSense?.let { memory.rememberDrive(it, time, store.driver) }; actions.clear() }
    }
    private suspend fun limits() = GarageStore.get(app).snapshot().warnings

    /** While connected: remember readings and raise alerts. Ends with the connection. */
    private suspend fun watch() {
        val tracker = AlertTracker(); val raised = mutableSetOf<String>()
        var fillChecked = false; var shown: Any? = null
        val from = SystemClock.elapsedRealtime(); startSound.begin(from); climateOnce.begin(from); directionsOnce.begin(from); louder.begin()
        ending?.cancel(); extra { startTrip() }; if (directionsOnce.take()) extra { offerDirections() }
        var follow: (() -> Unit)? = null; val said = mutableSetOf<String>()
        try {
            while (true) {
                PhoneSpeed.forgetOld(); val v = connection.state.value.vehicle.let { car -> PhoneSpeed.kmh.value?.let { car.copy(speed = it) } ?: car }; val now = System.currentTimeMillis(); val limits = limits()
                if (Control.SOURCE in actions.requests.value.waiting) startSound.driverChose()
                when (val step = startSound.step(v.media, SystemClock.elapsedRealtime())) {
                    is StartSound.Step.Ask -> connection.engine.askSound()
                    is StartSound.Step.Switch -> SOURCE_ACTIONS[step.source]?.let { connection.engine.media(it) }
                    null -> Unit
                }
                val habits = store.habits.value; val clock = SystemClock.elapsedRealtime()
                val usual = habits.usual
                if (habits.climate && usual != null && clock - from < READY && ClimatePreset.of(v.climate) != null && climateOnce.take()) actions.climate(usual)
                // The screens follow the speed themselves; this is for driving with the phone in a pocket.
                val want = habits.louder && mayFollow(); if (want && follow == null) follow = PhoneSpeed.follow(app) else if (!want) { follow?.invoke(); follow = null }
                louder.step(v.speed.takeIf { PhoneSpeed.kmh.value != null }, v.media, habits.louder, clock)?.let { connection.engine.volume(it) }
                lastWords.heard(v, clock)
                val rest = breaks.tick(clock, v.speed.takeIf { PhoneSpeed.kmh.value != null }) && habits.breaks
                if (rest) extra { Notices.rest(app, 2, habits.aloud); if (habits.aloud) voice.say("You have been driving for two hours. Time for a break?") }
                mutableDriven.value = if (breaks.due && habits.breaks) breaks.driven(clock) else null
                val range = v.range
                if (range != null && !fillChecked) {
                    fillChecked = true
                    val gained = memory.seen.value?.vehicle?.range?.let { range - it } ?: 0
                    if (limits.fillUp && gained >= FILL_UP_KM) Notices.fillUp(app, gained)
                }
                memory.rememberStation(v.media)
                val alerts = CarAlerts.of(v, limits, store.pressureUnit, memory.health.value.takeIf { it.on }?.normal)
                val change = tracker.update(alerts, now)
                (change.raise + change.update).forEach { Notices.alert(app, it, v.moving); raised += it.key
                    if (habits.aloud) it.aloud?.let { words -> if (said.add(it.key)) extra { voice.say(words) } } }
                // With the engine off nothing can be said about it, so its findings stay until they are put away.
                change.clear.forEach { if (!it.startsWith("health") || v.health?.settled == true) Notices.clearAlert(app, it); raised -= it; said -= it }
                val summary = listOf(v.range, v.doors, v.tyres, v.tyreAlerts, v.economy, v.service, v.parkLamp)
                if (summary != shown) { shown = summary; memory.remember(v, now); CarWidget.refresh(app) }
                delay(2_000)
            }
        } finally { val end = SystemClock.elapsedRealtime(); startSound.end(end); climateOnce.end(end); directionsOnce.end(end); extra { follow?.invoke() }; extra { voice.close() }; mutableDriven.value = null; Notices.clearRest(app)
            raised.filter { it.startsWith("door") || it == "lights" }.forEach { Notices.clearAlert(app, it) }; CarWidget.refresh(app) }
    }

    /** For what is only a convenience: if it fails, the connection to the car goes on. */
    private inline fun extra(work: () -> Unit) { runCatching(work) }
    /** Android lets a closed app see the speed or record a trip only with Location allowed all the time. */
    private fun mayFollow() = TripService.always(app)
    private fun startTrip() { tripOnce.begin(SystemClock.elapsedRealtime()); if (store.habits.value.trip && !TripService.state.value.active && mayFollow() && tripOnce.take()) ownTrip = runCatching { TripService.start(app) }.isSuccess }
    private fun offerDirections() { val h = store.habits.value; if (!h.directions) return
        val now = java.time.LocalDateTime.now(); val to = likelyDestination(now.dayOfWeek, now.hour) ?: return
        if ((if (to == Destination.HOME) h.home else h.work).isNotBlank()) Notices.directions(app, to) }
    /** The phone has left the car: say what was left open, and round off the trip unless it comes back in a moment. */
    private fun gone() { val h = store.habits.value
        val left = lastWords.left(SystemClock.elapsedRealtime()); Notices.clearDirections(app)
        Notices.left(app, if (h.doors) left.open.map { it.label } else emptyList(), h.lamps && left.lamps)
        if (h.timer) Notices.askTimer(app)
        ending?.cancel(); if (!ownTrip) tripOnce.end(SystemClock.elapsedRealtime()) else ending = scope.launch { delay(GONE); ownTrip = false; tripOnce.end(SystemClock.elapsedRealtime()); if (TripService.state.value.active) runCatching { TripService.stop(app) } } }

    fun connect(id: String) { declined = false; stopDemo(); connection.connect(id); keepRunning() }
    fun disconnect() { declined = true; connection.disconnect() }
    fun startDemo() { connection.disconnect(); log.record(DiagnosticCode.DEMO_STARTED); actions.clear(); demo.start(); demoHealth.value = HealthSetup(true, DemoCar.NORMAL); mutableDemo.value = true }
    fun stopDemo() { if (!mutableDemo.value) return; mutableDemo.value = false; actions.clear(); demo.stop(); log.record(DiagnosticCode.DEMO_STOPPED) }
    /** Lets the demo's doors be opened by tapping them. The real car's doors cannot be moved from here. */
    fun toggleDemo(opening: org.opensense.core.model.Opening) { if (mutableDemo.value) demo.toggle(opening) }

    /** Connects if the phone is already joined to the car, for example when the app is opened mid-drive. */
    fun lookForCar(asked: Boolean = false) {
        if (asked) declined = false
        if (!asked && !store.autoConnect || declined || mutableDemo.value || connection.state.value.inProgress) return
        HeadUnits.findConnected(app) { if (!declined && connection.connectAutomatically(it)) keepRunning() }
    }
    fun carArrived(device: BluetoothDevice) {
        if (!HeadUnits.isHeadUnit(app, device)) return
        declined = false
        // Only in the seconds after this message from Android may a closed app start recording.
        extra { ending?.cancel(); startTrip(); NoticeReceiver.stopTimer(app); Notices.clearLeft(app) }
        if (store.autoConnect && connection.connectAutomatically(device)) keepRunning()
    }
    fun isCar(device: BluetoothDevice) = HeadUnits.isHeadUnit(app, device)
    fun carLeft(device: BluetoothDevice) { if (isCar(device)) extra { gone() }; connection.headUnitLeft(device) }
    private fun keepRunning() { if (connection.state.value.inProgress) VehicleService.start(app) }
}

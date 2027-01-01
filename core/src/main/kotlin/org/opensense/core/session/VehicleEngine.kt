package org.opensense.core.session

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import org.opensense.core.control.CarControls
import org.opensense.core.diagnostics.*
import org.opensense.core.protocol.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

private enum class EndReason(val message: String, val retry: Boolean = true) {
    PERMISSION_REVOKED("Bluetooth permission was turned off. Allow Nearby devices, then connect again.", retry = false),
    PROTOCOL_REJECTED("The head unit turned down the BlueSense connection."),
    SOCKET_OPEN_FAILED("Couldn't open the BlueSense connection. Check that Android shows the head unit connected, and close any other BlueSense app."),
    CAR_ENDED("The head unit ended the BlueSense connection."),
    CLOSED_SILENT("The head unit closed the connection without sending anything."),
    NO_REPLY("Connected over Bluetooth, but the head unit sent nothing."),
    STARTUP_INCOMPLETE("The head unit sent data, but BlueSense startup did not finish."),
    SESSION_ENDED("The BlueSense connection dropped."),
}

/** Counts only: no names, addresses or message contents. */
private class Attempt(val automatic: Boolean, val number: Int) {
    @Volatile var opened = 0L
    @Volatile var firstWrite = 0L
    @Volatile var firstRead = 0L
    @Volatile var readyAt = 0L
    @Volatile var writes = 0
    @Volatile var bytes = 0L
    @Volatile var accepted = 0
    @Volatile var rejected = 0
    @Volatile var hellos = 0
    @Volatile var welcomed = false
    @Volatile var fallback = false
    /** How often the car was asked for its health. Whether it answered shows as "60/155" among the messages, another size after 60/ is an answer that cannot be read. */
    @Volatile var healthAsked = 0
    /** Which kinds of message arrived, as "ID/length" and how often. Never what they contained. */
    @Volatile var shapes: Map<String, Int> = emptyMap()
    private fun since(time: Long) = if (time == 0L || opened == 0L) -1 else time - opened
    fun sessionMillis(now: Long) = if (readyAt == 0L) 0 else now - readyAt
    fun summary(reason: String) = "attempt=$number automatic=$automatic reason=$reason fallbackSocket=$fallback writes=$writes " +
        "incomingBytes=$bytes acceptedFrames=$accepted rejectedFrames=$rejected firstWriteMs=${since(firstWrite)} firstReadMs=${since(firstRead)} hellos=$hellos welcomed=$welcomed healthAsked=$healthAsked " +
        "messages=" + shapes.entries.joinToString(",") { "${it.key}x${it.value}" }.ifEmpty { "none" }
}

/**
 * Keeps one BlueSense connection going. A dropped session is retried with growing waits until it
 * comes back, the car leaves, the user disconnects or the attempts run out. No Android dependency,
 * so the whole life of a connection can be tested against a simulated head unit.
 */
class VehicleEngine(private val scope: CoroutineScope, private val log: DiagnosticLog, private val permitted: () -> Boolean,
    private val report: (String) -> Unit = {}, private val timings: SessionTimings = SessionTimings(), private val now: () -> Long) : CarControls {
    private val mutable = MutableStateFlow(VehicleLinkState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var car: HeadUnit? = null
    private var socket: HeadUnitSocket? = null
    private var page = HeadUnitPage.VEHICLE
    private var pageSince = 0L
    private var asked = mutableMapOf<Pair<Int?, HeadUnitPage>, Int>()
    private var outgoing: Channel<ByteArray>? = null
    private var current: Attempt? = null
    /** The connection that is open now, in the words of the reports about ended ones. */
    @Synchronized fun present(): String? = current?.takeIf { mutable.value.inProgress }?.summary("open")
    private var session: VehicleSession? = null
    private var lastCommand: Long? = null
    private var generation = 0L
    /** False once Android reports that the car dropped its call connection (ignition off, out of range). */
    private var present = true
    val running: Boolean @Synchronized get() = job?.isActive == true
    /** Ask for the car's health now and then, for alerts; all the time, for a screen that shows it. */
    private var healthWatched = false; private var healthShown = false
    private var trialSince = 0L; private var healthAsked = 0L; private var pageNamed = 0L; private var pageDue = false; private var misses = 0
    @Synchronized fun watchHealth(on: Boolean) { healthWatched = on }
    @Synchronized fun showHealth(on: Boolean) { healthShown = on }
    /** The first question, asked by the user. Ends as ANSWERED or, after a while, as SILENT. */
    @Synchronized fun askHealth(): Boolean {
        if (mutable.value.link != VehicleLink.ACTIVE) return false
        trialSince = now(); healthAsked = 0; mutable.update { it.copy(health = HealthAsk.ASKING) }
        return true
    }
    @Synchronized fun stopAskingHealth() { if (trialSince != 0L) { trialSince = 0; pageDue = true; mutable.update { it.copy(health = HealthAsk.IDLE) } } }
    /** Has the car say what is playing, when it has not by itself; the open screen gets its readings back right after. */
    @Synchronized fun askSound() { if (mutable.value.link == VehicleLink.ACTIVE && page != HeadUnitPage.AUDIO) { outgoing?.trySend(VehicleCommands.page(HeadUnitPage.AUDIO)); pageDue = true } }
    /**
     * Asks for the car's health between everything else. The question is a page name like any other, so the head unit
     * may send that page's readings instead of the open screen's; naming the open screen again right after gives them back.
     */
    private fun healthTurn(protocol: VehicleSession, queue: Channel<ByteArray>, time: Long, attempt: Attempt) {
        fun name() { pageDue = false; pageNamed = time; queue.trySend(VehicleCommands.page(page)) }
        fun ask() { healthAsked = time; attempt.healthAsked++; queue.trySend(VehicleCommands.page(HeadUnitPage.HEALTH)) }
        if (trialSince != 0L) {
            fun end(how: HealthAsk) { trialSince = 0; misses = 0; mutable.update { it.copy(health = how) }; name() }
            val waited = time - trialSince
            when {
                protocol.healthAt >= trialSince -> end(HealthAsk.ANSWERED)
                protocol.healthOddAt >= trialSince -> end(HealthAsk.OTHER)
                // A busy head unit is not asked, so its silence says nothing. Waiting for it ends too.
                healthAsked == 0L && waited > timings.healthTrial -> end(HealthAsk.BUSY)
                healthAsked != 0L && waited > timings.healthTrial -> end(HealthAsk.SILENT)
                !protocol.busy -> ask()
            }
            return
        }
        // A car that stopped answering is asked less and less, so the question never gets in the way.
        val patience = minOf(misses, 5) + 1
        val pause = if (healthShown) (if (misses > 3) timings.tick * patience else timings.tick) else if (healthWatched) timings.healthPause * patience else Long.MAX_VALUE
        if (pageDue && (!healthShown || time - pageNamed >= timings.healthTurn)) { name(); return }
        if (pause != Long.MAX_VALUE && time - healthAsked >= pause) { misses = if (healthAsked == 0L || protocol.healthAt >= healthAsked) 0 else misses + 1; ask(); pageDue = true }
    }

    @Synchronized fun connect(headUnit: HeadUnit, automatic: Boolean) {
        disconnect()
        if (!permitted()) { fail(EndReason.PERMISSION_REVOKED.message); return }
        val own = generation
        car = headUnit; present = true
        mutable.value = VehicleLinkState(VehicleLink.CONNECTING, message = "Connecting to your head unit…")
        job = scope.launch(Dispatchers.IO) { keepConnected(headUnit, own, automatic) }
    }
    @Synchronized fun disconnect() {
        generation++
        job?.cancel(); job = null; car = null
        socket?.let { open -> if (outgoing != null) sayGoodbye(open) else runCatching { open.close() } }; socket = null
        outgoing = null; session = null; lastCommand = null
        mutable.value = VehicleLinkState()
    }
    /** Tells the head unit before closing, as the original does. A stuck write must not keep the socket open. */
    private fun sayGoodbye(open: HeadUnitSocket) {
        val limit = scope.launch(Dispatchers.IO) { delay(GOODBYE_MILLIS); runCatching { open.close() } }
        scope.launch(Dispatchers.IO) {
            runCatching { open.output.write(VehicleCommands.goodbye()); open.output.flush() }
            runCatching { open.close() }; limit.cancel()
        }
    }
    @Synchronized fun carReturned() { present = true }
    /** The car's call connection ended: let a session that is still delivering finish, but stop retrying. */
    @Synchronized fun carLeft() {
        present = false
        if (mutable.value.link == VehicleLink.CONNECTING) disconnect()
    }
    @Synchronized fun fail(message: String) {
        mutable.value = VehicleLinkState(VehicleLink.FAILED, message = message); log.record(DiagnosticCode.VEHICLE_SESSION_FAILED)
    }

    private suspend fun keepConnected(headUnit: HeadUnit, own: Long, automatic: Boolean) {
        val policy = RetryPolicy(timings)
        var number = 1
        while (true) {
            val attempt = Attempt(automatic, number++)
            val reason = try { attempt(headUnit, own, attempt) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: SecurityException) { EndReason.PERMISSION_REVOKED }
                catch (_: Exception) { EndReason.SESSION_ENDED }
            report(attempt.summary(reason.name.lowercase()))
            val nearby = try { headUnit.isNearby() } catch (_: SecurityException) { false }
            val wait = owned(own) {
                val wait = if (reason.retry && present) policy.next(attempt.sessionMillis(now()), nearby) else null
                socket = null; session = null; outgoing = null
                if (wait == null) fail(reason.message + if (reason.retry && present) " Start the car, then connect again." else "")
                else {
                    log.record(DiagnosticCode.VEHICLE_RETRY_SCHEDULED)
                    mutable.value = VehicleLinkState(VehicleLink.CONNECTING, message = "${reason.message} Trying again in ${(wait + 999) / 1000} seconds.")
                }
                wait
            } ?: return
            delay(wait)
            owned(own) { mutable.value = VehicleLinkState(VehicleLink.CONNECTING, message = "Reconnecting to your head unit…") }
        }
    }
    /** Runs [block] only while this connection is still the current one. */
    private inline fun <T> owned(own: Long, block: () -> T): T = synchronized(this) {
        if (own != generation) throw CancellationException("superseded")
        block()
    }

    /** The same serial service both times: first without pairing security, as the original does, then with it. */
    private suspend fun open(headUnit: HeadUnit, own: Long, attempt: Attempt): HeadUnitSocket? = coroutineScope {
        for (fallback in listOf(false, true)) {
            if (fallback) delay(timings.betweenSockets)
            val candidate = try { headUnit.socket(fallback) } catch (_: IOException) { null } ?: continue
            var connected = false
            val deadline = launch { delay(timings.connect); runCatching { candidate.close() } }
            try {
                owned(own) { socket = candidate }
                candidate.connect(); connected = true
                attempt.fallback = fallback
                if (fallback) log.record(DiagnosticCode.VEHICLE_FALLBACK_SOCKET)
                return@coroutineScope candidate
            } catch (_: IOException) { /* try the next way in */ }
            finally { deadline.cancel(); if (!connected) runCatching { candidate.close() } }
        }
        null
    }

    private suspend fun attempt(headUnit: HeadUnit, own: Long, attempt: Attempt): EndReason {
        val connection = open(headUnit, own, attempt) ?: return EndReason.SOCKET_OPEN_FAILED
        val ended = AtomicReference<EndReason?>()
        fun end(reason: EndReason) { ended.compareAndSet(null, reason); runCatching { connection.close() } }
        fun dropped() = when {
            attempt.readyAt != 0L -> EndReason.SESSION_ENDED
            attempt.bytes > 0 -> EndReason.STARTUP_INCOMPLETE
            else -> EndReason.CLOSED_SILENT
        }
        try {
            coroutineScope {
                attempt.opened = now()
                owned(own) { current = attempt; trialSince = 0; healthAsked = 0; pageNamed = 0; pageDue = false; misses = 0 }
                val protocol = VehicleSession(timings.silence, now)
                val queue = Channel<ByteArray>(32)
                owned(own) {
                    session = protocol; outgoing = queue
                    mutable.value = VehicleLinkState(VehicleLink.WAITING, message = "Bluetooth connected · waiting for the head unit")
                }
                log.record(DiagnosticCode.VEHICLE_SOCKET_CONNECTED)
                val output = connection.output
                launch {
                    for (bytes in queue) {
                        try { output.write(bytes); output.flush() } catch (_: IOException) { end(dropped()); break }
                        attempt.writes++
                        // Once per session: every poll is answered, which would push everything else out of the log.
                        if (attempt.firstWrite == 0L) { attempt.firstWrite = now(); log.record(DiagnosticCode.VEHICLE_MESSAGE_SENT) }
                    }
                }
                val scheduled = Semaphore(64)
                fun schedule(writes: List<SessionWrite>) = writes.forEach { write ->
                    // A flood of polls needs one answer, not an unbounded backlog of them.
                    if (scheduled.tryAcquire()) launch { try { delay(write.delayMillis); queue.send(write.bytes) } finally { scheduled.release() } }
                }
                fun name(page: HeadUnitPage) = schedule(listOf(SessionWrite(VehicleCommands.page(page), timings.page)))
                var lastAccepted = attempt.opened
                val clock = Any()
                launch {
                    var hello = attempt.opened + timings.hello
                    while (isActive) {
                        delay(timings.tick)
                        val time = now()
                        if (!permitted()) { end(EndReason.PERMISSION_REVOKED); break }
                        if (time - synchronized(clock) { lastAccepted } > timings.silence) {
                            end(if (attempt.bytes == 0L) EndReason.NO_REPLY else dropped()); break
                        }
                        // Always said once, even if the head unit already spoke; repeated only until it answers.
                        if (time >= hello && !protocol.welcomed && (attempt.hellos == 0 || !protocol.ready)) {
                            hello = time + timings.helloAgain
                            schedule(protocol.prompt(first = attempt.hellos++ == 0, timings.page))
                        }
                        owned(own) {
                            mutable.update { it.copy(vehicle = protocol.current()) }
                            if (protocol.ready && (!protocol.busy || trialSince != 0L)) healthTurn(protocol, queue, time, attempt)
                            if (page == HeadUnitPage.AUDIO && protocol.ready && !protocol.busy && time - pageSince >= timings.follow) {
                                val source = protocol.vehicle.media?.source
                                protocol.missing().firstOrNull { (asked[source to it] ?: 0) < ASK_TIMES }?.let { asked.merge(source to it, 1, Int::plus); pageSince = time; queue.trySend(VehicleCommands.page(it)) }
                            }
                        }
                    }
                }
                val input = connection.input
                val buffer = ByteArray(1024)
                while (isActive) {
                    val count = try { input.read(buffer) } catch (_: IOException) { -1 }
                    if (count < 0) { end(dropped()); break }
                    if (count == 0) continue
                    val time = now()
                    if (attempt.firstRead == 0L) attempt.firstRead = time
                    attempt.bytes += count
                    val update = owned(own) {
                        val result = protocol.receive(buffer.copyOf(count))
                        attempt.accepted += result.accepted; attempt.rejected += result.rejected; attempt.shapes = protocol.shapes
                        if (result.accepted > 0) synchronized(clock) { lastAccepted = time }
                        attempt.welcomed = protocol.welcomed
                        if (protocol.ready && attempt.readyAt == 0L) { attempt.readyAt = time; log.record(DiagnosticCode.VEHICLE_SESSION_READY); pageSince = time; asked.clear(); name(page) }
                        mutable.update { it.copy(link = if (protocol.ready) VehicleLink.ACTIVE else VehicleLink.WAITING, vehicle = protocol.vehicle,
                            message = if (protocol.ready) "Connected · live from your head unit" else "Receiving data · finishing BlueSense startup",
                            received = attempt.accepted, rejected = attempt.rejected, celsius = protocol.celsius, busy = protocol.busy, incomingBytes = attempt.bytes) }
                        result
                    }
                    if (update.fatal) { end(EndReason.PROTOCOL_REJECTED); break }
                    if (update.ended) { end(EndReason.CAR_ENDED); break }
                    schedule(update.writes)
                }
                coroutineContext.cancelChildren()
            }
        } finally { runCatching { connection.close() } }
        return ended.get() ?: dropped()
    }
    @Synchronized private fun send(bytes: ByteArray): CommandStatus {
        val time = now()
        val status = when {
            mutable.value.link != VehicleLink.ACTIVE || !permitted() -> CommandStatus.UNAVAILABLE
            session?.busy == true -> CommandStatus.BUSY
            lastCommand?.let { time - it < timings.commandGap } == true -> CommandStatus.RATE_LIMITED
            outgoing?.trySend(bytes)?.isSuccess == true -> { lastCommand = time; CommandStatus.QUEUED }
            else -> CommandStatus.UNAVAILABLE
        }
        mutable.update { it.copy(command = status) }
        return status
        // A successful socket write is not a head-unit acknowledgement; no optimistic readings.
    }
    /** Call when the open screen changes, so the head unit sends what that screen shows. */
    @Synchronized fun show(page: HeadUnitPage) {
        if (page == this.page) return
        this.page = page; pageSince = now(); asked.clear()
        if (mutable.value.link == VehicleLink.ACTIVE) outgoing?.trySend(VehicleCommands.page(page))
    }
    private fun sendIf(possible: Boolean, bytes: () -> ByteArray) = if (possible) send(bytes()) else CommandStatus.UNAVAILABLE
    private val media get() = mutable.value.vehicle.media
    private fun radioAvailable() = media?.source == 4
    private fun climateAvailable() = mutable.value.vehicle.climate?.hasStatus == true
    override fun media(action: MediaAction) = sendIf(media.let { it?.source != null || it?.playback != null || it?.volume != null }) { VehicleCommands.media(action) }
    override fun refreshStations() = sendIf(radioAvailable()) { VehicleCommands.refreshStations(am = media?.radioBand in 4..7) }
    override fun units(metric: Boolean) = send(VehicleCommands.units(metric))
    override fun resetEcoSense() = send(VehicleCommands.resetEcoSense())
    override fun volume(value: Int) = send(VehicleCommands.volume(value))
    override fun radioMute(muted: Boolean) = send(VehicleCommands.radioMute(muted))
    override fun radioPreset(position: Int) = sendIf(radioAvailable()) { VehicleCommands.radioPreset(position) }
    override fun nextRadioBand() = sendIf(radioAvailable()) { VehicleCommands.nextRadioBand() }
    override fun storeRadioPreset(position: Int): CommandStatus {
        val station = media?.station?.trim()
        if (!radioAvailable() || station == null || !station.matches(Regex("[0-9]{2,4}(\\.[0-9]{1,2})?"))) return CommandStatus.UNAVAILABLE
        val parts = station.split('.')
        return send(VehicleCommands.storeRadioPreset(position, parts[0].toInt(), parts.getOrNull(1)?.toInt() ?: 0))
    }
    override fun climate(switch: ClimateSwitch, enabled: Boolean) = sendIf(climateAvailable()) { VehicleCommands.climate(switch, enabled) }
    override fun fan(level: Int) = sendIf(climateAvailable()) { VehicleCommands.fan(level) }
    override fun temperature(value: Double) = sendIf(climateAvailable() && session?.celsius == true) { VehicleCommands.temperature(value) }
    override fun vent(mode: Int) = sendIf(climateAvailable()) { VehicleCommands.vent(mode) }
    private companion object { const val GOODBYE_MILLIS = 300L; const val ASK_TIMES = 3 }
}

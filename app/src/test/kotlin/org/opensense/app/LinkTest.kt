package org.opensense.app

import android.Manifest
import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.opensense.app.storage.GarageStore
import org.opensense.app.storage.SettingsStore
import org.opensense.app.vehicle.VehicleHub
import org.opensense.core.protocol.*
import org.opensense.core.session.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.*
import java.time.Duration
import java.util.concurrent.*

/** A head unit in memory that behaves like the one in the W7: it polls every second, and moves the fan and the temperature one step at a time. */
internal class SimulatedCar : HeadUnit {
    class Line : HeadUnitSocket {
        val incoming = LinkedBlockingQueue<Int>(); @Volatile var open = true; val out = ByteArrayOutputStream()
        private fun check() { if (!open) throw IOException("closed") }
        override fun connect() {}
        override fun close() { open = false; incoming.put(-2) }
        fun say(bytes: ByteArray) = bytes.forEach { incoming.put(it.toInt() and 255) }
        override val input = object : InputStream() {
            override fun read(): Int { check(); val b = incoming.take(); if (b == -2) { incoming.put(-2); throw IOException("closed") }; return b }
            override fun read(b: ByteArray, off: Int, len: Int): Int { val first = read(); if (first < 0) return -1; b[off] = first.toByte(); return 1 }
        }
        override val output = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) { check(); synchronized(out) { out.write(b, off, len) } }
        }
        fun heard(from: Int) = synchronized(out) { out.toByteArray() }.let { it.copyOfRange(from, it.size) }
    }
    val lines = CopyOnWriteArrayList<Line>()
    override fun socket(fallback: Boolean): HeadUnitSocket = Line().also { lines += it; read = 0 }
    override fun isNearby() = true
    private var read = 0
    /** Every command in the order it came, without the answers to the polls and the names of the open screen. */
    val commands = mutableListOf<List<Int>>(); var polls = 0; var answers = 0; var configurations = 0
    var source = 4; var playback = 0; var volume = 12; var half = 44; var wantHalf = 44; var fan = 3; var wantFan = 3; var vent = 1; val switches = IntArray(9); var speed: Int? = null; var doors = 0
    private fun frame(id: Int, vararg p: Int) = (listOf(id, (id + p.size + p.sum()) % 256, p.size) + p.toList()).flatMap { listOf((80 + it / 16).toByte(), (80 + it % 16).toByte()) }.toByteArray()
    fun poll() { polls++; lines.last().say(frame(1, 0)) }
    fun report() { val l = lines.last()
        half += (wantHalf - half).coerceIn(-1, 1); fan += (wantFan - fan).coerceIn(-1, 1)
        l.say(frame(40, 0, 0))
        l.say(frame(35, 0, switches[0], 0, switches[1], 0, fan + 1, 46, 0, half / 2, 46, half % 2 * 5, 0, switches[4], 0, 0, 0, switches[6], 0, vent, 0, switches[8]))
        l.say(frame(20, 0, playback, 0, source, 0, volume)); l.say(frame(10, 0, 14, 46, 5, 0, 1, 156)); speed?.let { l.say(frame(6, 0, it / 256, it % 256, 0, 0, 0, 0)) }
        l.say(frame(13, *IntArray(61).also { it[2] = doors })) }
    /** Takes in what the phone sent and does it. */
    fun listen() {
        val l = lines.lastOrNull() ?: return; val bytes = l.heard(read); var at = 0
        fun b(i: Int): Int = bytes[at + 2 * i] * 16 + bytes[at + 2 * i + 1]
        while (bytes.size - at >= 6) {
            val n = b(2); val size = 6 + 2 * n
            if (bytes.size - at < size) break
            val f = listOf(b(0)) + (0 until n).map { b(3 + it) }
            assertEquals("checksum of $f", (f.sum() + n) % 256, b(1)); at += size; take(f)
        }
        read += at
    }
    private fun take(f: List<Int>) { val whole = (listOf(f[0], (f.sum() + f.size - 1) % 256, f.size - 1) + f.drop(1)).flatMap { listOf((it / 16).toByte(), (it % 16).toByte()) }.toByteArray()
        if (whole.contentEquals(VehicleCommands.pollReply())) { answers++; return }
        if (whole.contentEquals(VehicleCommands.configuration())) { configurations++; return }
        if (f[0] == 3) return
        commands += f
        when (f[0]) { 17 -> when (f[1]) { 0, 5 -> playback = 0; 1, 6 -> playback = 1 }; 18 -> source = f[1]; 21 -> volume = f[1]; 38 -> wantHalf = f[2] * 2 + f[4] / 5
            36 -> when (f[1]) { 2 -> wantFan = f[2] - 1; 5 -> wantFan = 0; 7 -> vent = f[2]; else -> switches[f[1]] = f[2] } } }
}

/** The whole app, with everything that works by itself, joined to a simulated head unit by real messages and real waiting times. */
@RunWith(RobolectricTestRunner::class) @org.robolectric.annotation.Config(sdk = [35]) abstract class Joined {
    internal val app: Application = ApplicationProvider.getApplicationContext(); internal val car = SimulatedCar(); internal lateinit var hub: VehicleHub
    private var clock = 0L; private var beat = 0L
    @Before fun fresh() { listOf("opensense_settings", "car_memory").forEach { app.getSharedPreferences(it, 0).edit().clear().commit() }
        listOf(VehicleHub::class.java, GarageStore::class.java).forEach { c -> c.declaredFields.filter { it.name == "instance" }.forEach { it.isAccessible = true; it.set(null, null) } }
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS) }
    @After fun leave() { if (::hub.isInitialized) { hub.disconnect(); run(100) } }
    internal fun start(before: SettingsStore.() -> Unit = {}) { SettingsStore(app).before(); hub = VehicleHub.get(app); hub.connection.engine.connect(car, true); until("connected") { hub.connection.state.value.link == VehicleLink.ACTIVE && hub.connection.state.value.vehicle.climate?.target != null } }
    /** Lets [millis] pass for the phone and for the car, in step with the real clock, as the connection runs on its own threads. */
    internal fun run(millis: Long) { var left = millis; while (left > 0) { Thread.sleep(20); val now = System.nanoTime() / 1_000_000; val step = if (clock == 0L) 20 else (now - clock).coerceAtLeast(1); clock = now
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step)); car.listen(); left -= step
        if (car.lines.lastOrNull()?.open == true && SystemClock.elapsedRealtime() - beat >= 1_000) { beat = SystemClock.elapsedRealtime(); car.poll(); car.report() } } }
    internal fun until(what: String, millis: Long = 15_000, check: () -> Boolean) { var left = millis; while (!check()) { if (left <= 0) fail("never happened: $what. ${hub.connection.state.value} ${car.commands}"); run(100); left -= 100 } }
    internal fun steady(lines: Int = 1) { assertEquals("still the same connection", lines, car.lines.size); assertEquals(VehicleLink.ACTIVE, hub.connection.state.value.link)
        assertTrue("every poll is answered: ${car.polls} polls, ${car.answers} answers, ${car.configurations} configurations", car.polls - car.answers <= 3 && car.polls - car.configurations <= 3) }
}

class LinkTest : Joined() {
    /** What the car heard, in order. Compared with the messages of 0.6.2, the release that was seen working in the car. */
    @Test fun theCarHearsTheSameAsInTheReleaseThatWorked() {
        start(); val said = mutableListOf<String>(); var from = 0
        fun press(name: String, wait: Long = 1_200, what: () -> Unit) { what(); run(wait); until("$name settles", 20_000) { hub.actions.requests.value.waiting.isEmpty() }; said += "$name: " + car.commands.drop(from).joinToString(" | "); from = car.commands.size }
        val a = hub.actions
        press("connect", 8_000) {}
        press("colder", 6_000) { a.temperature(20.0) }; press("three taps warmer") { repeat(3) { a.warmer(.5) } }; press("fan up") { a.fan(5) }; press("fan off") { a.fan(0) }; press("fan on") { a.fan(2) }
        (1..5).forEach { m -> press("air $m") { a.vent(m) } }
        ClimateSwitch.entries.forEach { s -> press("$s on") { a.switch(s, true) }; press("$s off") { a.switch(s, false) } }
        press("volume") { a.volume(15) }; press("mute") { a.play(false) }; press("sound") { a.play(true) }; press("bluetooth") { a.source(MediaAction.BLUETOOTH, 3) }; press("pause") { a.play(false) }; press("play") { a.play(true) }; press("next") { a.skip(true) }; press("previous") { a.skip(false) }
        press("radio") { a.source(MediaAction.RADIO, 4) }; press("stations") { a.refreshStations() }; press("band") { a.nextBand() }; press("units") { a.units(true) }
        press("doors open", 5_000) { car.doors = 3 }; press("driving", 6_000) { car.doors = 0; car.speed = 90 }
        steady()
        press("the car hangs up", 1_000) { car.lines.last().incoming.put(-1) }; until("joined again") { car.lines.size == 2 && hub.connection.state.value.link == VehicleLink.ACTIVE }; press("back", 8_000) {}
        assertEquals(0, hub.connection.state.value.rejected)
        System.getProperty("shots")?.let { File(it).apply { mkdirs() }.resolve("link.txt").writeText(said.joinToString("\n")) }
        val before = javaClass.getResource("/link-0.6.2.txt")?.readText()?.trim()?.lines()
        if (before != null) assertEquals(before.joinToString("\n"), said.joinToString("\n"))
    }
}

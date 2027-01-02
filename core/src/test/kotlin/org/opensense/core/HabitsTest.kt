package org.opensense.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.opensense.core.control.*
import org.opensense.core.model.*
import java.time.DayOfWeek

@OptIn(ExperimentalCoroutinesApi::class) class HabitsTest {
    private val min = BreakTimer.MINUTE; private val hour = BreakTimer.HOUR

    // ---- Climate in one tap ----
    private val demo = DemoCar().apply { start() }
    private val now get() = demo.state.value.vehicle.climate!!
    private fun TestScope.actions() = CarActions(backgroundScope, { demo.state.value.vehicle }, demo.state.map { it.vehicle }, { demo })
    @Test fun aPresetSetsEverything() = runTest { val a = actions(); a.climate(ClimatePreset.CLEAR); advanceTimeBy(5_000); assertTrue("$now", ClimatePreset.CLEAR.isSet(now)); assertEquals(5, now.mode); assertEquals(false, now.recirculate); assertNull(a.requests.value.problem)
        a.climate(ClimatePreset.COOL); advanceTimeBy(5_000); assertTrue(ClimatePreset.COOL.isSet(now)); assertFalse(ClimatePreset.CLEAR.isSet(now)) }
    @Test fun automaticIsSwitchedOffFirstAndOnLast() = runTest { val a = actions(); a.climate(ClimatePreset(23.0, 2, 1, true, true, auto = true)); advanceTimeBy(5_000); assertEquals(true, now.auto); assertEquals(23.0, now.target!!, .0); a.climate(ClimatePreset.COOL); advanceTimeBy(5_000); assertEquals(false, now.auto); assertEquals(7, now.fanLevel) }
    @Test fun pressingSomethingEndsThePreset() = runTest { val a = actions(); a.climate(ClimatePreset.CLEAR); advanceTimeBy(100); a.temperature(20.0); advanceTimeBy(5_000); assertEquals(20.0, now.target!!, .0); assertEquals("left as it was", 3, now.fanLevel) }
    @Test fun aPresetIsKeptAsText() { val p = ClimatePreset(22.5, 3, 2, true, false, true, true); assertEquals(p, ClimatePreset.read(p.text())); listOf(null, "", "22,3", "99.0,3,2,true,true,true,true", "22.0,3,9,true,true,true,true", "x,3,2,true,true,true,true").forEach { assertNull(it, ClimatePreset.read(it)) }
        assertNull("not all known", ClimatePreset.of(LiveClimate(target = 22.0))); assertEquals(3, ClimatePreset.of(now)!!.fan) }

    // ---- Where to ----
    @Test fun workInTheMorningHomeInTheEvening() { assertEquals(Destination.WORK, likelyDestination(DayOfWeek.MONDAY, 8)); assertNull(likelyDestination(DayOfWeek.SUNDAY, 8)); assertNull(likelyDestination(DayOfWeek.FRIDAY, 14)); assertNull(likelyDestination(DayOfWeek.FRIDAY, 3)); assertEquals(Destination.HOME, likelyDestination(DayOfWeek.SATURDAY, 17)) }
    @Test fun onceForEachDrive() { val o = OncePerDrive(); o.begin(0); assertTrue(o.take()); assertFalse(o.take()); o.end(10 * min); o.begin(12 * min); assertFalse("only dropped", o.take()); o.end(20 * min); o.begin(26 * min); assertTrue(o.take()) }

    // ---- A break ----
    private fun BreakTimer.drive(from: Long, to: Long, speed: Int?) = (from until to step 2_000).count { tick(it, speed) }
    @Test fun aBreakIsDueOnceAfterTwoHours() { val t = BreakTimer(); assertEquals(0, t.drive(0, 2 * hour, 60)); assertEquals(1, t.drive(2 * hour, 3 * hour, 60)); assertTrue(t.due) }
    @Test fun standingOrLeavingIsABreak() { val t = BreakTimer(); t.drive(0, hour, 60); t.drive(hour, hour + 11 * min, 0); assertEquals(0, t.drive(hour + 11 * min, 3 * hour, 60)); assertEquals(1, t.drive(3 * hour, 3 * hour + 12 * min, 60)); assertFalse("came back", t.tick(4 * hour, 60) || t.due) }
    @Test fun aRedLightIsNotABreak() { val t = BreakTimer(); t.drive(0, hour, 60); t.drive(hour, hour + 3 * min, 0); assertEquals(1, t.drive(hour + 3 * min, 2 * hour + min, 60)) }
    @Test fun withoutASpeedBeingConnectedCounts() { assertEquals(1, BreakTimer().drive(0, 2 * hour + min, null)) }
    @Test fun parkedWithTheEngineOnIsNotDriving() { assertEquals(0, BreakTimer().drive(0, 5 * hour, 0)) }
    @Test fun laterAsksAgainInHalfAnHour() { val t = BreakTimer(); t.drive(0, 2 * hour + min, 60); t.later(2 * hour + min); assertFalse(t.due); assertEquals(0, t.drive(2 * hour + min, 2 * hour + 30 * min, 60)); assertEquals(1, t.drive(2 * hour + 30 * min, 2 * hour + 32 * min, 60)) }

    // ---- Louder with speed ----
    private class Car(var volume: Int = 10, var playing: Boolean = true) { private var t = 0L; val s = SpeedVolume(30)
        fun go(speed: Int?, on: Boolean = true) { repeat(12) { t += 2_000; s.step(speed, LiveMedia(source = 1, playback = if (playing) 0 else 1, volume = volume), on, t)?.let { volume = it } } } }
    @Test fun louderFasterAndBackDown() { val c = Car(); c.go(30); assertEquals(10, c.volume); c.go(60); assertEquals(11, c.volume); c.go(120); assertEquals(14, c.volume); c.go(0); assertEquals(10, c.volume) }
    @Test fun nearALimitItDoesNotHop() { val c = Car(); c.go(51); c.go(48); assertEquals(11, c.volume); c.go(39); assertEquals(10, c.volume) }
    @Test fun whatTheDriverSetsStays() { val c = Car(); c.go(80); assertEquals(12, c.volume); c.volume = 20; c.go(80); assertEquals(20, c.volume); c.go(0); assertEquals(18, c.volume) }
    @Test fun silenceStaysSilent() { val c = Car(0); c.go(120); assertEquals(0, c.volume); val p = Car(playing = false); p.go(120); assertEquals(10, p.volume); val u = Car(); u.go(null); assertEquals(10, u.volume) }
    @Test fun switchingItOffTakesItBack() { val c = Car(); c.go(120); c.go(120, on = false); assertEquals(10, c.volume); val top = Car(29); top.go(120); assertEquals(30, top.volume); top.go(0); assertEquals(29, top.volume) }
    @Test fun aCarThatDoesNotAnswerIsNotFlooded() { val s = SpeedVolume(30); assertEquals(1, (0L..4_000L step 1_000).count { s.step(120, LiveMedia(source = 1, playback = 0, volume = 10), true, it) != null }) }

    // ---- After walking away ----
    private fun car(vararg open: Opening, acc: Boolean = true, lamp: Int = 0) = LiveVehicle(doors = open.sumOf { it.bit }, parkLamp = lamp, ignition = if (acc) Ignition.ACCESSORY else Ignition.ON)
    @Test fun aDoorThatStayedOpenIsTold() { val w = LastWords(); w.heard(car(Opening.REAR_LEFT), 0); w.heard(car(Opening.REAR_LEFT, Opening.FRONT_RIGHT, Opening.FRONT_LEFT), 30_000); assertEquals(listOf(Opening.REAR_LEFT), w.left(40_000).open); assertTrue("said once", w.left(41_000).nothing) }
    @Test fun gettingOutIsNotForgettingADoor() { val w = LastWords(); w.heard(car(), 0); w.heard(car(Opening.FRONT_RIGHT, Opening.FRONT_LEFT), 28_000); assertTrue(w.left(30_000).nothing); w.heard(car(Opening.REAR_LEFT), 0); w.heard(car(), 30_000); assertTrue("closed again", w.left(30_000).nothing) }
    @Test fun lampsCountOnlyWithTheEngineOff() { val w = LastWords(); w.heard(car(lamp = 1), 0); assertTrue(w.left(1_000).lamps); w.heard(car(acc = false, lamp = 1), 0); assertFalse(w.left(1_000).lamps) }
    @Test fun oldNewsIsNoNews() { val w = LastWords(); w.heard(car(Opening.TAILGATE), 0); w.heard(car(Opening.TAILGATE), 60_000); assertTrue(w.left(600_000).nothing) }
}

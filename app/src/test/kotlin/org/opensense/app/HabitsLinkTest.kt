package org.opensense.app

import android.Manifest
import org.junit.Assert.*
import org.junit.Test
import org.opensense.core.control.ClimatePreset
import org.opensense.core.control.isSet
import org.robolectric.Shadows.shadowOf

/** Everything that happens by itself, all at once: the connection and the driver's own presses must not suffer. */
class HabitsLinkTest : Joined() {
    @Test fun allHabitsTogetherLeaveTheConnectionAlone() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val usual = ClimatePreset(21.0, 5, 2, ac = true, recirculate = true)
        start { changeHabits { copy(usual = usual, climate = true, trip = true, directions = true, home = "12 Lake Road", work = "Office", aloud = true, breaks = true, louder = true, doors = true, lamps = true, timer = true) } }
        until("the usual climate", 30_000) { usual.isSet(hub.connection.state.value.vehicle.climate) }
        until("Bluetooth") { hub.connection.state.value.vehicle.media?.source == 3 }; steady()
        val sent = car.commands.size
        run(8_000); assertEquals("asked once and then left alone: ${car.commands}", sent, car.commands.size)
        // The driver's own presses, while warnings are raised and said aloud.
        car.doors = 63; car.speed = 110; run(4_000); hub.actions.temperature(24.0); hub.actions.fan(2); hub.actions.volume(9)
        until("the driver's own choice") { hub.connection.state.value.vehicle.let { it.climate?.target == 24.0 && it.climate?.fanLevel == 2 && it.media?.volume == 9 } }
        until("a warning is said", 20_000) { hub.voice.last != null }; steady()
        // A short drop, as on the road: joined again, and nothing the driver chose is undone.
        car.lines.last().incoming.put(-1); until("joined again") { car.lines.size == 2 && hub.connection.state.value.vehicle.climate?.target != null }
        run(8_000); steady(2); assertEquals(24.0, hub.connection.state.value.vehicle.climate!!.target!!, .0); assertEquals(0, hub.connection.state.value.rejected)
    }
    /** A press in the middle of a whole climate setting wins at once. */
    @Test fun aPressStopsTheAutomaticClimate() {
        start(); run(3_000); hub.actions.climate(ClimatePreset.COOL); run(700); hub.actions.temperature(27.0)
        until("the press") { hub.connection.state.value.vehicle.climate?.target == 27.0 }; run(4_000)
        assertEquals(27.0, hub.connection.state.value.vehicle.climate!!.target!!, .0); steady()
    }
}

package org.opensense.core.control

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.opensense.core.model.LiveVehicle
import org.opensense.core.protocol.ClimateSwitch
import org.opensense.core.protocol.MediaAction
import org.opensense.core.protocol.VehicleCommands
import org.opensense.core.session.CommandStatus

enum class Control { TEMPERATURE, FAN, VENT, AC, AUTO, ECON, RECIRCULATE, REAR, VOLUME, SOURCE, PLAYING, PRESET, OTHER }

/**
 * What the user asked for and the car has not confirmed yet, and why the last request did not work out.
 * Screens show asked-for values differently from readings, so nothing looks done before it is.
 */
data class Requests(val waiting: Map<Control, Any> = emptyMap(), val problem: String? = null)

/**
 * The only way anything in the app controls the car. Quick taps are gathered into one command, a busy
 * head unit gets a second chance, and every request ends as confirmed, unconfirmed or not possible.
 */
class CarActions(private val scope: CoroutineScope, private val vehicle: () -> LiveVehicle, private val readings: Flow<LiveVehicle>, private val controls: () -> CarControls,
    private val settle: Long = 250, private val retry: Long = 350, private val confirm: Long = 3_000) {
    private val mutable = MutableStateFlow(Requests())
    val requests = mutable.asStateFlow()
    private val jobs = mutableMapOf<Control, Job>()

    fun temperature(value: Double) = value.coerceIn(17.0, 32.0).let { v -> ask(Control.TEMPERATURE, v, { it.climate?.target }, gather = true) { temperature(v) } }
    /** Steps from what was last asked for, so three quick taps move three steps. */
    fun warmer(step: Double) { ((mutable.value.waiting[Control.TEMPERATURE] as? Double) ?: vehicle().climate?.target)?.let { temperature(it + step) } }
    fun fan(level: Int) = ask(Control.FAN, level, { it.climate?.fanLevel }, gather = true) { fan(level) }
    fun vent(code: Int) = ask(Control.VENT, code, { it.climate?.mode }) { vent(code) }
    fun switch(which: ClimateSwitch, on: Boolean) = ask(which.control, on, { v -> v.climate?.let { when (which) {
        ClimateSwitch.AC -> it.ac; ClimateSwitch.AUTO -> it.auto; ClimateSwitch.ECON -> it.econ; ClimateSwitch.RECIRCULATE -> it.recirculate; ClimateSwitch.REAR -> it.rear } } }) { climate(which, on) }
    fun volume(value: Int) = value.coerceIn(0, VehicleCommands.MAX_VOLUME).let { v -> ask(Control.VOLUME, v, { it.media?.volume }, gather = true) { volume(v) } }
    fun source(action: MediaAction, code: Int) = ask(Control.SOURCE, code, { it.media?.source }) { media(action) }
    /** The radio cannot pause, so there it mutes. */
    fun play(on: Boolean) = ask(Control.PLAYING, on, { it.media?.playing }) { if (vehicle().media?.onRadio == true) radioMute(!on) else media(if (on) MediaAction.PLAY else MediaAction.PAUSE) }
    fun preset(position: Int) = ask(Control.PRESET, position, { it.media?.preset }) { radioPreset(position) }
    fun skip(forward: Boolean) = ask(Control.OTHER, Unit, null) { media(if (forward) MediaAction.NEXT else MediaAction.PREVIOUS) }
    /** Runs through the track while held; null lets go. */
    fun seek(forward: Boolean?) = ask(Control.OTHER, Unit, null) { media(when (forward) { true -> MediaAction.FORWARD; false -> MediaAction.REWIND; null -> MediaAction.PLAY }) }
    fun refreshStations() = ask(Control.OTHER, Unit, null) { refreshStations() }
    fun units(metric: Boolean) = ask(Control.OTHER, Unit, null) { units(metric) }
    fun resetEcoSense() = ask(Control.OTHER, Unit, null) { resetEcoSense() }
    fun nextBand() = ask(Control.OTHER, Unit, null) { nextRadioBand() }
    fun storePreset(position: Int) = ask(Control.OTHER, Unit, null) { storeRadioPreset(position) }
    private var preset: Job? = null; private var presetSpeaks = false
    /** Asks for everything in [want] that is not so yet, one thing after the other. Anything the user presses meanwhile ends it. */
    fun climate(want: ClimatePreset) {
        preset?.cancel()
        preset = scope.launch { for ((control, step) in want.steps()) {
            val now = vehicle().climate ?: return@launch; val present = reading(control, now)
            // A switch this car does not report is left alone.
            if (present == null || present == want.wants(control)) continue
            presetSpeaks = true; try { step() } finally { presetSpeaks = false }
            requests.first { control !in it.waiting }
            if (reading(control, vehicle().climate ?: return@launch) != want.wants(control) && requests.value.problem != null && "confirm" !in requests.value.problem!!) return@launch
        } }
    }
    private fun reading(control: Control, a: org.opensense.core.model.LiveClimate): Any? = when (control) { Control.TEMPERATURE -> a.target; Control.FAN -> a.fanLevel; Control.VENT -> a.mode; Control.AC -> a.ac; Control.AUTO -> a.auto; Control.ECON -> a.econ; Control.RECIRCULATE -> a.recirculate; else -> a.rear }
    fun clear() { preset?.cancel(); jobs.values.toList().forEach { it.cancel() }; jobs.clear(); mutable.value = Requests() }

    private fun ask(control: Control, value: Any, reading: ((LiveVehicle) -> Any?)?, gather: Boolean = false, send: CarControls.() -> CommandStatus) {
        if (!presetSpeaks && control <= Control.REAR) preset?.cancel()
        jobs.remove(control)?.cancel()
        mutable.update { Requests(it.waiting + (control to value)) }
        jobs[control] = scope.launch {
            if (gather) delay(settle)
            var status = controls().send(); var tries = 1
            while ((status == CommandStatus.RATE_LIMITED || status == CommandStatus.BUSY) && tries++ < 6) { delay(retry); status = controls().send() }
            val problem = when (status) {
                CommandStatus.QUEUED -> if (reading == null || confirmed(reading, value)) null else "Sent, but the car hasn’t confirmed it."
                CommandStatus.BUSY -> "The head unit is busy. Try again in a moment."
                else -> "The car isn’t ready for that yet."
            }
            jobs.remove(control)
            mutable.update { Requests(it.waiting - control, problem) }
        }
    }
    /** The head unit moves the fan and the temperature one step at a time. While the reading still moves, the car is working on it. */
    private suspend fun confirmed(reading: (LiveVehicle) -> Any?, value: Any): Boolean {
        var last = reading(vehicle())
        repeat(MOST_STEPS) {
            val next = withTimeoutOrNull(confirm) { listOf(readings.map(reading).first { it == value || it != last }) } ?: return false
            if (next[0] == value) return true
            last = next[0]
        }
        return false
    }
    private companion object { const val MOST_STEPS = 30 }
    private val ClimateSwitch.control get() = when (this) {
        ClimateSwitch.AC -> Control.AC; ClimateSwitch.AUTO -> Control.AUTO; ClimateSwitch.ECON -> Control.ECON
        ClimateSwitch.RECIRCULATE -> Control.RECIRCULATE; ClimateSwitch.REAR -> Control.REAR
    }
}

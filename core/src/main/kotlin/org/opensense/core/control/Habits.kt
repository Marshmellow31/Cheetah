package org.opensense.core.control

import org.opensense.core.model.*
import org.opensense.core.protocol.ClimateSwitch
import java.time.DayOfWeek

/** A whole climate setting that one tap asks for. The fan counts from 0 to 7; [vent] is the car's own number. */
data class ClimatePreset(val temperature: Double, val fan: Int, val vent: Int, val ac: Boolean, val recirculate: Boolean, val auto: Boolean = false, val econ: Boolean = false) {
    fun text() = listOf(temperature, fan, vent, ac, recirculate, auto, econ).joinToString(",")
    /** In words, for a row in the settings. */
    val words get() = "%.1f°, ".format(temperature) + if (auto) "automatic" else if (fan == 0) "fan off" else "fan $fan"
    companion object {
        /** As cold and as fast as it goes, and only the air already inside. */
        val COOL = ClimatePreset(17.0, 7, Airflow.FACE.code, ac = true, recirculate = true)
        /** Dry, warm air from outside takes the mist off the glass. */
        val CLEAR = ClimatePreset(26.0, 6, Airflow.SCREEN.code, ac = true, recirculate = false)
        /** What is set now; null until the car has said all of it. */
        fun of(now: LiveClimate?): ClimatePreset? { now ?: return null
            return ClimatePreset(now.target ?: return null, now.fanLevel ?: return null, now.mode?.takeIf { it in 1..5 } ?: return null, now.ac ?: return null, now.recirculate ?: return null, now.auto == true, now.econ == true) }
        fun read(text: String?): ClimatePreset? = runCatching { text!!.split(",").let { p -> require(p.size == 7); ClimatePreset(p[0].toDouble(), p[1].toInt(), p[2].toInt(), p[3].toBooleanStrict(), p[4].toBooleanStrict(), p[5].toBooleanStrict(), p[6].toBooleanStrict()) } }
            .getOrNull()?.takeIf { it.temperature in 17.0..32.0 && it.fan in 0..7 && it.vent in 1..5 }
    }
}

/** What the car does by itself, as the user switched it. [home] and [work] are addresses for the maps app. */
data class Habits(val usual: ClimatePreset? = null, val climate: Boolean = false, val trip: Boolean = false, val directions: Boolean = false, val home: String = "", val work: String = "",
    val aloud: Boolean = true, val breaks: Boolean = true, val louder: Boolean = false, val doors: Boolean = true, val lamps: Boolean = true, val timer: Boolean = false)

enum class Destination(val title: String) { HOME("Home"), WORK("Work") }
/** Where a drive that starts now most likely goes: to work on a weekday morning, home from five in the evening. */
fun likelyDestination(day: DayOfWeek, hour: Int): Destination? = when { hour >= 17 -> Destination.HOME; hour in 5..11 && day < DayOfWeek.SATURDAY -> Destination.WORK; else -> null }

/** Lets something happen once for each drive, and not again when the connection only dropped for a moment. Times in milliseconds. */
class OncePerDrive(private val sameDrive: Long = StartSound.SAME_DRIVE) {
    private var left: Long? = null; private var done = false; private var on = false
    fun begin(now: Long) { if (!on && left?.let { now - it < sameDrive } != true) done = false; on = true }
    fun end(now: Long) { if (on) left = now; on = false }
    /** @return true the first time. */
    fun take() = !done.also { done = true }
}

/** Counts the time at the wheel, and when it is time for a break. Ten minutes of standing still or away from the car count as one. */
class BreakTimer(private val every: Long = 2 * HOUR, private val rest: Long = 10 * MINUTE, private val later: Long = 30 * MINUTE) {
    private var since: Long? = null; private var heard = 0L; private var still: Long? = null; private var next = every
    /** A break is due now. */
    var due = false; private set
    /** @param speed null when it is not known; then being connected counts as driving. @return true when the driver should be told. */
    fun tick(now: Long, speed: Int?): Boolean {
        if (since != null && now - heard >= rest) reset()
        heard = now
        if (speed == 0) { val from = still ?: now.also { still = it }; if (now - from >= rest) { reset(); still = from }; if (since == null) return false } else still = null
        val from = since ?: now.also { since = it }
        if (due || now - from < next) return false
        due = true; return true
    }
    fun driven(now: Long): Long = since?.let { now - it } ?: 0
    /** Not now: ask again after half an hour. */
    fun later(now: Long) { if (due) { due = false; next = driven(now) + later } }
    private fun reset() { since = null; still = null; due = false; next = every }
    companion object { const val MINUTE = 60_000L; const val HOUR = 60 * MINUTE }
}

/**
 * A little louder as the road gets louder: one step each at 50, 75, 95 and 115 km/h. Only the steps it added are taken back,
 * so what the driver sets in between stays. Nothing happens without a speed or while the sound is off.
 */
class SpeedVolume(private val most: Int) {
    private var added = 0; private var wanted: Int? = null; private var askedAt = 0L
    fun begin() { added = 0; wanted = null }
    /** @return the volume to ask for, or null. */
    fun step(speed: Int?, media: LiveMedia?, on: Boolean, now: Long): Int? {
        val volume = media?.volume ?: return null
        // The car answers in its own time; until then its reading is the old one.
        if (wanted != null) { if (volume != wanted && now - askedAt < ANSWER) return null; wanted = null }
        if (volume == 0 || media.playing != true) return null
        val target = if (!on) 0 else if (speed == null) added else STEPS.indices.count { speed >= STEPS[it] - if (it < added) SLACK else 0 }
        if (target == added) return null
        val next = (volume + if (target > added) 1 else -1).coerceIn(1, most)
        added += if (target > added) (if (next == volume) return null else 1) else -1
        if (next == volume) return null
        wanted = next; askedAt = now; return next
    }
    companion object { val STEPS = intArrayOf(50, 75, 95, 115); const val SLACK = 10; const val ANSWER = 5_000L }
}

/**
 * What the car said last, for after you walked away. The driver's own door is left out, because it is always open then, and
 * so is a door that had only just opened: the head unit switches off while people are still getting out.
 */
class LastWords(private val driver: Opening = Opening.FRONT_RIGHT, private val settled: Long = 20_000, private val fresh: Long = 180_000) {
    data class Left(val open: List<Opening>, val lamps: Boolean) { val nothing get() = open.isEmpty() && !lamps }
    private val since = HashMap<Opening, Long>(); private var heard: Long? = null; private var lamps = false
    fun heard(v: LiveVehicle, now: Long) { val open = v.open ?: return
        heard = now; since.keys.retainAll(open.toSet()); open.forEach { since.putIfAbsent(it, now) }; lamps = v.ignition == Ignition.ACCESSORY && v.parkLamp == 1 }
    /** Asked once, when the phone leaves the car. */
    fun left(now: Long): Left { val last = heard ?: return Left(emptyList(), false); val stale = now - last > fresh
        val found = if (stale) Left(emptyList(), false) else Left(Opening.entries.filter { it != driver && since[it]?.let { from -> last - from >= settled } == true }, lamps)
        heard = null; since.clear(); lamps = false; return found }
}

/** The steps from what is set now to [preset], in the order the car takes them best. Automatic comes last, as any other step ends it. */
internal fun ClimatePreset.steps(): List<Pair<Control, CarActions.() -> Unit>> = buildList {
    if (!auto) add(Control.AUTO to { switch(ClimateSwitch.AUTO, false) })
    if (!econ) add(Control.ECON to { switch(ClimateSwitch.ECON, false) })
    add(Control.TEMPERATURE to { temperature(temperature) })
    if (!auto) { add(Control.FAN to { fan(fan) }); add(Control.VENT to { vent(vent) }) }
    add(Control.AC to { switch(ClimateSwitch.AC, ac) }); add(Control.RECIRCULATE to { switch(ClimateSwitch.RECIRCULATE, recirculate) })
    if (econ) add(Control.ECON to { switch(ClimateSwitch.ECON, true) })
    if (auto) add(Control.AUTO to { switch(ClimateSwitch.AUTO, true) })
}
/** Whether the car is set like this. With the automatic on, it chooses the fan and the vents itself. */
fun ClimatePreset.isSet(now: LiveClimate?): Boolean = now != null && now.target == temperature && (now.auto == true) == auto && (auto || now.fanLevel == fan && now.mode == vent && now.ac == ac && now.recirculate == recirculate)
internal fun ClimatePreset.wants(control: Control): Any = when (control) { Control.TEMPERATURE -> temperature; Control.FAN -> fan; Control.VENT -> vent; Control.AC -> ac; Control.RECIRCULATE -> recirculate; Control.ECON -> econ; else -> auto }

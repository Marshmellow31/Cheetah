package org.opensense.app.ui

import androidx.compose.runtime.*
import org.opensense.app.vehicle.LastSeen
import org.opensense.car3d.*
import org.opensense.core.alerts.*
import org.opensense.core.control.Control
import org.opensense.core.control.Requests
import org.opensense.core.garage.WarningPreferences
import org.opensense.core.model.*
import org.opensense.core.protocol.MediaAction
import org.opensense.core.session.*

enum class Phase { LIVE, DEMO, WAITING, AWAY }

/** The car as the screens see it: live readings, or the last ones when the phone is away from it. */
@Immutable class CarNow(val link: VehicleLinkState, val demo: Boolean, seen: LastSeen?, val asked: Requests, val limits: WarningPreferences, val unit: PressureUnit, sensors: Boolean? = null, val setup: HealthSetup = HealthSetup()) {
    val phase = when {
        demo -> Phase.DEMO
        link.link == VehicleLink.ACTIVE && (link.vehicle.range ?: link.vehicle.doors ?: link.vehicle.climate ?: link.vehicle.media ?: link.vehicle.tyres) != null -> Phase.LIVE
        link.inProgress -> Phase.WAITING
        else -> Phase.AWAY
    }
    /** Readings are arriving now, so controls make sense. */
    val near = phase == Phase.LIVE || phase == Phase.DEMO
    val v: LiveVehicle = if (near) link.vehicle else seen?.vehicle ?: LiveVehicle()
    val seenAt: Long? = seen?.time
    /** This variant was built without tyre sensors and never sent a pressure, so its silence says nothing about the tyres. */
    val noTyreSensors = !demo && sensors == false && v.tyres == null
    val alerts: List<CarAlert> = if (phase == Phase.WAITING) emptyList() else CarAlerts.of(if (near) v else v.copy(doors = null, parkLamp = null), limits, unit, setup.takeIf { it.on }?.normal)
    /** The car's own test readings; null until they were compared once and while none arrive. */
    val health: HealthView? = if (near && setup.on) v.health?.let { live -> setup.normal?.let { HealthView(live, it) } } else null
    /** Not offered once the car stayed silent. */
    val offersHealth = setup.answered != false && (setup.on || setup.normal == null)
    val open: List<Opening> get() = if (near) v.open.orEmpty() else emptyList()
    val status = when (phase) { Phase.LIVE -> "Connected"; Phase.DEMO -> "Demo, sample values"; Phase.WAITING -> "Connecting"; Phase.AWAY -> "Not connected" }
    /** What was asked for wins over the reading until the car answers or time runs out. */
    @Suppress("UNCHECKED_CAST") fun <T> wish(control: Control, reading: T?): T? = asked.waiting[control] as T? ?: reading
    fun waits(control: Control) = control in asked.waiting
    val target get() = wish(Control.TEMPERATURE, v.climate?.target)
    /** The third row’s own air, as the car last confirmed or as just asked for. */
    val rearAir get() = near && wish(Control.REAR, v.climate?.rear) == true
    val fan get() = wish(Control.FAN, v.climate?.fanLevel)
    val playing get() = wish(Control.PLAYING, v.media?.playing)
    val volume get() = wish(Control.VOLUME, v.media?.volume)
    val source get() = wish(Control.SOURCE, v.media?.source)
    /** One line about what is on, for the small players. */
    val nowPlaying: String? get() = v.media?.let { m -> when {
        m.source == null && m.title == null -> null
        playing == false -> if (source == 4) "Muted" else "Paused"
        source == 4 -> m.station?.let { "$it ${bandName(m.radioBand)}" } ?: "Radio"
        else -> m.title?.ifBlank { null } ?: SOURCES.firstOrNull { it.code == source }?.label
    } }
}
val LocalCar = compositionLocalOf<CarNow> { error("no car") }

class Source(val label: String, val code: Int, val action: MediaAction, val icon: Ic)
val SOURCES = listOf(Source("Radio", 4, MediaAction.RADIO, Ic.RADIO), Source("USB", 1, MediaAction.USB, Ic.USB), Source("Bluetooth", 3, MediaAction.BLUETOOTH, Ic.BT), Source("iPod", 0, MediaAction.IPOD, Ic.IPOD), Source("AUX", 2, MediaAction.AUX, Ic.AUX), Source("CD", 5, MediaAction.CD, Ic.CD))
fun bandName(code: Int?) = listOf("FM", "FM 1", "FM 2", "Auto FM", "AM", "AM 1", "AM 2", "Auto AM").getOrNull(code ?: -1).orEmpty()
fun isAm(code: Int?) = code in 4..7

val Opening.part get() = when (this) { Opening.FRONT_LEFT -> Part.FRONT_LEFT; Opening.FRONT_RIGHT -> Part.FRONT_RIGHT; Opening.REAR_LEFT -> Part.REAR_LEFT
    Opening.REAR_RIGHT -> Part.REAR_RIGHT; Opening.TAILGATE -> Part.TAILGATE; Opening.BONNET -> Part.BONNET }
val Opening.pin get() = when (this) { Opening.FRONT_LEFT -> Pin.DOOR_FRONT_LEFT; Opening.FRONT_RIGHT -> Pin.DOOR_FRONT_RIGHT; Opening.REAR_LEFT -> Pin.DOOR_REAR_LEFT
    Opening.REAR_RIGHT -> Pin.DOOR_REAR_RIGHT; Opening.TAILGATE -> Pin.TAILGATE; Opening.BONNET -> Pin.BONNET }
val Opening.short get() = label.removeSuffix(" door")
val Wheel.tyre get() = when (this) { Wheel.FRONT_LEFT -> Tyre.FRONT_LEFT; Wheel.FRONT_RIGHT -> Tyre.FRONT_RIGHT; Wheel.REAR_LEFT -> Tyre.REAR_LEFT; Wheel.REAR_RIGHT -> Tyre.REAR_RIGHT; Wheel.SPARE -> null }
val Wheel.pin get() = when (this) { Wheel.FRONT_LEFT -> Pin.WHEEL_FRONT_LEFT; Wheel.FRONT_RIGHT -> Pin.WHEEL_FRONT_RIGHT; Wheel.REAR_LEFT -> Pin.WHEEL_REAR_LEFT; Wheel.REAR_RIGHT -> Pin.WHEEL_REAR_RIGHT; Wheel.SPARE -> null }

/** The colour of the air, from ice through white to amber, as the climate dial shows it. */
fun airColour(target: Double?): FloatArray { val warm = airWarmth(target)
    val from = if (warm < .5f) floatArrayOf(.28f, .68f, 1f) else floatArrayOf(.80f, .86f, .92f); val to = if (warm < .5f) floatArrayOf(.80f, .86f, .92f) else floatArrayOf(1f, .58f, .22f); val part = if (warm < .5f) warm * 2 else warm * 2 - 1
    return FloatArray(3) { from[it] + (to[it] - from[it]) * part }
}
/** 0 is cool, at everyday settings up to 23°; 1 is warm, from 28°. */
fun airWarmth(target: Double?) = (((target ?: 23.0) - 23) / 5).coerceIn(0.0, 1.0).toFloat()
/** Puts what the car is doing right now onto the picture for a screen. */
fun Pose.live(now: CarNow, shot: Shot, dark: Boolean, recordingSpeed: Float = 0f): Pose = with {
    if (!dark) this[Pose.DAYLIGHT] = 1f
    if (shot in setOf(Shot.CAR, Shot.DOORS, Shot.WARNINGS, Shot.GARAGE, Shot.TRIPS, Shot.TYRES)) now.open.forEach { open(it.part, if (it == Opening.TAILGATE || it == Opening.BONNET) .8f else .85f) }
    if (shot in setOf(Shot.CAR, Shot.DOORS, Shot.WARNINGS, Shot.TYRES, Shot.AWAY)) now.alerts.forEach { a -> a.wheel?.tyre?.let { glow(it) } }
    if (!now.near) return@with
    val faults = now.alerts.filter { it.part != null }
    if (shot.name.startsWith("HEALTH")) faults.forEach { fault(it.part!!.organ, it.stop) }
    // On the everyday picture only what is wrong shows through, and only then.
    if ((shot == Shot.CAR || shot == Shot.WARNINGS) && faults.isNotEmpty()) { this[Pose.GLASS] = .7f; this[Pose.DEEP] = .9f; faults.forEach { this[Pose.GLOW + it.part!!.organ.ordinal] = 1.5f; fault(it.part!!.organ, it.stop) } }
    val air = airColour(now.target); air(air[0], air[1], air[2])
    if (shot == Shot.CLIMATE) { this[Pose.FAN] = (now.fan ?: 0) / 7f; this[Pose.REAR] = if (now.rearAir) 1f else 0f }
    if (shot == Shot.MEDIA || shot == Shot.RADIO) this[Pose.SCREEN] = if (now.playing == false) .3f else 1f
    if (shot == Shot.DRIVE || shot == Shot.CAR) this[Pose.SPEED] = (now.v.speed ?: 0).toFloat()
    if (shot == Shot.RECORD) this[Pose.SPEED] = recordingSpeed
    if (shot == Shot.CAR || shot == Shot.DOORS) if (now.v.parkLamp == 1) { this[Pose.HEADLAMPS] = 1f; this[Pose.TAIL_LAMPS] = 1f }
}

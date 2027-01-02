package org.opensense.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opensense.app.OpenSenseViewModel
import org.opensense.car3d.Window
import org.opensense.core.control.*
import org.opensense.core.model.Airflow
import org.opensense.core.protocol.ClimateSwitch
import org.opensense.core.protocol.VehicleCommands
import kotlin.math.*

@Composable private fun climateReady() = LocalCar.current.let { it.near && it.v.climate?.hasStatus == true }
/** The colour the chosen temperature feels like. */
@Composable private fun airTone(): Color { val t = LocalCar.current.target ?: return C.ink; val w = airWarmth(t); return if (w < .5f) lerp(C.ice, C.ink, w * 2) else lerp(C.ink, C.amber, w * 2 - 1) }

/** The sizes of the dial, in parts of its own width: how high it is, where the middle of its circle lies and how large that is. */
internal enum class Dial(val wide: Float, val high: Float, val base: Float, val round: Float, val stroke: Float, val thumb: Float, val number: Int, val key: Dp, val side: Dp) {
    /** Large enough to be caught without looking. */
    BIG(350f, 190f, 166f, 150f, 16f, 19f, 60, 54.dp, 52.dp), SMALL(342f, 136f, 124f, 110f, 9f, 14f, 58, 52.dp, 0.dp) }
@Composable internal fun TempDial(model: OpenSenseViewModel, d: Dial = Dial.BIG) {
    val car = LocalCar.current; val tone = airTone(); val c = C; val can = climateReady() && car.v.climate?.target != null; val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Under the finger the dial follows at once; the car is told when the finger rests, and answers in its own time.
    var finger by remember { mutableStateOf<Double?>(null) }; val target = finger ?: car.target
    val eased by animateFloatAsState((((target ?: 17.0) - 17) / 15).coerceIn(0.0, 1.0).toFloat(), if (finger != null) androidx.compose.animation.core.spring(stiffness = 1_800f) else androidx.compose.animation.core.spring(), label = "dial"); val part = eased
    val thumb by animateFloatAsState(if (finger != null) d.thumb + 4 else d.thumb, label = "thumb")
    Box(Modifier.fillMaxWidth().aspectRatio(d.wide / d.high).then(if (can) Modifier.slidesRound((target ?: 22.0).toFloat(), 17f..32f, 29, "Temperature", "${target?.one()} degrees",
        // Anywhere outside the number will do; the two buttons inside take their own touches.
        grab = { x, y, w, h -> hypot(x - w / 2f, h * d.base / d.high - y) / (w * d.round / d.wide) > .52f },
        at = { x, y, w, h -> val up = h * d.base / d.high - y; (1 - (atan2(up.coerceAtLeast(0f), x - w / 2f) / PI.toFloat())) * 15 + 17 },
        held = { if (!it) finger = null }) { val next = (it * 2).roundToInt() / 2.0; if (next != (finger ?: car.target)) { touch.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick); model.actions.temperature(next) }; finger = next } else Modifier)) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / d.wide; val middle = Offset(size.width / 2, d.base * u); val r = d.round * u; val stroke = Stroke(d.stroke * u, cap = StrokeCap.Round); val box = Size(r * 2, r * 2); val corner = middle - Offset(r, r)
            drawArc(c.line, 180f, 180f, false, corner, box, style = stroke)
            if (target != null) { val color = if (can) tone else c.muted; drawArc(color, 180f, 180f * part, false, corner, box, style = stroke); val a = PI * (1 - part); val at = middle + Offset((r * cos(a)).toFloat(), -(r * sin(a)).toFloat()); drawCircle(c.ink, thumb * u, at); if (d == Dial.BIG) drawCircle(if (c.dark) lerp(color, c.ground, .25f) else color, 7 * u, at) }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = if (d == Dial.BIG) 2.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) { Outside()
            Big(target?.one() ?: "—", d.number, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, if (finger == null && car.waits(Control.TEMPERATURE)) C.muted else C.ink, align = TextAlign.Center, max = 1) }
        RoundBtn(Ic.MINUS, "Cooler", Modifier.align(Alignment.BottomStart).padding(start = d.side, bottom = if (d == Dial.BIG) 12.dp else 0.dp), d.key, enabled = can) { model.actions.warmer(-.5) }
        RoundBtn(Ic.PLUS, "Warmer", Modifier.align(Alignment.BottomEnd).padding(end = d.side, bottom = if (d == Dial.BIG) 12.dp else 0.dp), d.key, enabled = can) { model.actions.warmer(.5) }
    }
}
/** One tap for a whole setting. "My usual" keeps what is set now the first time, and again when it is held. */
@Composable internal fun QuickRow(model: OpenSenseViewModel, modifier: Modifier = Modifier, height: Dp = 50.dp) { val car = LocalCar.current; val habits by model.habits.collectAsStateWithLifecycle(); val usual = model.usual(habits); val now = car.v.climate; val can = climateReady() && ClimatePreset.of(now) != null
    var asked by remember { mutableStateOf<ClimatePreset?>(null) }; val busy = car.asked.waiting.keys.any { it < Control.REAR }; LaunchedEffect(asked, busy) { if (!busy && asked != null) { kotlinx.coroutines.delay(900); asked = null } }
    fun keep() { model.said.tryEmit(if (model.keepUsual()) "Saved as your usual. Hold the button to change it." else "The car hasn’t told its settings yet.") }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { listOf("Cool down" to ClimatePreset.COOL, "Clear glass" to ClimatePreset.CLEAR, "My usual" to usual).forEachIndexed { i, (name, want) ->
        val on = can && want != null && (want == asked || asked == null && want.isSet(now)); val shape = RoundedCornerShape(height / 2)
        Box(Modifier.weight(1f).height(height).clip(shape).background(if (on) C.ice else C.raised).combinedClickable(enabled = can, role = Role.Button, onLongClickLabel = if (i == 2) "Save what is set now" else null, onLongClick = if (i == 2) ({ keep() }) else null) { if (want == null) keep() else { asked = want; model.actions.climate(want) } }.semantics { selected = on }.padding(horizontal = 6.dp), Alignment.Center) { Txt(name, size = 15, weight = Bold, color = if (on) C.ground else if (can) C.ink else C.faint, max = 1) } } }
}
/** Shown only when the car sends it. */
@Composable private fun Outside(modifier: Modifier = Modifier) { val car = LocalCar.current; car.v.climate?.outside?.takeIf { car.near }?.let { Txt("${it.whole()}° outside", modifier, 14, color = C.muted, max = 1) } }
@Composable internal fun FanRow(model: OpenSenseViewModel) {
    val car = LocalCar.current; val can = climateReady(); val fan = car.fan ?: 0; val tone = if (car.waits(Control.FAN)) C.muted else airTone()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        RoundBtn(Ic.FAN, "Fan off", size = 48.dp, back = Color.Transparent, color = if (fan > 0) tone else C.muted, enabled = can, glyph = 26.dp) { model.actions.fan(0) }
        Row(Modifier.weight(1f)) { (1..7).forEach { n -> Box(Modifier.weight(1f).height(48.dp).selectable(fan == n, enabled = can, role = Role.RadioButton) { model.actions.fan(n) }.semantics { contentDescription = "Fan $n" }.padding(horizontal = 3.dp), Alignment.Center) {
            Box(Modifier.fillMaxWidth().height((6 + n * 4).dp).background(if (n <= fan) tone else C.line, RoundedCornerShape(4.dp))) } } }
    }
}
private class Vent(val air: Airflow, val name: String, val thin: String, val person: Boolean = true)
private const val PERSON = "M8.200 12.200l1.600 7.600h7l2.700 5.700"
private val AIR = listOf(Vent(Airflow.FACE, "Face", "M29 9.5H17.5M20.8 6.2l-3.3 3.3 3.3 3.3"), Vent(Airflow.FACE_FEET, "Both", "M29 7.5H17.5M20.5 4.5l-3 3 3 3M31 22.5h-7.5M26.5 19.5l-3 3 3 3"), Vent(Airflow.FEET, "Feet", "M31 22.5h-7.5M26.5 19.5l-3 3 3 3"),
    Vent(Airflow.FEET_SCREEN, "Feet, glass", "M31 22.5h-7.5M26.5 19.5l-3 3 3 3M16 13.2C18.5 5.2 26.5 3.7 30.5 8.5M20.5 11.7c1.3-1.1-.6-2.4.6-3.6M25 10.7c1.3-1.1-.6-2.4.6-3.6"), Vent(Airflow.SCREEN, "Glass", "M4.5 19.5C8 5.5 24 5.5 27.5 19.5zM11 24.5c2-1.8-1-3.7 1-5.5s-1-3.7 1-5.5M18.5 24.5c2-1.8-1-3.7 1-5.5s-1-3.7 1-5.5", false))
@Composable internal fun VentRow(model: OpenSenseViewModel) {
    val car = LocalCar.current; val can = climateReady(); val mode = car.wish(Control.VENT, car.v.climate?.mode); val body = remember { PathParser().parsePathString(PERSON).toPath() }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { AIR.forEach { vent ->
        val on = vent.air.code == mode && can; val color = if (on) C.ink else if (can) C.muted else C.faint; val air = if (on) C.ice else color; val path = remember(vent) { PathParser().parsePathString(vent.thin).toPath() }
        Column(Modifier.weight(if (vent.name.length > 6) 1.25f else 1f).clip(RoundedCornerShape(18.dp)).background(if (on) C.raised else Color.Transparent).selectable(on, enabled = can, role = Role.RadioButton) { model.actions.vent(vent.air.code) }.semantics { contentDescription = vent.air.label }.padding(vertical = 7.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Canvas(Modifier.size(34.dp, 30.dp)) { scale(size.width / 32f, Offset.Zero) { drawPath(path, if (vent.person) air else color, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)); if (vent.person) { drawPath(body, color, style = Stroke(3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawCircle(color, 2.9f, Offset(7.6f, 6f)) } } }
            Txt(vent.name, size = 13, weight = Bold, color = color, max = 1)
        }
    } }
}
@Composable internal fun SwitchRow(model: OpenSenseViewModel) {
    val car = LocalCar.current; val a = car.v.climate; val can = climateReady(); var turning by remember { mutableStateOf(false) }
    // As in the original: the button only opens the way, the blower in the back has its own knob.
    LaunchedEffect(turning, a?.rear) { if (turning && a?.rear == true) { turning = false; model.said.tryEmit("Rear AC is on. Turn on the blower at the third row too.") } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        listOf(Triple("AC", ClimateSwitch.AC, car.wish(Control.AC, a?.ac)), Triple("Auto", ClimateSwitch.AUTO, car.wish(Control.AUTO, a?.auto)), Triple("Eco", ClimateSwitch.ECON, car.wish(Control.ECON, a?.econ)),
            Triple("Recirculate", ClimateSwitch.RECIRCULATE, car.wish(Control.RECIRCULATE, a?.recirculate)), Triple("Rear AC", ClimateSwitch.REAR, car.wish(Control.REAR, a?.rear))).forEach { (name, which, on) ->
            val lit = on == true && can; val color = if (lit) C.ground else if (can) C.ink else C.faint
            Column(Modifier.weight(when (which) { ClimateSwitch.RECIRCULATE -> 1.42f; ClimateSwitch.REAR -> 1.14f; else -> 1f }).height(58.dp).clip(RoundedCornerShape(20.dp)).background(if (lit) C.ink else C.card).toggleable(on == true, enabled = can && on != null, role = Role.Switch) { if (which == ClimateSwitch.REAR) turning = it; model.actions.switch(which, it) }, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Glyph(when (which) { ClimateSwitch.AC -> Ic.SNOW; ClimateSwitch.AUTO -> Ic.AUTO; ClimateSwitch.ECON -> Ic.LEAF; ClimateSwitch.RECIRCULATE -> Ic.RECIRC; ClimateSwitch.REAR -> Ic.REAR_AC }, 23.dp, color, 1.7f); Txt(name, size = 13, weight = Bold, color = color, max = 1) }
        }
    }
}
/** Climate or media: both always in plain sight, the chosen one filled in. The second also says what is on. */
@Composable private fun CabinTabs(on: String, tight: Boolean = false) { val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().height(if (tight) 58.dp else 76.dp).padding(start = if (tight) 0.dp else 16.dp, end = if (tight) 24.dp else 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f).height(48.dp).background(C.card, CircleShape).padding(4.dp)) { listOf(Triple("climate", "Climate", Ic.FAN), Triple("media", LocalCar.current.let { c -> if (c.playing == false) null else c.nowPlaying } ?: "Media", Ic.MUSIC)).forEach { (id, name, icon) -> val chosen = id == on; val color = if (chosen) C.ground else C.ink
            Row(Modifier.weight(if (id == "media") 1f else .8f).semantics { if (id == "media") contentDescription = "Media" }.fillMaxHeight().clip(CircleShape).background(if (chosen) C.ink else Color.Transparent).selectable(chosen, role = Role.Tab) { nav.go(id) }, Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Spacer(Modifier.width(5.dp)); Glyph(icon, 18.dp, color, 1.8f); Txt(name, Modifier.weight(1f, fill = false).padding(end = 10.dp), 15, Bold, color, max = 1) } } }
        if (!tight) Corner(gear = false)
    }
}
/** Said once at the top of controls that cannot work yet. */
@Composable internal fun NeedsCar() { val car = LocalCar.current; val nav = LocalNav.current
    if (car.phase == Phase.AWAY) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Txt("Connect to your car to use this.", Modifier.weight(1f), color = C.muted); Btn("Connect", kind = Kind.CARD, icon = Ic.BT, height = 48.dp) { nav.go("connect") } }
    else if (car.phase == Phase.WAITING) Txt("Waiting for the first readings…", color = C.muted)
}
@Composable internal fun ClimateScreen(model: OpenSenseViewModel) { val room = LocalRoom.current
    when (room.window) {
        Window.PHONE -> Page(top = { CabinTabs("climate") }) { CarGap(if (LocalCar.current.phase == Phase.AWAY) 100.dp else 165.dp)
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .16f to C.ground)).padding(horizontal = 20.dp).padding(bottom = 14.dp), Arrangement.spacedBy(13.dp)) { NeedsCar(); TempDial(model); QuickRow(model); FanRow(model); VentRow(model); SwitchRow(model) } }
        Window.PHONE_SIDEWAYS -> BoxWithConstraints(Modifier.fillMaxSize()) { val free = maxWidth - minOf(354.dp, maxWidth * .5f)
            Page(panel = 354.dp, top = { CabinTabs("climate", true) }) { Column(Modifier.padding(end = 24.dp), Arrangement.spacedBy(if (LocalCar.current.near) 8.dp else 3.dp)) { NeedsCar(); TempRow(model, if (LocalCar.current.near) 48 else 42); FanRow(model); VentRow(model); SwitchRow(model) } }
            QuickRow(model, Modifier.align(Alignment.BottomStart).width(free - 12.dp).padding(start = 4.dp, bottom = 16.dp), 48.dp) }
        else -> TabletCabin(model, room)
    }
}
/** On a tablet there is room for climate and media at once. */
@Composable private fun TabletCabin(model: OpenSenseViewModel, room: Room) {
    if (room.window == Window.TABLET) Page(wide = true, top = { Row(Modifier.fillMaxWidth().height(84.dp).padding(start = 44.dp, end = 28.dp), verticalAlignment = Alignment.CenterVertically) { Txt("Cabin", Modifier.weight(1f).semantics { heading() }, 24, Bold); Corner() } }) {
        CarGap(room.height * .42f)
        Row(Modifier.padding(horizontal = 44.dp).padding(bottom = 30.dp), Arrangement.spacedBy(60.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp)) { NeedsCar(); TempDial(model); QuickRow(model); FanRow(model); VentRow(model); SwitchRow(model) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(20.dp)) { SourceRow(model); Now(model, 60); PlayRow(model, 92.dp, 68.dp); VolumeSlab(model) }
        }
    } else Page(panel = 376.dp, top = { Row(Modifier.fillMaxWidth().padding(top = 22.dp, end = 28.dp), Arrangement.End) { Corner() } }) {
        Column(Modifier.padding(end = 34.dp), Arrangement.spacedBy(14.dp)) { NeedsCar(); TempDial(model, Dial.SMALL); QuickRow(model, height = 48.dp); FanRow(model); VentRow(model); SwitchRow(model); Line(); SourceRow(model); Now(model, 34); PlayRow(model, 64.dp, 56.dp); VolumeSlab(model, 50.dp) }
    }
}

@Composable internal fun SourceRow(model: OpenSenseViewModel) { val car = LocalCar.current; val have = car.v.media?.availableSources.orEmpty(); val can = car.near && car.v.media != null
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        // The original has no button for CD, so it is offered only when the car reports a player.
        SOURCES.filter { have.isEmpty() && it.code != 5 || it.code in have || it.code == car.source }.forEach { s -> val on = s.code == car.source && can; val color = if (on) C.ground else if (can) C.ink else C.faint
            Column(Modifier.weight(if (s.label.length > 6) 1.4f else 1f).height(58.dp).clip(RoundedCornerShape(20.dp)).background(if (on) C.ink else C.card).selectable(on, enabled = can, role = Role.RadioButton) { model.actions.source(s.action, s.code) }, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Glyph(s.icon, 21.dp, color, 1.7f); Txt(s.label, size = 13, weight = Bold, color = color, max = 1) } }
    }
}
/** The title, and beside it the way to the stations while the radio is on. */
@Composable private fun Now(model: OpenSenseViewModel, size: Int) { val nav = LocalNav.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { NowTitle(size) }; if (LocalCar.current.source == 4) Btn("Stations", kind = Kind.SOFT, icon = Ic.RADIO, height = 48.dp, size = 15) { nav.go("radio") } }
}
@Composable internal fun VolumeSlab(model: OpenSenseViewModel, height: Dp = 64.dp) { val car = LocalCar.current; val most = VehicleCommands.MAX_VOLUME; val now = car.volume; val can = car.near && now != null
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(22.dp)).background(C.raised).then(if (can) Modifier.slides(now!!.toFloat(), 0f..most.toFloat(), most - 1, "Volume", "$now of $most", { x, _, w, _ -> x / w * most }) { model.actions.volume(it.roundToInt()) } else Modifier), Alignment.CenterStart) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((now ?: 0) / most.toFloat()).background(if (C.dark) Color(0xFF3B444A) else Color(0xFFC3CDD3)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Ic.VOL); Txt("Volume", Modifier.weight(1f), weight = Bold); Txt(now?.toString() ?: "—", weight = Bold, color = if (car.waits(Control.VOLUME)) C.muted else C.ink) }
    }
}
@Composable internal fun MediaScreen(model: OpenSenseViewModel) { val room = LocalRoom.current
    when (room.window) {
        Window.PHONE -> Page(top = { CabinTabs("media") }) { CarGap(200.dp)
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .12f to C.ground)).padding(horizontal = 24.dp).padding(top = 30.dp, bottom = 16.dp), Arrangement.spacedBy(18.dp)) {
                NeedsCar(); Now(model, 48); PlayRow(model, 88.dp, 72.dp); VolumeSlab(model, 60.dp); SourceRow(model) } }
        Window.PHONE_SIDEWAYS -> Page(panel = 372.dp, top = { CabinTabs("media", true) }) { Column(Modifier.padding(end = 24.dp), Arrangement.spacedBy(if (LocalCar.current.near) 8.dp else 4.dp)) { NeedsCar(); Now(model, if (LocalCar.current.near) 34 else 28); PlayRow(model, 56.dp, 52.dp); VolumeSlab(model, 50.dp); SourceRow(model) } }
        else -> TabletCabin(model, room)
    }
}

@Composable internal fun RadioScreen(model: OpenSenseViewModel) = Page("Radio", panel = 390.dp, right = {
    val car = LocalCar.current; Btn(bandName(car.v.media?.radioBand).ifEmpty { "Band" }, kind = Kind.CARD, height = 48.dp, size = 15, enabled = car.near && car.v.media?.onRadio == true) { model.actions.nextBand() }
}) {
    val car = LocalCar.current; val m = car.v.media; val known by model.memory.stations.collectAsStateWithLifecycle(); val can = car.near && m?.onRadio == true; val flat = LocalRoom.current.flat; val preset = car.wish(Control.PRESET, m?.preset)
    val station: @Composable () -> Unit = { Big(m?.station?.takeIf { can } ?: "—", if (flat) 72 else 84, Modifier.fillMaxWidth(), align = TextAlign.Center, max = 1); if (!isAm(m?.radioBand)) TuningScale(m?.station?.trim()?.toFloatOrNull()?.takeIf { it in 87f..109f && can }) }
    val presets: @Composable (Modifier) -> Unit = { modifier -> Column(modifier) {
        listOf(1..3, 4..6).forEach { row -> Line(); Row { row.forEach { n -> val on = can && preset == n; val name = m?.presets?.get(n) ?: known["${m?.radioBand}-$n"]
            Row(Modifier.weight(1f).height(66.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(enabled = can, role = Role.Button, onLongClickLabel = "Save this station here", onLongClick = { model.actions.storePreset(n); model.said.tryEmit("Asked the car to save ${m?.station} as $n") }) { model.actions.preset(n) }.semantics { selected = on }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Txt("$n", Modifier.width(14.dp), 14, color = C.muted); Txt(name ?: "Preset", size = if (name == null) 16 else 22, weight = Medium, color = if (on) C.ink else C.muted, max = 1) } } } }
        Line() } }
    val more: @Composable () -> Unit = { if (can && m?.radioBand in listOf(3, 7)) Btn("Find stations again", Modifier.fillMaxWidth(), Kind.SOFT, height = 48.dp) { model.actions.refreshStations() } else if (can) Txt("Hold a number to save the station you’re on.", size = 14, color = C.muted) }
    val away: @Composable () -> Unit = { if (!can) if (car.near) Btn("Switch to the radio", Modifier.fillMaxWidth(), height = 48.dp) { model.actions.source(SOURCES[0].action, 4) } else NeedsCar() }
    val keys: @Composable () -> Unit = { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn("Back", Modifier.weight(1f), Kind.SOFT, Ic.PREV, 52.dp, enabled = can) { model.actions.skip(false) }
        Btn(if (car.playing == false) "Unmute" else "Mute", Modifier.weight(1f), Kind.SOFT, height = 52.dp, enabled = can) { model.actions.play(car.playing == false) }
        Btn("Next", Modifier.weight(1f), Kind.SOFT, Ic.SKIP, 52.dp, enabled = can) { model.actions.skip(true) }
    } }
    if (flat) { Spacer(Modifier.weight(1f)); Row(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(36.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) { station(); keys() }; Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) { away(); presets(Modifier); more() } }; Spacer(Modifier.weight(1f)); return@Page }
    CarGap(200.dp)
    Column(Modifier.fillMaxWidth().then(if (LocalRoom.current.phone) Modifier.background(Brush.verticalGradient(0f to Color.Transparent, .14f to C.ground)) else Modifier).padding(top = 28.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.padding(horizontal = 24.dp)) { away() }; station(); val side = Modifier.padding(horizontal = 24.dp); presets(side); Column(side) { more() }; Column(side) { keys() }
    }
}
@Composable private fun TuningScale(station: Float?) { val at by animateFloatAsState(station ?: 98f, androidx.compose.animation.core.tween(450), label = "tuning"); val measure = rememberTextMeasurer(); val style = textStyle(14, color = C.muted); val c = C
    Canvas(Modifier.fillMaxWidth().height(72.dp).clearAndSetSemantics {}) {
        val step = 56.dp.toPx(); val middle = size.width / 2
        for (half in 174..218) { val f = half / 2f; val x = middle + (f - at) * step; if (x < -40 || x > size.width + 40) continue
            val long = half % 4 == 0; drawLine(c.faint.copy(alpha = .7f), Offset(x, (if (long) 4 else 16).dp.toPx()), Offset(x, 42.dp.toPx()), 1.5.dp.toPx())
            if (long) { val t = measure.measure("${half / 2}", style); drawText(t, topLeft = Offset(x - t.size.width / 2f, 48.dp.toPx())) } }
        if (station != null) drawRoundRect(c.ice, Offset(middle - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), 48.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

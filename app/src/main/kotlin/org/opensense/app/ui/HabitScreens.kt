package org.opensense.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opensense.app.Notices
import org.opensense.app.OpenSenseViewModel
import org.opensense.core.session.VehicleLink

/** What the head unit can be put on when the car starts, by its own number. */
internal val STARTS = listOf("Bluetooth" to 3, "USB" to 1, "iPod" to 0, "AUX" to 2, "CD" to 5, "Radio" to 4, "Whatever was on" to null)

private class Moment(val id: String, val tab: String, val title: String, val note: String, val foot: String, val line: String)
private val MOMENTS = listOf(
    Moment("in", "Get in", "When you get in", "As soon as your phone joins the car.", "Recording by itself needs Location set to “Allow all the time”. Climate does not.",
        "M8 30V19l9-11h22l7 11 9 3v8h-5M14 30h22M8 30h1M17 19h25M28 8v11M42 34a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM13 34a4 4 0 1 0 0-8 4 4 0 0 0 0 8z"),
    Moment("drive", "Drive", "While you drive", "Nothing to press, and eyes on the road.", "Spoken by your phone, through the car’s speakers when it plays from Bluetooth.",
        "M31 36a16 16 0 1 0 0-32 16 16 0 0 0 0 32zM31 23a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM15 19l13 1M47 19l-13 1M31 23v13"),
    Moment("out", "Get out", "When you get out", "As your phone leaves the car.", "These use the last thing your car said before you left.",
        "M12 36V4h22v32M8 36h32M29 20v.1M40 20h14M49 14l6 6-6 6"))

/** What the car does by itself, in the order of a drive. */
@Composable internal fun HabitsScreen(model: OpenSenseViewModel) { val nav = LocalNav.current; val room = LocalRoom.current; val context = LocalContext.current; val h by model.habits.collectAsStateWithLifecycle(); val start = nav.detail
    var at by rememberSaveable { mutableIntStateOf(MOMENTS.indexOfFirst { it.id == start }.coerceAtLeast(0)) }; val moment = MOMENTS[at]
    var starting by remember { mutableStateOf(false) }; var addresses by remember { mutableStateOf(false) }; var told by remember { mutableStateOf(Notices.allowed(context)) }
    val trip = rememberAlways(model, "When your phone joins the car, Cheetah starts recording the trip.") { model.changeHabits { copy(trip = true) } }
    val louder = rememberAlways(model, "Cheetah needs your speed to turn the sound up and down with it.") { model.changeHabits { copy(louder = true) } }
    val park = rememberAlways(model, "When your phone leaves the car, Cheetah looks once where you are.") { model.autoPark = true }
    val tell = rememberAsk(*NOTIFY) { told = Notices.allowed(context); if (!told) context.tryStart(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
    // The example is spoken while this page is open; after that the voice is only needed in the car.
    DisposableEffect(Unit) { onDispose { if (model.connection.state.value.link != VehicleLink.ACTIVE) model.hub.voice.close() } }
    val high = if (room.flat) 62.dp else 78.dp
    val rows: @Composable () -> Unit = { Column { when (moment.id) {
        "in" -> {
            Habit(Ic.SNOW, "Set my climate", h.usual?.let { "Your usual: ${it.words}" } ?: "Your “My usual” from Climate", h.climate, high) { on -> if (on && h.usual == null && (model.hub.demoRunning.value || !model.keepUsual())) model.said.tryEmit("In your car, set the climate you like and tap “My usual” first.") else model.changeHabits { copy(climate = on) } }
            Habit(Ic.MUSIC, "Car starts with", "Instead of the radio", STARTS.first { it.second == model.startSource }.first, high) { starting = true }
            Habit(Ic.ROUTE, "Record the trip", "Stops by itself when you leave", h.trip, high) { if (it) trip() else model.changeHabits { copy(trip = false) } }
            Habit(Ic.NAV, "Offer directions", if (h.directions) "To work in the morning, home after 5. Tap to change the addresses" else "Work on weekday mornings, home after 5", h.directions, high, { addresses = true }) { on -> model.changeHabits { copy(directions = on) }; if (on && h.home.isBlank() && h.work.isBlank()) addresses = true }
        }
        "drive" -> {
            Habit(Ic.SAY, "Say warnings aloud", "“Rear left door is open”", h.aloud, high) { on -> model.changeHabits { copy(aloud = on) }; if (on) model.hub.voice.say("Rear left door is open") }
            Habit(Ic.CUP, "Remind me to take a break", "Every 2 hours", h.breaks, high) { on -> model.changeHabits { copy(breaks = on) } }
            Habit(Ic.VOL, "Louder as I go faster", "Up to 4 steps, and back down", h.louder, high) { if (it) louder() else model.changeHabits { copy(louder = false) } }
        }
        else -> {
            Habit(Ic.DOOR, "Tell me if a door was open", "Or the tailgate or bonnet", h.doors, high) { on -> model.changeHabits { copy(doors = on) } }
            Habit(Ic.LAMP, "Tell me if lights were on", "Saves your battery", h.lamps, high) { on -> model.changeHabits { copy(lamps = on) } }
            Habit(Ic.PIN, "Save where I parked", "On your phone only", model.autoPark, high) { if (it) park() else model.autoPark = false }
            Habit(Ic.CLOCK, "Parking timer", "Ask me each time", h.timer, high) { on -> model.changeHabits { copy(timer = on) } }
        } } } }
    val head: @Composable () -> Unit = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Big(moment.title, if (room.flat) 30 else if (room.pane) 34 else 38, Modifier.semantics { heading() }, line = 1.08f, max = 1); Txt(moment.note, color = C.muted, line = 1.45f) } }
    val foot: @Composable (Modifier) -> Unit = { m -> if (!told && moment.id != "in") Btn("Allow notifications", m.fillMaxWidth(), Kind.SOFT, Ic.BELL, 48.dp, 15, onClick = tell) else Txt(moment.foot, m, 14, color = C.muted, line = 1.45f) }
    Page("Habits") {
        if (room.flat) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.spacedBy(36.dp)) { Column(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) { head(); Moments(at, 104.dp) { at = it }; foot(Modifier) }; Box(Modifier.weight(1.15f)) { rows() } }
        else {
            Box(Modifier.padding(horizontal = 24.dp).padding(top = 6.dp)) { head() }; Moments(at, 128.dp, Modifier.padding(horizontal = 20.dp).padding(top = 20.dp)) { at = it }
            Box(Modifier.padding(horizontal = 24.dp).padding(top = 14.dp)) { rows() }; Push(12.dp); foot(Modifier.padding(horizontal = 24.dp).padding(bottom = 22.dp))
        }
    }
    if (starting) Pick("When the car starts, play", STARTS.map { it.first }, STARTS.indexOfFirst { it.second == model.startSource }, { starting = false }) { model.startSource = STARTS[it].second }
    if (addresses) Addresses(model) { addresses = false }
}
/** The three parts of a drive, as small drawings. */
@Composable private fun Moments(at: Int, height: Dp, modifier: Modifier = Modifier, pick: (Int) -> Unit) = Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(30.dp)).background(C.card)) { MOMENTS.forEachIndexed { i, m ->
    val on = i == at; val back by animateColorAsState(if (on) C.ink else Color.Transparent, label = "moment"); val color by animateColorAsState(if (on) C.ground else C.muted, label = "drawing"); val path = remember(m) { PathParser().parsePathString(m.line).toPath() }
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(30.dp)).background(back).selectable(on, role = Role.Tab) { pick(i) }, Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Canvas(Modifier.size(62.dp, 40.dp)) { scale(size.width / 62f, Offset.Zero) { drawPath(path, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
        Txt(m.tab, size = 15, weight = Bold, color = color, max = 1) } } }
@Composable private fun Habit(icon: Ic, title: String, note: String, on: Boolean, height: Dp, words: (() -> Unit)? = null, change: (Boolean) -> Unit) = Column {
    val latest by rememberUpdatedState(change); val now by rememberUpdatedState(on); val open by rememberUpdatedState(words)
    Row(Modifier.fillMaxWidth().heightIn(min = height - 1.dp).padding(vertical = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Glyph(icon, 26.dp, if (on) C.ice else C.muted)
        // As everywhere, the words are as good a target as the switch.
        Column((if (words != null && on) Modifier.tap { open?.invoke() } else Modifier.pointerInput(Unit) { detectTapGestures { latest(!now) } }).weight(1f), Arrangement.spacedBy(3.dp)) { Txt(title, size = 17, weight = Medium, max = 2); Txt(note, size = 14, color = C.muted, max = 2) }; Toggle(on, title, change = change) }
    Line()
}
/** A habit with more answers than on and off. */
@Composable private fun Habit(icon: Ic, title: String, note: String, value: String, height: Dp, go: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().tap(onClick = go).heightIn(min = height - 1.dp).padding(vertical = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Glyph(icon, 26.dp, C.ice); Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Txt(title, size = 17, weight = Medium, max = 2); Txt(note, size = 14, color = C.muted, max = 2) }
        Row(Modifier.widthIn(max = 168.dp).height(44.dp).background(C.raised, RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Txt(value, Modifier.weight(1f, fill = false), 15, Bold, max = 1); Glyph(Ic.NEXT, 16.dp, C.muted) } }
    Line()
}
/** Where "Home" and "Work" lead. Typed here and handed only to the maps app, when you ask for the way. */
@Composable internal fun Addresses(model: OpenSenseViewModel, close: () -> Unit) { val h by model.habits.collectAsStateWithLifecycle(); var home by remember { mutableStateOf(h.home) }; var work by remember { mutableStateOf(h.work) }
    AlertDialog(close, { TextButton({ close(); model.changeHabits { copy(home = home.trim(), work = work.trim()) } }) { Txt("Save", weight = Bold, color = C.ice) } }, dismissButton = { TextButton(close) { Txt("Cancel", weight = Bold, color = C.muted) } }, modifier = EVEN, properties = EvenDialog, containerColor = C.card, title = { Txt("Where to?", size = 20, weight = Bold) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { OpenField("Home", home, size = 20, number = false, tag = "Home address") { home = it }; OpenField("Work", work, size = 20, number = false, tag = "Work address") { work = it }; Txt("Type them as you would in your maps app. They stay on this phone.", size = 14, color = C.muted, line = 1.4f) } }) }

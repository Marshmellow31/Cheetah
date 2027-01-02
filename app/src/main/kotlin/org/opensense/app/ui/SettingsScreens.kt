package org.opensense.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opensense.app.Notices
import org.opensense.app.OpenSenseViewModel
import org.opensense.app.garage.ReminderScheduler
import org.opensense.app.storage.Look
import org.opensense.core.garage.WarningPreferences
import org.opensense.core.model.PressureUnit
import org.opensense.core.session.VehicleLink
import kotlin.math.roundToInt

private const val NEWEST = "https://github.com/Marshmellow31/Cheetah/releases/latest"

@Composable internal fun SettingsScreen(model: OpenSenseViewModel) { val nav = LocalNav.current; val data by model.garage.data.collectAsStateWithLifecycle(); val demo by model.hub.demoRunning.collectAsStateWithLifecycle(); val context = LocalContext.current; var about by remember { mutableStateOf(false) }; var starting by remember { mutableStateOf(false) }
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    val high = if (LocalRoom.current.flat) 50.dp else 58.dp
    Page("Settings", panel = 420.dp) {
        Flow {
            LinkRow("Connection", if (model.autoConnect) "Automatic" else "By hand", high) { nav.go("link") }
            Column { Line(); LinkRow("Car starts with", STARTS.first { it.second == model.startSource }.first, high) { starting = true } }
            Column { Line(); LinkRow("Habits", "Get in, drive, get out", high) { nav.go("habits") } }
            Column { Line(); LinkRow("Notifications", "${data.warnings.on} on", high) { nav.go("notify") } }
            Column { Line(); LinkRow("SOS", if (data.sos.contacts.isEmpty()) "Not set up" else count(data.sos.contacts.size, "person", "people"), high) { nav.go("sosset") } }
            Column(Modifier.padding(vertical = 10.dp), Arrangement.spacedBy(10.dp)) { Txt("Look", size = 18)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { val night = Color(0xFF0F1214); val day = Color(0xFFF1F3F4)
                    listOf(Triple("Dark", SolidColor(night), day), Triple("Light", SolidColor(day), night), Triple("Follow phone", Brush.linearGradient(.5f to night, .5f to day), Color(0xFF8B969D))).forEachIndexed { i, (name, back, ink) -> val on = model.look.ordinal == i
                        Column(Modifier.weight(1f).selectable(on, role = Role.RadioButton) { model.look = Look.entries[i] }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                            Column(Modifier.fillMaxWidth().border(2.dp, if (on) C.ink else C.line, RoundedCornerShape(20.dp)).padding(5.dp).height(56.dp).background(back, RoundedCornerShape(15.dp)).padding(start = 13.dp, top = 13.dp), Arrangement.spacedBy(8.dp)) { Box(Modifier.fillMaxWidth(.45f).height(7.dp).background(ink, CircleShape)); Box(Modifier.fillMaxWidth(.65f).height(7.dp).background(ink.copy(alpha = .4f), CircleShape)) }
                            Txt(name, size = 14, max = 1) } } } }
            Column { Line(); ToggleRow("Demo mode", demo, "Sample values, always labelled", 18, high) { model.demo(it) } }
            Column { Line(); LinkRow("Back up and restore", height = high) { nav.go("backup") } }
            Column { Line(); LinkRow("Gemini and Android Auto", "Not yet", high) { about = true } }
            // The app has no internet permission, so it cannot know this by itself. The browser shows the newest version, which installs over this one.
            Column { Line(); LinkRow("Look for a new version", version, high) { context.tryStart(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(NEWEST))) } }
            Column { Line(); LinkRow("Mahindra’s website", height = high) { context.tryStart(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.mahindra.com/"))) } }
            Txt("Made independently of Mahindra.", Modifier.padding(top = 10.dp), 14, color = C.muted)
        }
    }
    if (starting) Pick("When the car starts, play", STARTS.map { it.first }, STARTS.indexOfFirst { it.second == model.startSource }, { starting = false }) { model.startSource = STARTS[it].second }
    if (about) AlertDialog({ about = false }, { TextButton({ about = false }) { Txt("Close", weight = Bold, color = C.ice) } }, containerColor = C.card, title = { Txt("Gemini and Android Auto", size = 20, weight = Bold) }, text = { Txt("Both only work with apps installed from Google Play, at least from a private test track. Cheetah is installed from a file for now, so neither can see it yet.", color = C.muted, line = 1.45f) })
}

@OptIn(ExperimentalMaterial3Api::class) @Composable private fun Limit(title: String, words: String, unit: String, value: Int, on: Boolean, range: IntRange, step: Int, change: (Int) -> Unit, flip: (Boolean) -> Unit) { var now by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(top = 2.dp, bottom = 2.dp)) { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Txt(title, size = 17, line = 1.2f); Row { Txt("$words ", size = 14, color = C.muted, line = 1.2f); Txt("${now.roundToInt()} $unit", size = 14, weight = Bold, line = 1.2f) } }; Toggle(on, title, change = flip) }
        val colors = SliderDefaults.colors(thumbColor = C.ink, activeTrackColor = C.ink, inactiveTrackColor = C.line, disabledThumbColor = C.faint, disabledActiveTrackColor = C.line, disabledInactiveTrackColor = C.line)
        Slider(now, { now = (it / step).roundToInt() * step.toFloat() }, Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = "$title, limit in $unit"; stateDescription = "${now.roundToInt()} $unit" }, on, { change(now.roundToInt()) }, colors, valueRange = range.first.toFloat()..range.last.toFloat(),
            thumb = { Box(Modifier.size(22.dp).background(if (on) C.ink else C.faint, CircleShape)) }, track = { s -> Box(Modifier.fillMaxWidth().height(4.dp).background(C.line, CircleShape)) { Box(Modifier.fillMaxHeight().fillMaxWidth(((s.value - range.first) / (range.last - range.first)).coerceIn(0f, 1f)).background(if (on) C.ink else C.faint, CircleShape)) } }) }
}
@Composable internal fun NotificationsScreen(model: OpenSenseViewModel) { val nav = LocalNav.current; val data by model.garage.data.collectAsStateWithLifecycle(); val w = data.warnings; val context = LocalContext.current; var allowed by remember { mutableStateOf(Notices.allowed(context)) }
    fun save(change: WarningPreferences.() -> WarningPreferences) = model.save({ it.copy(warnings = it.warnings.change()) })
    val ask = rememberAsk(*NOTIFY) { allowed = Notices.allowed(context); if (!allowed) context.tryStart(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
    Page("Notifications", panel = 420.dp) {
        if (!allowed) Btn("Notifications are off. Turn them on", Modifier.padding(horizontal = 24.dp).padding(bottom = 6.dp).fillMaxWidth(), Kind.SOFT, Ic.BELL, 48.dp, onClick = ask)
        Flow {
            Limit("Tyre pressure", "At or below", "psi", w.tyrePsi, w.tyres, 22..32, 1, { save { copy(tyrePsi = it) } }) { save { copy(tyres = it) } }
            Column { Line(); Limit("Range left", "At or below", "km", w.lowRangeKm, w.range, 20..150, 10, { save { copy(lowRangeKm = it) } }) { save { copy(range = it) } } }
            Column { Line(); Limit("Speed", "Above", "km/h", w.speedLimitKmh, w.speed, 40..120, 10, { save { copy(speedLimitKmh = it) } }) { save { copy(speed = it) } } }
            listOf<Triple<String, Boolean, WarningPreferences.(Boolean) -> WarningPreferences>>(Triple("Door or lights left on", w.doors) { copy(doors = it) }, Triple("Service due", w.service) { copy(service = it) }, Triple("Trip finished", w.trips) { copy(trips = it) }, Triple("Parked place saved", w.parked) { copy(parked = it) }, Triple("“Filled up?”", w.fillUp) { copy(fillUp = it) }, Triple("Reminders", w.reminders) { copy(reminders = it) }, Triple("Could not connect", w.connection) { copy(connection = it) })
                .forEach { (name, on, set) -> Column { Line(); ToggleRow(name, on, height = 47.dp) { v -> save { set(v) } } } }
            Column { Line(); LinkRow("Car health (beta)", height = 47.dp) { nav.go("healthalerts") } }
        }
        if (!LocalRoom.current.flat && allowed) Txt("While you drive, only tyres, open doors, your speed limit and SOS make a sound.", Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 16.dp), 14, color = C.muted, line = 1.35f)
    }
}

@Composable internal fun ConnectionScreen(model: OpenSenseViewModel) { val nav = LocalNav.current; val car = LocalCar.current; val link by model.connection.state.collectAsStateWithLifecycle(); val steps by model.hub.steps.collectAsStateWithLifecycle(); val lines by model.history.lines.collectAsStateWithLifecycle(); val context = LocalContext.current; val on = link.link == VehicleLink.ACTIVE
    var units by remember { mutableStateOf(false) }; var choosing by remember { mutableStateOf(nav.detail == "choose") }; val total = listOfNotNull(steps.bluetooth, steps.headUnit, steps.readings).sum()
    val choose = rememberAsk(*model.bluetooth.requiredPermissions()) { if (it) { model.connection.refreshPaired(); choosing = true } else model.said.tryEmit("Allow Nearby devices so Cheetah can find your car.") }
    LaunchedEffect(Unit) { if (choosing) choose() }
    Page("Connection", panel = 420.dp) {
        val flat = LocalRoom.current.flat; val high = if (flat) 50.dp else 56.dp
        Flow {
        Column(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(6.dp)) { Big(when { on && steps.readings != null -> "Connected\nin ${(total / 1000.0).one()} seconds"; on -> "Connected,\nno readings yet"; link.inProgress -> "Connecting…"; link.link == VehicleLink.FAILED -> "Not connected"; else -> "Not connected" }, if (flat) 30 else 38, line = 1.1f); Txt(if (on) "Today at ${steps.startedAt.clock()}" else link.message, color = C.muted, line = 1.4f) }
        if (steps.startedAt > 0 && steps.bluetooth != null) Column(Modifier.padding(bottom = 14.dp)) { var from = 0L
            listOf("Bluetooth" to steps.bluetooth, "Head unit" to steps.headUnit, "Readings" to steps.readings).forEach { (name, took) -> val start = from; from += took ?: 0; val all = total.coerceAtLeast(1).toFloat()
                Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(true) {}, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Txt(name, Modifier.width(92.dp), max = 1); BoxWithConstraints(Modifier.weight(1f).height(10.dp).background(C.card, CircleShape)) { if (took != null) Box(Modifier.offset(x = maxWidth * (start / all)).fillMaxHeight().width(maxOf(6.dp, maxWidth * (took / all))).background(C.ink, CircleShape)) }; Txt(took?.let { "${(it / 1000.0).one()} s" } ?: "—", Modifier.width(48.dp), 15, color = C.muted, align = androidx.compose.ui.text.style.TextAlign.End) } } }
        if (lines.size > 1) Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) { val tries = lines.map { l -> Regex("acceptedFrames=(\\d+)").find(l)?.groupValues?.get(1)?.toIntOrNull()?.let { it > 0 } == true }; val worked = tries.count { it }
            Row { Txt("Last ${lines.size} attempts", Modifier.weight(1f), 14, color = C.muted); Txt("$worked worked", size = 14, color = C.muted) }
            Row(Modifier.fillMaxWidth().height(36.dp).clearAndSetSemantics { contentDescription = "${lines.size} attempts, $worked worked" }, Arrangement.spacedBy(3.dp), Alignment.Bottom) { tries.forEach { ok -> Box(Modifier.weight(1f).height(if (ok) 36.dp else 12.dp).background(if (ok) C.faint else C.amber, RoundedCornerShape(3.dp))) } } }
            Column { Line(); ToggleRow("Connect by itself", model.autoConnect, "When your phone joins the car", height = high) { model.autoConnect = it } }
            Column { Line(); if (car.setup.normal != null) ToggleRow("Car health (beta)", car.setup.on, "Asks your car for its own test readings", height = high) { v -> model.hub.changeHealth { it.copy(on = v) } } else LinkRow("Car health (beta)", when (car.setup.answered) { null -> "Set up"; true -> "Compare once"; false -> "Did not answer" }, high) { nav.go("health") } }
            if (link.received > 0) Column { Line(); Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt("Messages", size = 17); Txt("%,d, %s damaged".format(link.received, if (link.rejected == 0) "none" else "${link.rejected}"), color = C.muted) } }
            if (car.near) Column { Line(); LinkRow("Units on the car’s displays", if (car.link.celsius == false) "US" else "Metric", high) { units = true } }
            Column { Line(); LinkRow("Send a problem report", "", high) { context.shareReport(model) }; Txt("It holds no names, addresses or message contents.", size = 14, color = C.muted) }
        }
        Row(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = if (flat) 12.dp else 20.dp), Arrangement.spacedBy(10.dp)) { if (link.inProgress) Btn("Disconnect", Modifier.weight(1f), Kind.SOFT, height = 52.dp) { model.hub.disconnect() } else Btn("Connect", Modifier.weight(1f), icon = Ic.BT, height = 52.dp) { nav.go("connect") }; Btn("Other device", Modifier.weight(1f), Kind.SOFT, height = 52.dp, onClick = choose) }
    }
    if (units) Pick("Units on the car’s displays", listOf("Metric: km, °C", "US: miles, °F"), if (car.link.celsius == false) 1 else 0, { units = false }) { model.actions.units(it == 0) }
    if (choosing) Devices(model) { choosing = false }
}
private fun android.content.Context.version() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
internal fun android.content.Context.shareReport(model: OpenSenseViewModel) = model.connection.state.value.let { shareText("Send the report", report(model, version(), it.received, it.rejected)) }
private fun report(model: OpenSenseViewModel, version: String, received: Int, rejected: Int) = buildString { appendLine("Cheetah $version connection report"); appendLine("Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}"); appendLine("received=$received rejected=$rejected"); model.history.lines.value.takeLast(15).forEach(::appendLine); model.connection.engine.present()?.let { appendLine("now $it") }; model.memory.health.value.answered.let { appendLine("health=" + when (it) { null -> "not asked"; true -> "answered"; false -> "silent" }) }; model.log.events.value.takeLast(40).forEach { appendLine("${it.timeMillis.clock()} ${it.code.name.lowercase()}") } }
@Composable private fun Devices(model: OpenSenseViewModel, close: () -> Unit) { val nav = LocalNav.current; val context = LocalContext.current; val paired by model.connection.devices.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.connection.refreshPaired() }
    AlertDialog(close, { TextButton({ close(); context.tryStart(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Txt("Pair a new one", weight = Bold, color = C.ice) } }, dismissButton = { TextButton(close) { Txt("Close", weight = Bold, color = C.muted) } }, containerColor = C.card, title = { Txt("Which one is your car?", size = 20, weight = Bold) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { if (paired.isEmpty()) Txt("No paired device looks like a head unit. Pair your phone with the car in Android’s Bluetooth settings first.", color = C.muted, line = 1.45f); paired.forEach { d -> Row(Modifier.fillMaxWidth().tap { close(); model.connect(d.id); nav.go("connect") }.heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Glyph(Ic.BT, 20.dp, C.muted); Txt(d.name, Modifier.weight(1f), 17) } } } })
}

@Composable internal fun BackupScreen(model: OpenSenseViewModel) { val data by model.garage.data.collectAsStateWithLifecycle(); val context = LocalContext.current; val scope = rememberCoroutineScope(); var found by remember { mutableStateOf<String?>(null) }; var wipe by remember { mutableStateOf(false) }
    fun write(uri: android.net.Uri, text: () -> String) = scope.launch { val ok = withContext(Dispatchers.IO) { runCatching { model.garage.snapshot(); context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text().toByteArray()) } }.isSuccess }; model.said.tryEmit(if (ok) "Saved" else "That could not be saved there. Choose another place.") }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let { uri -> write(uri) { model.garage.backup() } } }; val records = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let { uri -> write(uri) { model.garage.export() } } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { found = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { s -> s.readBytes().also { require(it.size < 12 * 1024 * 1024) }.decodeToString() } }.getOrNull() }; if (found == null) model.said.tryEmit("That file could not be read.") } }
    val day = java.time.LocalDate.now()
    Page("Back up and restore", panel = 420.dp) {
        Flow {
            Column(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(10.dp)) { Big("${count(data.fuel.size, "fill-up")},\n${count(data.trips.size, "trip")}, ${count(data.reminders.size, "reminder")}", 32, line = 1.15f); Txt("A backup holds everything: your details, SOS contacts and routes. Keep the file private. Papers stay on this phone and are not part of it.", color = C.muted, line = 1.45f) }
            Btn("Make a backup", Modifier.fillMaxWidth().padding(bottom = 10.dp)) { runCatching { backup.launch("Cheetah-backup-$day.json") } }
            Btn("Restore from a backup", Modifier.fillMaxWidth().padding(bottom = 10.dp), Kind.SOFT) { runCatching { open.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } }
            Column { LinkRow("Records for sharing", "No personal details", 56.dp) { runCatching { records.launch("Cheetah-records-$day.json") } }; Line() }
            LinkRow("Delete everything", height = 56.dp) { wipe = true }
            Txt("Nothing is uploaded. You choose where the file goes.", Modifier.padding(top = 8.dp), 14, color = C.muted, line = 1.4f)
        }
    }
    found?.let { text -> Confirm("Replace what is here?", "Everything on this phone is replaced by the backup, except your papers.", "Replace", { found = null }) { val old = data.reminders; scope.launch { if (model.garage.restore(text)) { old.forEach { ReminderScheduler.cancel(context, it.id) }; model.garage.snapshot().reminders.forEach { ReminderScheduler.schedule(context, it) }; model.said.tryEmit("Your backup is back") } else model.said.tryEmit("That file is not a Cheetah backup.") } } }
    if (wipe) Confirm("Delete everything?", "Fill-ups, trips, reminders, contacts, addresses, details and the last readings go from this phone. This cannot be undone.", "Delete everything", { wipe = false }) { model.save({ org.opensense.core.garage.GarageData() }) { data.reminders.forEach { ReminderScheduler.cancel(context, it.id) }; data.documents.map { it.uri }.distinct().forEach { runCatching { context.contentResolver.releasePersistableUriPermission(android.net.Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }; model.memory.forget(); model.changeHabits { copy(usual = null, climate = false, directions = false, home = "", work = "") }; model.said.tryEmit("Everything is deleted") } }
}

package org.opensense.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.opensense.app.OpenSenseViewModel
import org.opensense.core.session.VehicleLink

/** The first thing anyone sees: what the app may do, and that nothing leaves the phone. Location is asked for where it is first used. */
@Composable internal fun WelcomeScreen(model: OpenSenseViewModel) { val nav = LocalNav.current; val room = LocalRoom.current; val low = room.flat
    val start = rememberAsk(*model.bluetooth.requiredPermissions(), *NOTIFY) { model.welcomeDone(); nav.replace("connect"); model.hub.lookForCar() }
    Page(back = false, panel = 410.dp, share = .54f) {
        CarGap(150.dp)
        Column(Modifier.fillMaxWidth().then(if (room.phone) Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, .22f to C.ground)) else Modifier).padding(horizontal = if (low) 20.dp else 24.dp).padding(top = if (low) 12.dp else 40.dp, bottom = if (low) 0.dp else 24.dp), Arrangement.spacedBy(if (low) 8.dp else 12.dp)) {
            Big(if (low) "Nothing leaves your phone" else "Nothing leaves\nyour phone", if (low) 29 else if (room.beside) 38 else 40, Modifier.semantics { heading() }, line = 1.08f)
            Txt("Cheetah has no internet access at all, so it can’t send anything, even by mistake.", size = if (low) 15 else 16, color = C.muted, line = 1.4f)
            Column { listOf(Triple(Ic.BT, "Bluetooth", "Talks to your car, and only your car"), Triple(Ic.PIN, "Location", "Your speed, trips and parking. Asked when you first use them."), Triple(Ic.LOCK, "No account, no ads, no tracking", "Delete the app and everything is gone")).forEach { (icon, name, note) ->
                Row(Modifier.fillMaxWidth().heightIn(min = if (low) 54.dp else 71.dp).padding(vertical = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Glyph(icon, 26.dp, C.ice); Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Txt(name, size = 17, weight = Medium, max = 1); Txt(note, size = 14, color = C.muted, max = 2) } }; Line() } }
            Btn("Connect my car", Modifier.fillMaxWidth().padding(top = 2.dp), icon = Ic.BT, height = if (low) 52.dp else 60.dp, size = 17, onClick = start)
        }
    }
}

@Composable internal fun ConnectScreen(model: OpenSenseViewModel) {
    val car = LocalCar.current; val nav = LocalNav.current; val steps by model.hub.steps.collectAsStateWithLifecycle(); val room = LocalRoom.current
    val link = car.link; val done = car.phase == Phase.LIVE; val trying = link.link == VehicleLink.CONNECTING; val active = link.link == VehicleLink.ACTIVE && !car.demo
    val failed = link.link == VehicleLink.FAILED || trying && link.message.contains("Trying again")
    var choose by remember { mutableStateOf(false) }
    val connect = rememberAsk(*model.bluetooth.requiredPermissions()) { ok -> if (!ok) model.said.tryEmit("Allow Nearby devices so Cheetah can find your car.") else if (!model.connectBest()) choose = true }
    LaunchedEffect(choose) { if (choose) nav.go("link:choose") }
    val stage = when { done -> 3; active -> 2; link.link == VehicleLink.WAITING -> 1; else -> 0 }
    Page("", panel = 400.dp) {
        CarGap(300.dp)
        val flat = room.flat
        Column(Modifier.padding(horizontal = 28.dp).padding(bottom = if (flat) 0.dp else 20.dp), Arrangement.spacedBy(if (flat) 14.dp else 16.dp)) {
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Big(when { done -> "Connected"; failed -> "No answer yet"; active || trying || stage > 0 -> "Connecting…"; else -> "Start the car" }, 34, align = TextAlign.Center)
                Txt(when { done -> "From now on this happens by itself."; failed -> link.message; active -> "The head unit is there. Waiting for the first readings."; trying || stage > 0 -> "Cheetah is talking to the head unit."; else -> "Cheetah joins as soon as the head unit is on." }, color = C.muted, line = 1.45f, align = TextAlign.Center)
            }
            val took = listOf(steps.bluetooth, steps.headUnit, steps.readings)
            if (flat) Row { listOf("Bluetooth", "Head unit", "Readings").forEachIndexed { i, name -> val ok = i < stage; val stuck = failed && i == stage; val color = if (stuck) C.amber else if (ok) C.ink else C.muted
                Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { Box(Modifier.size(12.dp).border(1.5.dp, color, CircleShape).background(if (ok || stuck) color else Color.Transparent, CircleShape)); Txt(name, size = 15, color = color, max = 1) } } }
            else Column {
                listOf("Bluetooth", "Head unit", "First readings").forEachIndexed { i, name ->
                    val ok = i < stage; val stuck = failed && i == stage; val color = if (stuck) C.amber else if (ok) C.ink else C.muted
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Box(Modifier.padding(start = 4.dp).size(12.dp).border(1.5.dp, color, CircleShape).background(if (ok || stuck) color else Color.Transparent, CircleShape)); Txt(name, Modifier.weight(1f), 17, color = color)
                        Txt(when { stuck -> "No answer"; ok -> took[i]?.let { "${(it / 1000.0).one()} s" } ?: "Done"; (trying || active || stage > 0) && i == stage -> "Waiting"; else -> "" }, size = 14, color = C.muted)
                    }
                }
            }
            if (done) Btn("Open my car", Modifier.fillMaxWidth(), height = 62.dp) { nav.go("car") }
            else if (trying || active || stage > 0) Btn("Stop", Modifier.fillMaxWidth(), Kind.SOFT, height = 62.dp) { model.hub.disconnect() }
            else Btn("Connect now", Modifier.fillMaxWidth(), icon = Ic.BT, height = 62.dp, onClick = connect)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Choose another device", Modifier.weight(1f), Kind.BARE, color = C.muted, height = 48.dp, size = 15) { nav.go("link:choose") }
                if (!done) Btn(if (car.demo) "Back to the demo" else "Look around first", Modifier.weight(1f), Kind.BARE, color = C.muted, height = 48.dp, size = 15) { model.demo(true); nav.go("car") }
            }
        }
    }
    if (room.phone) Rings(stage)
}
/** Grows with every step that worked. */
@Composable private fun Rings(stage: Int) { val c = C; val room = LocalRoom.current
    val a by animateFloatAsState(if (stage > 0) .5f else .16f, label = "1"); val b by animateFloatAsState(if (stage > 1) .34f else .1f, label = "2"); val d by animateFloatAsState(if (stage > 2) .2f else .06f, label = "3")
    val scroll = LocalStage.current
    Canvas(Modifier.fillMaxWidth().height(room.height)) { val at = Offset(size.width / 2, size.height * .375f - scroll.scroll); val u = size.width / 390f; listOf(112 to a, 148 to b, 184 to d).forEach { (r, alpha) -> drawCircle(c.ink.copy(alpha = alpha), r * u, at, style = Stroke(1.dp.toPx())) } }
}

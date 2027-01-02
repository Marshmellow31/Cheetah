package org.opensense.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.opensense.app.R
import org.opensense.car3d.*
import kotlin.math.roundToInt

/** What the picture behind the screens should look like, and how the user has turned it. */
@Stable class Stage {
    /** Radians added by dragging. Forgotten when the camera moves on. */
    var turned by mutableFloatStateOf(0f); var tilted by mutableFloatStateOf(0f)
    var scroll by mutableIntStateOf(0)
    var size by mutableStateOf(IntSize.Zero)
    var camera by mutableStateOf<Camera?>(null)
    fun drag(x: Float, y: Float, density: Float) { turned += x / density * .009f; tilted = (tilted + y / density * .004f).coerceIn(-.5f, .8f) }
    fun straight() { turned = 0f; tilted = 0f }
}
val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }
/** @param lift how far above the pin, or below it when negative. @param aside how far the words stand from the line. */
class PinLabel(val pin: Pin, val text: String, val color: Color, val lift: Int, val aside: Int = 0, val go: (() -> Unit)? = null)

/** Tests have no graphics chip, so they put a picture here instead. */
val LocalStandIn = staticCompositionLocalOf<(@Composable (Shot, Window) -> Unit)?> { null }

/** The one 3D car. It stays put while screens change over it; only its pose moves. */
@Composable fun CarStage(stage: Stage, shot: Shot, window: Window, pose: Pose, shown: Boolean, labels: List<PinLabel>, modifier: Modifier = Modifier, millis: Int = 650) {
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(350), label = "car")
    var awake by remember { mutableStateOf(shown) }; var broken by remember { mutableStateOf(false) }
    val quiet = calm(); val standIn = LocalStandIn.current
    LaunchedEffect(shown) { if (shown) awake = true else { delay(400); awake = false } }
    val turned = remember(pose, stage.turned, stage.tilted) { pose.with { this[Pose.ROUND] += stage.turned; this[Pose.UP] = (this[Pose.UP] + stage.tilted).coerceIn(.02f, 1.5f) } }
    Box(modifier.graphicsLayer { this.alpha = alpha; translationY = -stage.scroll.toFloat() }) {
        when {
            standIn != null -> { if (shown) standIn(shot, window); LaunchedEffect(pose, stage.size) { if (stage.size.width > 0) stage.camera = Camera(turned, stage.size.width, stage.size.height) } }
            broken -> Image(painterResource(R.drawable.car_still), "The car", Modifier.fillMaxWidth().padding(top = 96.dp).align(Alignment.TopCenter), contentScale = ContentScale.FillWidth)
            else -> AndroidView({ context -> CarView(context).apply {
                still = quiet
                listener = object : CarView.Listener { override fun drawn(camera: Camera) { stage.camera = camera }; override fun failed() { broken = true } }
                show(turned, jump = true)
            } }, Modifier.fillMaxSize().semantics { contentDescription = "3D model of the car" }) { view -> view.setActive(awake); view.show(turned, if (stage.turned != 0f || stage.tilted != 0f) 260 else millis) }
        }
        if (shown && !broken) labels.forEach { label -> key(label.pin) { Tag(stage, label) } }
    }
}
/** A small label standing on a point of the car, following it while the car turns. */
@Composable internal fun Tag(stage: Stage, label: PinLabel) = if (label.go != null) LongTag(stage, label) else Column(Modifier.layout { measurable, _ ->
    val placed = measurable.measure(androidx.compose.ui.unit.Constraints())
    val camera = stage.camera; val box = stage.size
    layout(0, 0) {
        val at = camera?.place(label.pin) ?: return@layout
        val x = (at.first * box.width - placed.width / 2f).coerceIn(8f, maxOf(8f, box.width - placed.width - 8f))
        placed.place(x.roundToInt(), (at.second * box.height - placed.height - label.lift.dp.toPx()).roundToInt())
    }
}, horizontalAlignment = Alignment.CenterHorizontally) {
    Txt(label.text, Modifier.background(C.raised, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp), 14, Bold, label.color, max = 1)
    Box(Modifier.size(1.5.dp, 12.dp).background(label.color))
}
/** A label on a long line, which can be pressed. The line ends on the pin; the words may stand a little aside. */
@Composable private fun LongTag(stage: Stage, label: PinLabel) {
    val point = { measured: androidx.compose.ui.layout.Placeable, scope: androidx.compose.ui.unit.Density, words: Boolean -> stage.camera?.place(label.pin)?.let { at -> with(scope) { val x = at.first * stage.size.width; val y = at.second * stage.size.height - stage.scroll; val far = label.lift.dp.toPx()
        if (words) androidx.compose.ui.unit.IntOffset((x + label.aside.dp.toPx() - measured.width / 2f).coerceIn(8f, maxOf(8f, stage.size.width - measured.width - 8f)).roundToInt(), (y - far - measured.height / 2f).roundToInt()) else androidx.compose.ui.unit.IntOffset((x - measured.width / 2f).roundToInt(), minOf(y, y - far).roundToInt()) } } }
    Box(Modifier.layout { m, _ -> val p = m.measure(androidx.compose.ui.unit.Constraints()); layout(0, 0) { point(p, this@layout, false)?.let { p.place(it) } } }.size(1.5.dp, kotlin.math.abs(label.lift).dp).background(label.color.copy(alpha = .6f)))
    Box(Modifier.layout { m, _ -> val p = m.measure(androidx.compose.ui.unit.Constraints()); layout(0, 0) { point(p, this@layout, true)?.let { p.place(it) } } }.tap(RoundedCornerShape(16.dp), onClick = label.go!!).heightIn(min = 48.dp), Alignment.Center) { Txt(label.text, Modifier.background(C.raised, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 6.dp), 14, Bold, label.color, max = 1) }
}
/** Lets a finger turn the car. Up and down is left to scrolling where the page can scroll. */
fun Modifier.turnsCar(stage: Stage, tilt: Boolean = false) = pointerInput(stage, tilt) {
    if (tilt) detectDragGestures { change, by -> change.consume(); stage.drag(by.x, by.y, density) }
    else detectHorizontalDragGestures { change, x -> change.consume(); stage.drag(x, 0f, density) }
}

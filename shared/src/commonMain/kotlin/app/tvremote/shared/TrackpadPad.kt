package app.tvremote.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tvremote.protocol.Command
import app.tvremote.protocol.PadAction
import app.tvremote.protocol.Pt
import app.tvremote.protocol.STRIP_PAGE_STEP_DP
import app.tvremote.protocol.TrackpadTracker
import app.tvremote.protocol.stripScroll
import kotlin.math.abs

/**
 * The pointer pad: one finger moves the TV pointer with acceleration, a short tap clicks, two fingers
 * scroll. The tracker lives outside Compose state, so pointer events never recompose; only the trail redraws.
 */
@Composable
internal fun Trackpad(
    send: (Command) -> Unit,
    speed: () -> Float,
    modifier: Modifier,
    hint: String = "One finger moves the cursor · Tap to click\nScroll with two fingers or the side strip",
) {
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val currentSend by rememberUpdatedState(send)
    val currentSpeed by rememberUpdatedState(speed)
    val tracker = remember(density) {
        TrackpadTracker(density, { currentSpeed() }) { action ->
            when (action) {
                is PadAction.Move -> currentSend(Command.Move(action.dx, action.dy))
                PadAction.Click -> {
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    currentSend(Command.Click)
                }
                is PadAction.Scroll -> currentSend(Command.Scroll(action.dy))
            }
        }
    }
    TrailPad(
        hint = hint,
        modifier = modifier.semantics {
            contentDescription = "Trackpad. Drag to move the pointer, tap to click, drag with two fingers to scroll."
        },
        gestures = Modifier.pointerInput(tracker) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                tracker.update(down.uptimeMillis, listOf(Pt(down.position.x, down.position.y)))
                var last = down.uptimeMillis
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    last = event.changes.maxOf { it.uptimeMillis }
                    if (pressed.isNotEmpty()) tracker.update(last, pressed.map { Pt(it.position.x, it.position.y) })
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                tracker.end(last)
            }
        },
    )
}

/**
 * A scroll area beside the trackpad: drag up or down with one finger to scroll the page, tap an arrow to
 * move a screenful. Dragging down scrolls down, like a scrollbar.
 */
@Composable
internal fun ScrollStrip(send: (Command) -> Unit, speed: () -> Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val currentSend by rememberUpdatedState(send)
    val currentSpeed by rememberUpdatedState(speed)
    var fingerY by remember { mutableStateOf<Float?>(null) }
    var travelled by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(1f) }

    Box(
        modifier
            .clip(RoundedCornerShape(Radius.Large))
            .background(Tok.Panel)
            .semantics { contentDescription = "Scroll strip. Drag up or down to scroll the page. Tap the arrows to move a screenful." }
            .onSizeChanged { height = it.height.toFloat() }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { at ->
                    val step = when {
                        at.y < height * 0.22f -> STRIP_PAGE_STEP_DP // up arrow: content moves down
                        at.y > height * 0.78f -> -STRIP_PAGE_STEP_DP // down arrow
                        else -> 0f
                    }
                    if (step != 0f) {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        currentSend(Command.Scroll(step))
                    }
                })
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { at -> fingerY = at.y; travelled = 0f },
                    onDragEnd = { fingerY = null },
                    onDragCancel = { fingerY = null },
                ) { change, dy ->
                    change.consume()
                    fingerY = change.position.y.coerceIn(0f, height)
                    currentSend(Command.Scroll(stripScroll(dy, density, currentSpeed())))
                    travelled += abs(dy)
                    if (travelled > 64.dp.toPx()) {
                        travelled = 0f
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width / 2f
            drawLine(
                Tok.Seam, Offset(x, 52.dp.toPx()), Offset(x, size.height - 52.dp.toPx()),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 11.dp.toPx())),
            )
            fingerY?.let { drawCircle(Tok.Signal, radius = 14.dp.toPx(), center = Offset(x, it)) }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) { Ico(Icon.ChevronUp, tint = Tok.Dim, size = 24.dp) }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) { Ico(Icon.ChevronDown, tint = Tok.Dim, size = 24.dp) }
    }
}

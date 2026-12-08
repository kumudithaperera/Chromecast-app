package app.tvremote.shared

// Copied from the Android phone app (ui/Controls.kt, ui/Kit.kt, ui/Theme.kt). Keep the look in step.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object Tok {
    val Ground = Color(0xFF121211) // moulded plastic
    val Panel = Color(0xFF1C1C1A) // case panel
    val Key = Color(0xFF2C2B29) // key cap
    val Seam = Color(0xFF3B3A37) // pressed key
    val Bone = Color(0xFFEDEAE2) // printed legend
    val Dim = Color(0xFFA5A29A) // worn legend
    val Ok = Color(0xFF7CC27F) // status lamp
    val Fault = Color(0xFFF0705A) // fault lamp
    val Signal = Color(0xFFF4BE1D) // the yellow key
    val KeyHighlight = Color(0xFF3F3E3A)
    val KeyLip = Color(0xFF000000)
    val SignalLip = Color(0xFF7A5E06)
}

/** [chevron] is the arrow's Lucide icon (ISC licence) as three points on a 24x24 grid. */
internal enum class DPadKey(val label: String, val chevron: List<Offset>) {
    Up("Up", listOf(Offset(18f, 15f), Offset(12f, 9f), Offset(6f, 15f))),
    Down("Down", listOf(Offset(6f, 9f), Offset(12f, 15f), Offset(18f, 9f))),
    Left("Left", listOf(Offset(15f, 18f), Offset(9f, 12f), Offset(15f, 6f))),
    Right("Right", listOf(Offset(9f, 18f), Offset(15f, 12f), Offset(9f, 6f))),
    Ok("OK", emptyList()),
}

/**
 * The D-pad ring: a panel disc with arrow keys and a yellow OK, proportioned like the design's 276dp ring
 * (68dp arrows, 100dp OK, 10dp from the rim) at any [diameter].
 */
@Composable
internal fun DPad(onKey: (DPadKey) -> Unit, diameter: Dp, enabled: Boolean = true) {
    val arrowSize = diameter * (68f / 276f)
    val okSize = diameter * (100f / 276f)
    val rim = diameter * (10f / 276f)
    val mid = (diameter - arrowSize) / 2
    val far = diameter - arrowSize - rim
    // Absolute alignment and offsets: Left and Right must not flip in right-to-left languages.
    Box(Modifier.size(diameter).background(Tok.Panel, CircleShape), contentAlignment = AbsoluteAlignment.TopLeft) {
        @Composable
        fun Arrow(key: DPadKey, x: Dp, y: Dp) {
            PhysicalKey(key.label, { onKey(key) }, Modifier.size(arrowSize).absoluteOffset(x, y), repeat = true, enabled = enabled) {
                Chevron(key.chevron)
            }
        }
        Arrow(DPadKey.Up, mid, rim)
        Arrow(DPadKey.Down, mid, far)
        Arrow(DPadKey.Left, rim, mid)
        Arrow(DPadKey.Right, far, mid)
        val okAt = (diameter - okSize) / 2
        PhysicalKey(DPadKey.Ok.label, { onKey(DPadKey.Ok) }, Modifier.size(okSize).absoluteOffset(okAt, okAt), primary = true, enabled = enabled) {
            BasicText(DPadKey.Ok.label, style = TextStyle(color = if (enabled) Tok.Ground else Tok.Bone, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun Chevron(points: List<Offset>) {
    Canvas(Modifier.size(28.dp)) {
        val unit = size.width / 24f
        val path = Path().apply {
            moveTo(points[0].x * unit, points[0].y * unit)
            points.drop(1).forEach { lineTo(it.x * unit, it.y * unit) }
        }
        drawPath(path, Tok.Bone, style = Stroke(width = 2 * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A physical remote key. See [remoteKeyInput] for how it fires. A disabled key is dimmed and inert. */
@Composable
internal fun PhysicalKey(
    description: String,
    onPress: () -> Unit,
    modifier: Modifier,
    repeat: Boolean = false,
    primary: Boolean = false,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val lit = primary && enabled
    val fill = when {
        lit -> Tok.Signal
        pressed -> Tok.Seam
        else -> Tok.Key
    }
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .keyCap(fill, if (lit) Tok.SignalLip else Tok.KeyLip, if (lit) null else Tok.KeyHighlight, pressed)
            .remoteKeyInput(description, enabled, repeat, onPress) { pressed = it },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.offset(y = if (pressed) 2.dp else 0.dp), contentAlignment = Alignment.Center, content = content)
    }
}

/** Draws a moulded round key: a 2dp lip below and a 1dp highlight along the top edge. */
internal fun Modifier.keyCap(fill: Color, lip: Color, highlight: Color?, pressed: Boolean): Modifier =
    drawBehind {
        val r = CornerRadius(size.height / 2f)
        val lipH = 2.dp.toPx()
        val dy = if (pressed) lipH else 0f
        if (!pressed) drawRoundRect(lip, topLeft = Offset(0f, lipH), size = size, cornerRadius = r)
        if (highlight != null) {
            drawRoundRect(highlight, topLeft = Offset(0f, dy), size = size, cornerRadius = r)
            drawRoundRect(fill, topLeft = Offset(0f, dy + 1.dp.toPx()), size = Size(size.width, size.height - 1.dp.toPx()), cornerRadius = r)
        } else {
            drawRoundRect(fill, topLeft = Offset(0f, dy), size = size, cornerRadius = r)
        }
    }

/**
 * Remote-key input: fires on touch-down, which feels quicker than on release, and with [repeat]
 * keeps firing while held, like a real remote. [onPressedChange] drives the pressed look.
 */
@Composable
internal fun Modifier.remoteKeyInput(
    description: String,
    enabled: Boolean,
    repeat: Boolean,
    onPress: () -> Unit,
    onPressedChange: (Boolean) -> Unit,
): Modifier {
    val haptic = LocalHapticFeedback.current
    val fire by rememberUpdatedState(onPress)
    val pressedChange by rememberUpdatedState(onPressedChange)
    // One node per key, so VoiceOver does not also read the "OK" legend inside it.
    return clearAndSetSemantics {
        role = Role.Button
        contentDescription = description
        if (enabled) onClick { fire(); true } else disabled()
    }.pointerInput(repeat, enabled) {
        if (!enabled) return@pointerInput
        detectTapGestures(onPress = {
            pressedChange(true)
            // VirtualKey, not Android's TextHandleMove: that one is silent on iOS.
            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
            fire()
            coroutineScope {
                val repeater = if (repeat) launch {
                    delay(400)
                    while (true) {
                        fire()
                        delay(90)
                    }
                } else null
                tryAwaitRelease()
                repeater?.cancel()
            }
            pressedChange(false)
        })
    }
}

package app.tvremote.shared

// Copied from the Android phone app (ui/Kit.kt), foundation only and in the system font. Keep the look in step.

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object Type {
    val Display get() = TextStyle(color = Tok.Bone, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
    val Title get() = TextStyle(color = Tok.Bone, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    val Subtitle get() = TextStyle(color = Tok.Bone, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    val Body get() = TextStyle(color = Tok.Dim, fontSize = 16.sp, lineHeight = 22.sp)
    val Small get() = TextStyle(color = Tok.Dim, fontSize = 13.sp, lineHeight = 18.sp)
    val Label get() = TextStyle(color = Tok.Bone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val Mono get() = TextStyle(color = Tok.Bone, fontSize = 16.sp, fontFamily = FontFamily.Monospace)
}

@Composable
internal fun Txt(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style, overflow = TextOverflow.Ellipsis, maxLines = maxLines)

/** A pill button that acts on release (dialog and form actions, not remote keys). */
@Composable
internal fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: Icon? = null,
    height: Dp = 48.dp,
) {
    val on = primary && enabled
    val fg = when {
        on -> Tok.OnSignal
        enabled -> Tok.Bone
        else -> Tok.Dim
    }
    Row(
        modifier
            .height(height)
            .keyCap(if (on) Tok.Signal else Tok.Key, if (on) Tok.SignalLip else Tok.KeyLip, if (on) null else Tok.KeyHighlight, false)
            .clip(RoundedCornerShape(30))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (icon != null) 12.dp else 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Ico(icon, tint = fg, size = 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Txt(text, Type.Label.copy(color = fg), maxLines = 1)
    }
}

/** Plain text action, for Cancel and similar. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Tok.Dim) {
    Box(
        modifier.height(56.dp).clip(RoundedCornerShape(Radius.Key)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, Type.Label.copy(color = color)) }
}

/** A 48dp icon button for header actions. */
@Composable
internal fun HeaderButton(icon: Icon, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Ico(icon) }
}

/** A status lamp. The colour is read when drawn, so it follows the light or dark palette. */
internal enum class Lamp(private val pick: () -> Color) {
    Ok({ Tok.Ok }), Busy({ Tok.Signal }), Fault({ Tok.Fault }), Idle({ Tok.Dim });

    val color: Color get() = pick()
}

/** A connection problem with a title, an explanation and its actions in a row underneath. */
@Composable
internal fun ProblemCard(title: String, body: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Tok.Fault))
        Column(Modifier.weight(1f).padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Ico(Icon.Alert, tint = Tok.Fault, size = 20.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Txt(title, Type.Subtitle)
                    Spacer(Modifier.height(4.dp))
                    Txt(body, Type.Small)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
        }
    }
}

/** iOS keeps the app off the home network until Local Network access is switched on in Settings. */
@Composable
internal fun LocalNetworkCard(openSettings: () -> Unit, modifier: Modifier = Modifier) {
    ProblemCard(
        "Local Network is off",
        "TV Remote needs Local Network access to find and control your TV. Switch it on in Settings, then come back.",
        modifier,
    ) {
        PillButton("Open Settings", openSettings, Modifier.weight(1f), primary = true)
    }
}

/** A small outlined label beside a name ("Paired", "New"). */
@Composable
internal fun Tag(text: String, color: Color, border: Color) {
    Txt(
        text,
        TextStyle(color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
        Modifier.border(1.dp, border, RoundedCornerShape(Radius.Small)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** Volume up, mute and volume down on one key cap, like the rocker on a physical remote. */
@Composable
internal fun VolumeRocker(onKey: (Int) -> Unit, enabled: Boolean, modifier: Modifier = Modifier, vertical: Boolean = true) {
    val radius = 31.dp

    @Composable
    fun Segment(icon: Icon, description: String, code: Int, mute: Boolean, segment: Modifier) {
        var pressed by remember { mutableStateOf(false) }
        Box(
            segment.clip(RoundedCornerShape(radius)).background(if (pressed) Tok.Seam else Color.Transparent)
                .remoteKeyInput(description, enabled, repeat = !mute, onPress = { onKey(code) }) { pressed = it },
            contentAlignment = Alignment.Center,
        ) {
            if (mute) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(icon, tint = Tok.Dim, size = 18.dp)
                    Spacer(Modifier.height(3.dp))
                    Txt("VOL", TextStyle(color = Tok.Dim, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp))
                }
            } else {
                Ico(icon, size = 22.dp)
            }
        }
    }

    @Composable
    fun Rule() = Box(if (vertical) Modifier.width(30.dp).height(1.dp).background(Tok.Seam) else Modifier.width(1.dp).height(30.dp).background(Tok.Seam))

    Box(modifier.alpha(if (enabled) 1f else 0.45f).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false)) {
        if (vertical) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Segment(Icon.VolumeUp, "Volume up", app.tvremote.atv.Keys.VOLUME_UP, false, Modifier.weight(1f).fillMaxWidth())
                Rule()
                Segment(Icon.Mute, "Mute", app.tvremote.atv.Keys.MUTE, true, Modifier.height(64.dp).fillMaxWidth())
                Rule()
                Segment(Icon.VolumeDown, "Volume down", app.tvremote.atv.Keys.VOLUME_DOWN, false, Modifier.weight(1f).fillMaxWidth())
            }
        } else {
            // Down on the left, up on the right, as on a horizontal slider.
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Segment(Icon.VolumeDown, "Volume down", app.tvremote.atv.Keys.VOLUME_DOWN, false, Modifier.weight(1f).fillMaxHeight())
                Rule()
                Segment(Icon.Mute, "Mute", app.tvremote.atv.Keys.MUTE, true, Modifier.width(80.dp).fillMaxHeight())
                Rule()
                Segment(Icon.VolumeUp, "Volume up", app.tvremote.atv.Keys.VOLUME_UP, false, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/** Screen header: a title with an optional status lamp line, and actions on the right. */
@Composable
internal fun Header(title: String, status: String?, lamp: Lamp?, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Txt(title, Type.Title, maxLines = 1)
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (lamp != null) {
                        Box(Modifier.size(8.dp).background(lamp.color, CircleShape))
                        Spacer(Modifier.width(7.dp))
                    }
                    Txt(status, Type.Small, maxLines = 1)
                }
            }
        }
        trailing()
    }
}

/** A row of choices; the selected one is a bone pill. [icons] are optional per option. */
@Composable
internal fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<Icon?> = emptyList(),
    height: Dp = 40.dp,
) {
    Row(modifier.fillMaxWidth().height(height).border(1.dp, Tok.Seam, RoundedCornerShape(height * 0.34f)).padding(if (height < 40.dp) 2.dp else 3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(height * 0.34f - (if (height < 40.dp) 2.dp else 3.dp)))
                    .background(if (on) Tok.Bone else Color.Transparent)
                    .semantics { this.selected = on }
                    .clickable(role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    icons.getOrNull(i)?.let {
                        Ico(it, tint = if (on) Tok.Ground else Tok.Dim, size = 15.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Txt(
                        label,
                        TextStyle(color = if (on) Tok.Ground else Tok.Dim, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * A flat track with a round knob. [onChange] while dragging or on a tap, [onDone] when the finger lifts.
 * [description] is spoken with the value from [valueText].
 */
@Composable
internal fun Slider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
    description: String = "",
    valueText: (Float) -> String = { it.toString() },
    thumb: Dp = 22.dp,
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier.fillMaxWidth().height(44.dp)
            .semantics {
                contentDescription = description
                stateDescription = valueText(value)
                setProgress { change(it.coerceIn(range)); done(); true }
            }
            .pointerInput(range) {
                fun at(x: Float) = range.start + (x / size.width).coerceIn(0f, 1f) * span
                awaitEachGesture {
                    val down = awaitFirstDown()
                    change(at(down.position.x))
                    do {
                        val e = awaitPointerEvent()
                        e.changes.firstOrNull()?.let { if (it.pressed) { change(at(it.position.x)); it.consume() } }
                    } while (e.changes.any { it.pressed })
                    done()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val w = maxWidth
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Tok.Key))
        Box(Modifier.width(w * fraction).height(6.dp).clip(CircleShape).background(Tok.Signal))
        Box(Modifier.offset(x = (w - thumb) * fraction).size(thumb).background(Tok.Signal, CircleShape))
    }
}

/** A small turning arc, for "working on it". */
@Composable
internal fun Spinner(color: Color = Tok.Signal, size: Dp = 16.dp) {
    val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)))
    Canvas(Modifier.size(size).graphicsLayer { rotationZ = turn }) {
        drawArc(color, 0f, 270f, false, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** A text field box: hairline border, yellow when focused. */
internal fun Modifier.fieldBox(focused: Boolean, radius: Dp = 12.dp): Modifier =
    border(if (focused) 2.dp else 1.dp, if (focused) Tok.Signal else Tok.Seam, RoundedCornerShape(radius))

/**
 * A touch surface that leaves the design's dotted yellow trail behind the finger. It only watches;
 * the gesture handling goes in [gestures]. Only the trail redraws while a finger moves.
 */
@Composable
internal fun TrailPad(hint: String, modifier: Modifier = Modifier, gestures: Modifier = Modifier) {
    val trail = remember { mutableStateListOf<Offset>() }
    var lifted by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifted) {
        if (lifted > 0) {
            delay(450)
            trail.clear()
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    trail.clear()
                    trail.add(down.position)
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        e.changes.firstOrNull { it.pressed }?.let {
                            trail.add(it.position)
                            if (trail.size > 48) trail.removeAt(0)
                        }
                    } while (e.changes.any { it.pressed })
                    lifted++
                }
            }
            .then(gestures),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (trail.size > 1) {
                val p = Path().apply {
                    moveTo(trail[0].x, trail[0].y)
                    for (i in 1 until trail.size) lineTo(trail[i].x, trail[i].y)
                }
                drawPath(
                    p, Tok.Signal,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 11.dp.toPx()))),
                )
            }
            trail.lastOrNull()?.let { drawCircle(Tok.Signal, radius = 20.dp.toPx(), center = it) }
        }
        Txt(
            hint,
            Type.Small.copy(textAlign = TextAlign.Center),
            Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp, start = 16.dp, end = 16.dp),
        )
    }
}

/**
 * Fixed-length code entry with its own keypad, no system keyboard ("Pair: enter code").
 * [rows] are the keypad rows; a blank string leaves a gap. The code lives only in this state and is
 * cleared once submitted.
 */
@Composable
internal fun CodeEntry(
    title: String,
    subtitle: String,
    rows: List<List<String>>,
    actionLabel: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
    length: Int = 6,
    error: String? = null,
    busy: Boolean = false,
    waiting: Boolean = false,
    keyHeight: Dp = 60.dp,
) {
    var code by remember { mutableStateOf("") }
    var shownError by remember { mutableStateOf(error) }
    LaunchedEffect(error) { shownError = error }
    val ready = code.length == length && !busy && !waiting

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(28.dp))
        Txt(title, Type.Display)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (waiting) {
                Spinner(size = 14.dp)
                Spacer(Modifier.width(8.dp))
            }
            Txt(subtitle, Type.Body)
        }
        Spacer(Modifier.height(24.dp))
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = "Code: ${code.toList().joinToString(" ")}" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (i in 0 until length) {
                val border = when {
                    shownError != null -> Tok.Fault
                    i == code.length && !waiting -> Tok.Signal
                    else -> Color.Transparent
                }
                Box(
                    Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(Radius.Small)).background(Tok.Panel)
                        .border(2.dp, border, RoundedCornerShape(Radius.Small)),
                    contentAlignment = Alignment.Center,
                ) { Txt(code.getOrNull(i)?.toString().orEmpty(), Type.Mono.copy(fontSize = 26.sp)) }
            }
        }
        shownError?.let { e ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Top) {
                Ico(Icon.Alert, tint = Tok.Fault, size = 18.dp)
                Spacer(Modifier.width(10.dp))
                Txt(e, Type.Body.copy(color = Tok.Fault, fontSize = 15.sp))
            }
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { k ->
                        if (k.isBlank()) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            PhysicalKey(
                                k,
                                onPress = {
                                    if (code.length < length && !waiting && !busy) {
                                        code += k
                                        shownError = null
                                    }
                                },
                                modifier = Modifier.weight(1f).height(keyHeight),
                            ) { Txt(k, Type.Mono.copy(fontSize = 20.sp)) }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction("Cancel", onCancel, Modifier.weight(1f))
                PhysicalKey("Delete", onPress = {
                    code = code.dropLast(1)
                    shownError = null
                }, modifier = Modifier.weight(1f).height(keyHeight), repeat = true) { Ico(Icon.Delete) }
                PillButton(
                    actionLabel,
                    onClick = {
                        onSubmit(code)
                        code = ""
                    },
                    modifier = Modifier.weight(2f),
                    primary = true,
                    enabled = ready,
                    height = keyHeight,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

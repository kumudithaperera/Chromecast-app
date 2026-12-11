package app.tvremote.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lucide icons (ISC licence), the same ones the Android app uses, as SVG path data on a 24x24 grid. */
internal enum class Icon(vararg val paths: String) {
    Power("M 12 2 v 10", "M 18.4 6.6 a 9 9 0 1 1 -12.77 .04"),
    House(
        "M 15 21 v -8 a 1 1 0 0 0 -1 -1 h -4 a 1 1 0 0 0 -1 1 v 8",
        "M 3 10 a 2 2 0 0 1 .709 -1.528 l 7 -5.999 a 2 2 0 0 1 2.582 0 l 7 5.999 A 2 2 0 0 1 21 10 v 9 a 2 2 0 0 1 -2 2 H 5 a 2 2 0 0 1 -2 -2 z",
    ),
    ArrowLeft("m 12 19 l -7 -7 l 7 -7", "M 19 12 H 5"),
    VolumeDown(SPEAKER, "M 16 9 a 5 5 0 0 1 0 6"),
    VolumeUp(SPEAKER, "M 16 9 a 5 5 0 0 1 0 6", "M 19.364 18.364 a 9 9 0 0 0 0 -12.728"),
    Mute(SPEAKER, "M 22 9 L 16 15", "M 16 9 L 22 15"),
    Tv("M 4 7 H 20 A 2 2 0 0 1 22 9 V 20 A 2 2 0 0 1 20 22 H 4 A 2 2 0 0 1 2 20 V 9 A 2 2 0 0 1 4 7 Z", "M 17 2 L 12 7 L 7 2"),
    ChevronRight("m 9 18 l 6 -6 l -6 -6"),
    ChevronDown("m 6 9 l 6 6 l 6 -6"),
    Alert("m 21.73 18 l -8 -14 a 2 2 0 0 0 -3.48 0 l -8 14 A 2 2 0 0 0 4 21 h 16 a 2 2 0 0 0 1.73 -3", "M 12 9 v 4", "M 12 17 h .01"),
    Delete(
        "M 10 5 a 2 2 0 0 0 -1.344 .519 l -6.328 5.74 a 1 1 0 0 0 0 1.481 l 6.328 5.741 A 2 2 0 0 0 10 19 h 10 a 2 2 0 0 0 2 -2 V 7 a 2 2 0 0 0 -2 -2 z",
        "m 12 9 l 6 6",
        "m 18 9 l -6 6",
    ),
    Refresh(
        "M 3 12 a 9 9 0 0 1 9 -9 a 9.75 9.75 0 0 1 6.74 2.74 L 21 8",
        "M 21 3 v 5 h -5",
        "M 21 12 a 9 9 0 0 1 -9 9 a 9.75 9.75 0 0 1 -6.74 -2.74 L 3 16",
        "M 8 16 H 3 v 5",
    ),
    Link(
        "M 10 13 a 5 5 0 0 0 7.54 .54 l 3 -3 a 5 5 0 0 0 -7.07 -7.07 l -1.72 1.71",
        "M 14 11 a 5 5 0 0 0 -7.54 -.54 l -3 3 a 5 5 0 0 0 7.07 7.07 l 1.71 -1.71",
    ),
    More("M 12 12 h .01", "M 12 5 h .01", "M 12 19 h .01"),
    MousePointer("M 4.037 4.688 a .495 .495 0 0 1 .651 -.651 l 16 6.5 a .5 .5 0 0 1 -.063 .947 l -6.124 1.58 a 2 2 0 0 0 -1.438 1.435 l -1.579 6.126 a .5 .5 0 0 1 -.947 .063 z"),
    X("M 18 6 L 6 18", "m 6 6 l 12 12"),
    BookOpen(
        "M 12 7 v 14",
        "M 3 18 a 1 1 0 0 1 -1 -1 V 4 a 1 1 0 0 1 1 -1 h 5 a 4 4 0 0 1 4 4 a 4 4 0 0 1 4 -4 h 5 a 1 1 0 0 1 1 1 v 13 a 1 1 0 0 1 -1 1 h -6 a 3 3 0 0 0 -3 3 a 3 3 0 0 0 -3 -3 z",
    ),
    Keyboard(
        "M 10 8 h .01", "M 12 12 h .01", "M 14 8 h .01", "M 16 12 h .01", "M 18 8 h .01", "M 6 8 h .01", "M 7 16 h 10", "M 8 12 h .01",
        "M 4 4 H 20 A 2 2 0 0 1 22 6 V 18 A 2 2 0 0 1 20 20 H 4 A 2 2 0 0 1 2 18 V 6 A 2 2 0 0 1 4 4 Z",
    ),
    Send(
        "M 14.536 21.686 a .5 .5 0 0 0 .937 -.024 l 6.5 -19 a .496 .496 0 0 0 -.635 -.635 l -19 6.5 a .5 .5 0 0 0 -.024 .937 l 7.93 3.18 a 2 2 0 0 1 1.112 1.11 z",
        "m 21.854 2.147 l -10.94 10.939",
    ),
    Lock("M 5 11 H 19 A 2 2 0 0 1 21 13 V 20 A 2 2 0 0 1 19 22 H 5 A 2 2 0 0 1 3 20 V 13 A 2 2 0 0 1 5 11 Z", "M 7 11 V 7 a 5 5 0 0 1 10 0 v 4"),
    Globe("M 2 12 A 10 10 0 1 0 22 12 A 10 10 0 1 0 2 12 Z", "M 12 2 a 14.5 14.5 0 0 0 0 20 a 14.5 14.5 0 0 0 0 -20", "M 2 12 h 20"),
    ChevronUp("m 18 15 l -6 -6 l -6 6"),
    Play("M 6 3 L 20 12 L 6 21 L 6 3 Z"),
    Pause(
        "M 15 4 H 17 A 1 1 0 0 1 18 5 V 19 A 1 1 0 0 1 17 20 H 15 A 1 1 0 0 1 14 19 V 5 A 1 1 0 0 1 15 4 Z",
        "M 7 4 H 9 A 1 1 0 0 1 10 5 V 19 A 1 1 0 0 1 9 20 H 7 A 1 1 0 0 1 6 19 V 5 A 1 1 0 0 1 7 4 Z",
    ),
    Rewind("M 11 19 L 2 12 L 11 5 L 11 19 Z", "M 22 19 L 13 12 L 22 5 L 22 19 Z"),
    FastForward("M 13 19 L 22 12 L 13 5 L 13 19 Z", "M 2 19 L 11 12 L 2 5 L 2 19 Z"),
    Clapperboard(
        "M 20.2 6 L 3 11 l -.9 -2.4 c -.3 -1.1 .3 -2.2 1.3 -2.5 l 13.5 -4 c 1.1 -.3 2.2 .3 2.5 1.3 Z",
        "m 6.2 5.3 l 3.1 3.9",
        "m 12.4 3.4 l 3.1 4",
        "M 3 11 h 18 v 8 a 2 2 0 0 1 -2 2 H 5 a 2 2 0 0 1 -2 -2 Z",
    ),
    Maximize("M8 3H5a2 2 0 0 0-2 2v3", "M21 8V5a2 2 0 0 0-2-2h-3", "M3 16v3a2 2 0 0 0 2 2h3", "M16 21h3a2 2 0 0 0 2-2v-3"),
    ShieldCheck(
        "M 20 13 c 0 5 -3.5 7.5 -7.66 8.95 a 1 1 0 0 1 -.67 -.01 C 7.5 20.5 4 18 4 13 V 6 a 1 1 0 0 1 1 -1 c 2 0 4.5 -1.2 6.24 -2.72 a 1.17 1.17 0 0 1 1.52 0 C 14.51 3.81 17 5 19 5 a 1 1 0 0 1 1 1 z",
        "m 9 12 l 2 2 l 4 -4",
    ),
    CornerDownLeft("M 9 10 L 4 15 L 9 20", "M 20 4 v 7 a 4 4 0 0 1 -4 4 H 4"),
    Minus("M5 12h14"),
    Plus("M5 12h14", "M12 5v14"),
    Snowflake(
        "m10 20-1.25-2.5L6 18", "M10 4 8.75 6.5 6 6", "m14 20 1.25-2.5L18 18", "m14 4 1.25 2.5L18 6", "m17 21-3-6h-4", "m17 3-3 6 1.5 3",
        "M2 12h6.5L10 9", "m20 10-1.5 2 1.5 2", "M22 12h-6.5L14 15", "m4 10 1.5 2L4 14", "m7 21 3-6-1.5-3", "m7 3 3 6h4",
    ),
    Droplet("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z"),
    Sun(
        "M 8 12 a 4 4 0 1 0 8 0 a 4 4 0 1 0 -8 0", "M12 2v2", "M12 20v2", "m4.93 4.93 1.41 1.41", "m17.66 17.66 1.41 1.41",
        "M2 12h2", "M20 12h2", "m6.34 17.66-1.41 1.41", "m19.07 4.93-1.41 1.41",
    ),
    Wind("M12.8 19.6A2 2 0 1 0 14 16H2", "M17.5 8a2.5 2.5 0 1 1 2 4H2", "M9.8 4.4A2 2 0 1 1 11 8H2"),
    Thermometer("M14 4v10.54a4 4 0 1 1-4 0V4a2 2 0 0 1 4 0Z"),
    Search("m21 21-4.34-4.34", "M 3 11 a 8 8 0 1 0 16 0 a 8 8 0 1 0 -16 0"),
    AirVent(
        "M 6 12 H 4 a 2 2 0 0 1 -2 -2 V 5 a 2 2 0 0 1 2 -2 h 16 a 2 2 0 0 1 2 2 v 5 a 2 2 0 0 1 -2 2 h -2",
        "M 6 8 h 12",
        "M 18.3 17.7 a 2.5 2.5 0 0 1 -3.16 3.83 a 2.53 2.53 0 0 1 -1.14 -2 V 12",
        "M 6.6 15.6 A 2 2 0 1 0 10 17 v -5",
    ),
    Printer(
        "M 6 18 H 4 a 2 2 0 0 1 -2 -2 v -5 a 2 2 0 0 1 2 -2 h 16 a 2 2 0 0 1 2 2 v 5 a 2 2 0 0 1 -2 2 h -2",
        "M 6 9 V 3 a 1 1 0 0 1 1 -1 h 10 a 1 1 0 0 1 1 1 v 6",
        "M 7 14 H 17 A 1 1 0 0 1 18 15 V 21 A 1 1 0 0 1 17 22 H 7 A 1 1 0 0 1 6 21 V 15 A 1 1 0 0 1 7 14 Z",
    ),
}

private const val SPEAKER =
    "M 11 4.702 a .705 .705 0 0 0 -1.203 -.498 L 6.413 7.587 A 1.4 1.4 0 0 1 5.416 8 H 3 a 1 1 0 0 0 -1 1 v 6 a 1 1 0 0 0 1 1 h 2.416 a 1.4 1.4 0 0 1 .997 .413 l 3.383 3.384 A .705 .705 0 0 0 11 19.298 z"

/** Decorative: the key or button around it carries the spoken label. */
@Composable
internal fun Ico(icon: Icon, tint: Color = Tok.Bone, size: Dp = 22.dp) {
    val paths = remember(icon) { icon.paths.map { PathParser().parsePathString(it).toPath() } }
    Canvas(Modifier.size(size)) {
        val unit = this.size.width / 24f
        scale(unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            paths.forEach { drawPath(it, tint, style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

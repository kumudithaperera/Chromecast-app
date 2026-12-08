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

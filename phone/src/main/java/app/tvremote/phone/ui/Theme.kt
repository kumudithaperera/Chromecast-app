package app.tvremote.phone.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.phone.R

/** Which palette the app uses. System follows the phone's light or dark setting. */
enum class Appearance { System, Light, Dark }

private class Palette(
    val ground: Color,
    val panel: Color,
    val key: Color,
    val seam: Color,
    val bone: Color,
    val dim: Color,
    val signal: Color,
    val ok: Color,
    val fault: Color,
    val keyHighlight: Color,
    val keyLip: Color,
    val signalLip: Color,
)

/** Palette from the Doop canvas brief: a 1970s moulded-plastic pocket calculator, in black or in cream. */
private val DarkPalette = Palette(
    ground = Color(0xFF121211), // moulded plastic
    panel = Color(0xFF1C1C1A), // case panel
    key = Color(0xFF2C2B29), // key cap
    seam = Color(0xFF3B3A37), // hairlines
    bone = Color(0xFFEDEAE2), // printed legend
    dim = Color(0xFFA5A29A), // worn legend
    signal = Color(0xFFF4BE1D), // the yellow key: one per screen
    ok = Color(0xFF7CC27F), // status lamp
    fault = Color(0xFFF0705A), // fault lamp
    keyHighlight = Color(0xFF3F3E3A),
    keyLip = Color(0xFF000000),
    signalLip = Color(0xFF7A5E06),
)

private val LightPalette = Palette(
    ground = Color(0xFFEFEDE6), // paper
    panel = Color(0xFFE4E1D8),
    key = Color(0xFFD6D3C9),
    seam = Color(0xFFC4C0B4),
    bone = Color(0xFF1D1C1A), // printed ink
    dim = Color(0xFF6B6860),
    signal = Color(0xFFF4BE1D),
    ok = Color(0xFF3E8E43),
    fault = Color(0xFFBE4029),
    keyHighlight = Color(0xFFF6F4EE),
    keyLip = Color(0xFFA9A59A),
    signalLip = Color(0xFFB58A0A),
)

/**
 * The colours every screen uses. They read from the current palette, so a screen redraws when
 * [TvRemoteTheme] switches between light and dark.
 */
object Tok {
    private var palette by mutableStateOf(DarkPalette)

    internal fun use(dark: Boolean) {
        val next = if (dark) DarkPalette else LightPalette
        if (palette !== next) palette = next
    }

    val Ground get() = palette.ground
    val Panel get() = palette.panel
    val Key get() = palette.key
    val Seam get() = palette.seam
    val Bone get() = palette.bone
    val Dim get() = palette.dim
    val Signal get() = palette.signal
    val Ok get() = palette.ok
    val Fault get() = palette.fault
    val KeyHighlight get() = palette.keyHighlight
    val KeyLip get() = palette.keyLip
    val SignalLip get() = palette.signalLip

    /** Text and icons on the yellow key: dark in both palettes. */
    val OnSignal = Color(0xFF121211)
}

/** Corner radii: between a pill and a square. */
object Radius {
    val Small = 8.dp
    val Medium = 12.dp
    val Large = 18.dp
    /** Pill-shaped keys, chips and buttons. */
    val Key = 16.dp
}

@OptIn(ExperimentalTextApi::class)
private fun grotesk(weight: FontWeight) =
    Font(R.font.schibsted_grotesk, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Grotesk = FontFamily(
    grotesk(FontWeight.Normal),
    grotesk(FontWeight.Medium),
    grotesk(FontWeight.SemiBold),
    grotesk(FontWeight.Bold),
)

/** For technical values only: IPs, codes, links. */
val Mono = FontFamily(
    Font(R.font.dm_mono_regular, FontWeight.Normal),
    Font(R.font.dm_mono_medium, FontWeight.Medium),
)

private fun style(size: Int, weight: FontWeight = FontWeight.Normal, line: Float = 1.35f, tracking: Float = 0f) =
    TextStyle(fontFamily = Grotesk, fontSize = size.sp, fontWeight = weight, lineHeight = (size * line).sp, letterSpacing = tracking.sp)

private val Type = Typography(
    displaySmall = style(32, FontWeight.SemiBold, 1.12f, -0.4f),
    headlineSmall = style(24, FontWeight.SemiBold, 1.2f),
    titleLarge = style(20, FontWeight.SemiBold, 1.2f, -0.2f),
    titleMedium = style(17, FontWeight.SemiBold, 1.25f),
    titleSmall = style(14, FontWeight.SemiBold),
    bodyLarge = style(15),
    bodyMedium = style(14),
    bodySmall = style(13),
    labelLarge = style(15, FontWeight.SemiBold),
    labelMedium = style(12, FontWeight.Medium),
    labelSmall = style(11, FontWeight.Medium),
)

/** True when [appearance] means the dark palette right now. */
@Composable
fun isDark(appearance: Appearance): Boolean = when (appearance) {
    Appearance.System -> isSystemInDarkTheme()
    Appearance.Light -> false
    Appearance.Dark -> true
}

@Composable
fun TvRemoteTheme(appearance: Appearance = Appearance.System, content: @Composable () -> Unit) {
    val dark = isDark(appearance)
    Tok.use(dark)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(
        primary = Tok.Signal,
        onPrimary = Tok.OnSignal,
        secondary = Tok.Bone,
        onSecondary = Tok.Ground,
        secondaryContainer = Tok.Key,
        onSecondaryContainer = Tok.Bone,
        background = Tok.Ground,
        onBackground = Tok.Bone,
        surface = Tok.Ground,
        onSurface = Tok.Bone,
        surfaceVariant = Tok.Panel,
        onSurfaceVariant = Tok.Dim,
        surfaceContainer = Tok.Panel,
        surfaceContainerHigh = Tok.Panel,
        surfaceContainerHighest = Tok.Key,
        surfaceContainerLow = Tok.Panel,
        error = Tok.Fault,
        onError = Tok.Ground,
        outline = Tok.Seam,
        outlineVariant = Tok.Seam,
    )
    MaterialTheme(colorScheme = colors, typography = Type, content = content)
}

package app.tvremote.shared

// Copied from the Android phone app (ui/Kit.kt), foundation only and in the system font. Keep the look in step.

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
    val Display = TextStyle(color = Tok.Bone, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
    val Title = TextStyle(color = Tok.Bone, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    val Subtitle = TextStyle(color = Tok.Bone, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(color = Tok.Dim, fontSize = 16.sp, lineHeight = 22.sp)
    val Small = TextStyle(color = Tok.Dim, fontSize = 13.sp, lineHeight = 18.sp)
    val Label = TextStyle(color = Tok.Bone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val Mono = TextStyle(color = Tok.Bone, fontSize = 16.sp, fontFamily = FontFamily.Monospace)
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
        on -> Tok.Ground
        enabled -> Tok.Bone
        else -> Tok.Dim
    }
    Row(
        modifier
            .height(height)
            .keyCap(if (on) Tok.Signal else Tok.Key, if (on) Tok.SignalLip else Tok.KeyLip, if (on) null else Tok.KeyHighlight, false)
            .clip(RoundedCornerShape(50))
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
        modifier.height(56.dp).clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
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

internal enum class Lamp(val color: Color) { Ok(Tok.Ok), Busy(Tok.Signal), Fault(Tok.Fault) }

/** A connection problem with a title, an explanation and its actions in a row underneath. */
@Composable
internal fun ProblemCard(title: String, body: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tok.Panel).height(IntrinsicSize.Min)) {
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
        Modifier.border(1.dp, border, RoundedCornerShape(10.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** Volume up, mute and volume down on one key cap, like the rocker on a physical remote. */
@Composable
internal fun VolumeRocker(onKey: (Int) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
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
    fun Rule() = Box(Modifier.width(30.dp).height(1.dp).background(Tok.Seam))

    Box(modifier.alpha(if (enabled) 1f else 0.45f).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Segment(Icon.VolumeUp, "Volume up", app.tvremote.atv.Keys.VOLUME_UP, false, Modifier.weight(1f).fillMaxWidth())
            Rule()
            Segment(Icon.Mute, "Mute", app.tvremote.atv.Keys.MUTE, true, Modifier.height(64.dp).fillMaxWidth())
            Rule()
            Segment(Icon.VolumeDown, "Volume down", app.tvremote.atv.Keys.VOLUME_DOWN, false, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

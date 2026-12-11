package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tvremote.atv.Connection
import app.tvremote.atv.Keys
import app.tvremote.atv.TvController
import app.tvremote.atv.UiState

private val ROCKER_WIDTH = 62.dp
private val PAD_GAP = 12.dp

/** The Remote tab of the Android app's revamp, with the keys this iPhone version supports. */
@Composable
internal fun RemoteScreen(
    ui: UiState,
    controller: TvController,
    onDevices: () -> Unit,
    onSwitchTv: () -> Unit,
    onForget: () -> Unit,
    openSettings: () -> Unit,
) {
    val connected = ui.connection is Connection.Connected
    val tvName = ui.tv?.name ?: "TV"
    var menuOpen by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    val key: (Int) -> Unit = controller::key

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            RemoteHeader(tvName, statusLine(ui), lampFor(ui.connection), connected, onDevices, onSwitchTv, onPower = { key(Keys.POWER) }) {
                HeaderButton(Icon.More, "More options") { menuOpen = true }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val width = maxWidth - 40.dp
                // The design's 276dp pad beside a 62dp volume rocker; narrower phones shrink the pad, not the keys.
                val pad = minOf(276.dp, width - ROCKER_WIDTH - PAD_GAP)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp)) {
                    OfflineCard(ui, controller, onSwitchTv, openSettings)
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PAD_GAP)) {
                        DPad(onKey = { key(it.code) }, diameter = pad, enabled = connected)
                        VolumeRocker(key, enabled = connected, modifier = Modifier.width(ROCKER_WIDTH).height(pad))
                    }
                    Spacer(Modifier.height(26.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PhysicalKey("Back", { key(Keys.BACK) }, Modifier.weight(1.5f).height(68.dp), enabled = connected) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Ico(Icon.ArrowLeft)
                                Spacer(Modifier.width(8.dp))
                                Txt("Back", Type.Label)
                            }
                        }
                        PhysicalKey("Home", { key(Keys.HOME) }, Modifier.weight(1f).height(68.dp), enabled = connected) { Ico(Icon.House) }
                    }
                    if (connected && ui.volumeControl == false) VolumeNote()
                }
            }
        }
        if (menuOpen) {
            Menu(
                onDismiss = { menuOpen = false },
                items = listOf(
                    "Switch TV" to onSwitchTv,
                    "Pair again" to controller::repair,
                    "Forget this TV" to { forgetting = true },
                ),
            )
        }
        if (forgetting) {
            Confirm(
                title = "Forget $tvName?",
                body = "You'll need the pairing code from the TV to use it again.",
                action = "Forget",
                onConfirm = {
                    forgetting = false
                    onForget()
                },
                onDismiss = { forgetting = false },
            )
        }
    }
}

private val DPadKey.code: Int
    get() = when (this) {
        DPadKey.Up -> Keys.DPAD_UP
        DPadKey.Down -> Keys.DPAD_DOWN
        DPadKey.Left -> Keys.DPAD_LEFT
        DPadKey.Right -> Keys.DPAD_RIGHT
        DPadKey.Ok -> Keys.DPAD_CENTER
    }

internal fun statusLine(ui: UiState): String = when (ui.connection) {
    Connection.Connected -> when {
        ui.poweredOn == false -> "Connected · TV is off"
        else -> ui.model?.let { "Connected · $it" } ?: "Connected"
    }
    Connection.Connecting -> "Connecting…"
    is Connection.Pairing -> "Pairing…"
    else -> "Not connected"
}

internal fun lampFor(c: Connection): Lamp = when (c) {
    Connection.Connected -> Lamp.Ok
    Connection.Connecting, is Connection.Pairing -> Lamp.Busy
    else -> Lamp.Fault
}

/** Back to All devices, then the TV name opens the TV list; Power sits apart from Home, then the menu. */
@Composable
private fun RemoteHeader(
    tvName: String,
    status: String,
    lamp: Lamp,
    connected: Boolean,
    onDevices: () -> Unit,
    onSwitchTv: () -> Unit,
    onPower: () -> Unit,
    menu: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderButton(Icon.ArrowLeft, "All devices", onDevices)
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(Radius.Medium))
                .clickable(role = Role.Button, onClick = onSwitchTv)
                .semantics(mergeDescendants = true) { contentDescription = "$tvName, $status. Switch TV" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(tvName, Type.Title, Modifier.weight(1f, fill = false), maxLines = 1)
                Spacer(Modifier.width(6.dp))
                Ico(Icon.ChevronDown, tint = Tok.Dim, size = 18.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(lamp.color, CircleShape))
                Spacer(Modifier.width(7.dp))
                Txt(status, Type.Small, maxLines = 1)
            }
        }
        if (connected) {
            PhysicalKey("Power", onPower, Modifier.size(48.dp)) { Ico(Icon.Power, size = 20.dp) }
            Spacer(Modifier.width(4.dp))
        }
        menu()
    }
}

/** What went wrong, the one action that fixes it, and a way to pick another TV. Nothing while it's fine. */
@Composable
private fun OfflineCard(ui: UiState, controller: TvController, onSwitchTv: () -> Unit, openSettings: () -> Unit) {
    val name = ui.tv?.name ?: "the TV"
    when (val c = ui.connection) {
        is Connection.Failed -> when {
            c.localNetworkDenied -> LocalNetworkCard(openSettings)
            c.needsRepair -> ProblemCard("Pair with $name again", c.message) {
                PillButton("Pair again", controller::repair, Modifier.weight(1f), primary = true, icon = Icon.Link)
                PillButton("Choose a TV", onSwitchTv, Modifier.weight(1f))
            }
            else -> ProblemCard("Can't reach $name", c.message) {
                PillButton("Retry", controller::connect, Modifier.weight(1f), primary = true, icon = Icon.Refresh)
                PillButton("Choose a TV", onSwitchTv, Modifier.weight(1f))
            }
        }
        Connection.Idle -> ProblemCard("Not connected", "The remote isn't connected to $name.") {
            PillButton("Connect", controller::connect, Modifier.weight(1f), primary = true)
            PillButton("Choose a TV", onSwitchTv, Modifier.weight(1f))
        }
        else -> Unit
    }
}

/** Shown when the Chromecast says it won't pass volume on to the TV, so dead volume keys aren't a mystery. */
@Composable
private fun VolumeNote() {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Top) {
        Ico(Icon.Alert, tint = Tok.Dim, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Txt("Volume isn't reaching your TV: HDMI-CEC volume control is switched off on this Chromecast.", Type.Small)
    }
}

/** A scrim that closes on tap, with [content] on top. */
@Composable
internal fun Overlay(onDismiss: () -> Unit, alignment: Alignment, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
            .clickable(onClickLabel = "Close", onClick = onDismiss)
            .padding(16.dp),
        contentAlignment = alignment,
    ) {
        // Taps inside the panel must not reach the scrim.
        Box(Modifier.pointerInput(Unit) { detectTapGestures {} }) { content() }
    }
}

/** The "Remote menu": a panel with plain rows; with [dangerLast], the last row is destructive, in the fault colour. */
@Composable
internal fun Menu(onDismiss: () -> Unit, items: List<Pair<String, () -> Unit>>, dangerLast: Boolean = true) {
    Overlay(onDismiss, Alignment.TopEnd) {
        Column(Modifier.width(240.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel).border(1.dp, Tok.Seam, RoundedCornerShape(Radius.Medium))) {
            items.forEachIndexed { i, (label, action) ->
                val danger = dangerLast && i == items.lastIndex
                if (danger) Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
                Txt(
                    label,
                    Type.Body.copy(color = if (danger) Tok.Fault else Tok.Bone),
                    Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        onDismiss()
                        action()
                    }.padding(horizontal = 16.dp, vertical = 15.dp),
                )
            }
        }
    }
}

@Composable
internal fun Confirm(title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Overlay(onDismiss, Alignment.Center) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(20.dp)) {
            Txt(title, Type.Title)
            Spacer(Modifier.height(8.dp))
            Txt(body, Type.Body)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextAction("Cancel", onDismiss)
                PillButton(action, onConfirm, primary = true)
            }
        }
    }
}

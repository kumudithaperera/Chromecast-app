package app.tvremote.phone.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tvremote.phone.R
import app.tvremote.lan.AcChoices
import app.tvremote.lan.AcStatus
import app.tvremote.lan.AcUi
import app.tvremote.lan.PrinterChoices
import app.tvremote.lan.PrinterConn
import app.tvremote.lan.PrinterUi
import app.tvremote.phone.data.UiState

/** What the app can control. */
enum class Device { TV, AC, PRINTER }

/** "All devices": the first screen. The TV, the AC and the printer. */
@Composable
fun DeviceHome(ui: UiState, ac: AcUi, printer: PrinterUi, appearance: Appearance, onAppearance: (Appearance) -> Unit, onOpenTv: () -> Unit, onOpenAc: () -> Unit, onOpenPrinter: () -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) AppearanceSheet(appearance, onAppearance) { choosing = false }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 28.dp)) {
            Text("All devices", style = MaterialTheme.typography.displaySmall, color = Tok.Bone)
            Spacer(Modifier.height(10.dp))
            Text("Your phone and each device must be on the same Wi-Fi.", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
            Spacer(Modifier.height(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val tv = ui.tv
                if (tv != null) {
                    DeviceRow(R.drawable.ic_tv, tv.name, statusLine(ui), lampFor(ui.connection), onOpenTv)
                } else {
                    DeviceRow(R.drawable.ic_tv, "TV", "Chromecast with Google TV · set up", null, onOpenTv)
                }
                if (ac.host != null) {
                    DeviceRow(R.drawable.ic_air_vent, "Air conditioner", AcChoices.status(ac), acLamp(ac.status), onOpenAc)
                } else {
                    DeviceRow(R.drawable.ic_air_vent, "Air conditioner", "Midea · set up", null, onOpenAc)
                }
                if (printer.host != null) {
                    DeviceRow(R.drawable.ic_printer, "Printer", PrinterChoices.status(printer), printerLamp(printer.conn), onOpenPrinter)
                } else {
                    DeviceRow(R.drawable.ic_printer, "Printer", "Wi-Fi printer · set up", null, onOpenPrinter)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(Radius.Small))
                    .clickable(role = Role.Button, onClickLabel = "Change appearance") { choosing = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Appearance", style = MaterialTheme.typography.titleSmall, color = Tok.Bone, modifier = Modifier.weight(1f))
                Text(appearance.name, style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
                Spacer(Modifier.width(8.dp))
                Ico(R.drawable.ic_chevron_right, tint = Tok.Dim, size = 18.dp)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.Top) {
                Ico(R.drawable.ic_shield_check, tint = Tok.Dim, size = 18.dp)
                Spacer(Modifier.width(12.dp))
                Text("The app talks to each device over this Wi-Fi only.", style = MaterialTheme.typography.bodySmall, color = Tok.Dim)
            }
        }
    }
}

/**
 * One device: icon on a round key, name, and a status line. A row with no [lamp] is not set up
 * yet and is drawn dashed; one with no [onClick] is not available yet and has no chevron.
 */
@Composable
private fun DeviceRow(@DrawableRes icon: Int, name: String, status: String, lamp: Lamp?, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(Radius.Medium)
    val ready = lamp != null
    val base = Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(shape)
    val surface = if (ready) {
        base.background(Tok.Panel)
    } else {
        base.drawBehind {
            drawRoundRect(
                color = Tok.Seam,
                cornerRadius = CornerRadius(Radius.Medium.toPx()),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
            )
        }
    }
    val clickable = if (onClick != null) surface.clickable(role = Role.Button, onClick = onClick) else surface
    Row(
        clickable.clearAndSetSemantics { contentDescription = "$name, $status" }
            .padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val circle = Modifier.size(52.dp)
        Box(
            if (ready) circle.keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, pressed = false, radius = null) else circle.border(1.dp, Tok.Seam, RoundedCornerShape(30)),
            contentAlignment = Alignment.Center,
        ) { Ico(icon, tint = if (onClick != null) Tok.Bone else Tok.Dim) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = if (onClick != null) Tok.Bone else Tok.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (lamp != null) {
                    Box(Modifier.size(8.dp).background(lamp.color, CircleShape))
                    Spacer(Modifier.width(7.dp))
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = Tok.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onClick != null) Ico(R.drawable.ic_chevron_right, tint = Tok.Dim, size = 20.dp)
    }
}

private fun acLamp(status: AcStatus): Lamp = when (status) {
    AcStatus.Online -> Lamp.Ok
    AcStatus.Connecting -> Lamp.Busy
    AcStatus.Idle -> Lamp.Idle
    AcStatus.Unreachable, AcStatus.KeyRejected -> Lamp.Fault
}

private fun printerLamp(conn: PrinterConn): Lamp = when (conn) {
    PrinterConn.Online -> Lamp.Ok
    PrinterConn.Connecting -> Lamp.Busy
    PrinterConn.Idle -> Lamp.Idle
    PrinterConn.Unreachable -> Lamp.Fault
}

/** Pick light, dark, or follow the phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceSheet(current: Appearance, onPick: (Appearance) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tok.Panel,
        scrimColor = Tok.Ground.copy(alpha = 0.6f),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Appearance", style = MaterialTheme.typography.headlineSmall, color = Tok.Bone)
            Spacer(Modifier.height(6.dp))
            Text("System follows your phone's light or dark setting.", style = MaterialTheme.typography.bodySmall, color = Tok.Dim)
            Spacer(Modifier.height(20.dp))
            val all = Appearance.values().toList()
            Segmented(all.map { it.name }, all.indexOf(current), { onPick(all[it]) }, height = 52.dp)
        }
    }
}

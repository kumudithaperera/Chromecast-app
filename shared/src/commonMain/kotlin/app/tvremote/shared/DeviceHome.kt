package app.tvremote.shared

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import app.tvremote.atv.UiState
import app.tvremote.lan.AcChoices
import app.tvremote.lan.AcStatus
import app.tvremote.lan.AcUi
import app.tvremote.lan.PrinterChoices
import app.tvremote.lan.PrinterConn
import app.tvremote.lan.PrinterUi

/** "All devices": the first screen: the TV, the AC and the printer. */
@Composable
internal fun DeviceHome(ui: UiState, ac: AcUi, printer: PrinterUi, appearance: Appearance, onAppearance: (Appearance) -> Unit, onOpenTv: () -> Unit, onOpenAc: () -> Unit, onOpenPrinter: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 24.dp)) {
            Txt("All devices", Type.Display)
            Spacer(Modifier.height(10.dp))
            Txt("Your phone and each device must be on the same Wi-Fi.", Type.Body)
            Spacer(Modifier.height(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val tv = ui.tv
                if (tv != null) {
                    DeviceRow(Icon.Tv, tv.name, statusLine(ui), lampFor(ui.connection), onOpenTv)
                } else {
                    DeviceRow(Icon.Tv, "TV", "Chromecast with Google TV · set up", null, onOpenTv)
                }
                if (ac.host != null) {
                    DeviceRow(Icon.AirVent, "Air conditioner", AcChoices.status(ac), acLamp(ac.status), onOpenAc)
                } else {
                    DeviceRow(Icon.AirVent, "Air conditioner", "Midea · set up", null, onOpenAc)
                }
                if (printer.host != null) {
                    DeviceRow(Icon.Printer, "Printer", PrinterChoices.status(printer), printerLamp(printer.conn), onOpenPrinter)
                } else {
                    DeviceRow(Icon.Printer, "Printer", "Wi-Fi printer · set up", null, onOpenPrinter)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(Radius.Small))
                        .clickable(role = Role.Button, onClickLabel = "Change appearance") { choosing = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt("Appearance", Type.Subtitle, Modifier.weight(1f))
                    Txt(appearance.name, Type.Body)
                    Spacer(Modifier.width(8.dp))
                    Ico(Icon.ChevronRight, tint = Tok.Dim, size = 18.dp)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Ico(Icon.ShieldCheck, tint = Tok.Dim, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Txt("The app talks to each device over this Wi-Fi only.", Type.Small)
                }
            }
        }
    }
    if (choosing) AppearanceSheet(appearance, onAppearance) { choosing = false }
    }
}

/** Pick light, dark, or follow the phone. */
@Composable
private fun AppearanceSheet(current: Appearance, onPick: (Appearance) -> Unit, onDismiss: () -> Unit) {
    Overlay(onDismiss, Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(20.dp)) {
            Txt("Appearance", Type.Title)
            Spacer(Modifier.height(6.dp))
            Txt("System follows your phone's light or dark setting.", Type.Small)
            Spacer(Modifier.height(20.dp))
            val all = Appearance.entries
            Segmented(all.map { it.name }, all.indexOf(current), { onPick(all[it]) }, height = 52.dp)
        }
    }
}

/**
 * One device: icon on a round key, name, and a status line. A row with no [lamp] is not set up
 * yet and is drawn dashed; one with no [onClick] is not available yet and has no chevron.
 */
@Composable
private fun DeviceRow(icon: Icon, name: String, status: String, lamp: Lamp?, onClick: (() -> Unit)?) {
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
            if (ready) circle.keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false) else circle.border(1.dp, Tok.Seam, RoundedCornerShape(30)),
            contentAlignment = Alignment.Center,
        ) { Ico(icon, tint = if (onClick != null) Tok.Bone else Tok.Dim) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, Type.Subtitle.copy(color = if (onClick != null) Tok.Bone else Tok.Dim), maxLines = 1)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (lamp != null) {
                    Box(Modifier.size(8.dp).background(lamp.color, CircleShape))
                    Spacer(Modifier.width(7.dp))
                }
                Txt(status, Type.Small, maxLines = 1)
            }
        }
        if (onClick != null) Ico(Icon.ChevronRight, tint = Tok.Dim, size = 20.dp)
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

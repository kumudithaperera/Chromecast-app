package app.tvremote.shared

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.parseIpv4
import app.tvremote.lan.JobState
import app.tvremote.lan.PrintJob
import app.tvremote.lan.PrinterChoices
import app.tvremote.lan.PrinterConn
import app.tvremote.lan.PrinterController
import app.tvremote.lan.PrinterInfo
import app.tvremote.lan.PrinterState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Android has the same screens in phone/.../ui/PrinterScreens.kt. Keep them in step.

/** The printer: pick one until it is saved, then its status and print queue. */
@Composable
internal fun PrinterFlow(printer: PrinterController, inbox: PrintInbox, decode: (ByteArray) -> ImageBitmap?, onBack: () -> Unit) {
    DisposableEffect(printer) {
        printer.setVisible(true)
        onDispose { printer.setVisible(false) }
    }
    val ui by printer.ui.collectAsState()
    val document by inbox.pending.collectAsState()
    val waiting = document
    when {
        // A file is waiting: choose a printer first if there isn't one yet, then print it.
        ui.host == null -> PrinterFindScreen(printer, waiting?.name, onBack = { inbox.clear(); onBack() })
        waiting != null -> PrintScreen(waiting, printer, decode, onBack = inbox::clear, onSent = inbox::clear)
        else -> PrinterMain(printer, onBack)
    }
}

/** "Add the printer": printers answering on the Wi-Fi, tips, and a typed address. */
@Composable
private fun PrinterFindScreen(printer: PrinterController, printing: String?, onBack: () -> Unit) {
    var found by remember { mutableStateOf<List<PrinterInfo>>(emptyList()) }
    var searching by remember { mutableStateOf(true) }
    LaunchedEffect(printer) {
        while (true) {
            searching = true
            found = runCatching { printer.scan() }.getOrDefault(found)
            searching = false
            delay(3_000)
        }
    }
    val scope = rememberCoroutineScope()
    val ipState = rememberTextFieldState("")
    val address = parseIpv4(ipState.text.toString())
    var asking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pick: (PrinterInfo) -> Unit = { info ->
        if (!asking) {
            asking = true
            problem = null
            scope.launch {
                if (!printer.connect(info)) problem = "No printer answered at ${info.host}."
                asking = false
            }
        }
    }
    val connect = {
        if (address != null && !asking) {
            asking = true
            problem = null
            scope.launch {
                val answer = runCatching { printer.scan(address) }.getOrDefault(emptyList()).firstOrNull()
                asking = false
                if (answer != null) pick(answer) else problem = "No printer answered at $address."
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        AcHeader("Add the printer", "Not set up yet", null, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Txt(
                if (printing != null) "Choose your printer to print “$printing”." else "Works with Wi-Fi printers on this network. Nothing is installed on the printer.",
                Type.Body,
            )
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (searching) {
                    Spinner(size = 14.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Txt(
                    when {
                        found.isNotEmpty() -> "${found.size} found on your Wi-Fi"
                        searching -> "Searching your Wi-Fi…"
                        else -> "Nothing found yet"
                    },
                    Type.Small.copy(fontWeight = FontWeight.SemiBold),
                )
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                found.forEach { info ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel)
                            .clickable(role = Role.Button) { pick(info) }
                            .clearAndSetSemantics { contentDescription = "Printer ${info.name} at ${info.host}" }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(52.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false), contentAlignment = Alignment.Center) { Ico(Icon.Printer) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(info.model ?: info.name, Type.Subtitle, maxLines = 1)
                            Txt("${info.host} · tap to connect", Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim), maxLines = 1)
                        }
                        Ico(Icon.ChevronRight, tint = Tok.Dim)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
            Spacer(Modifier.height(20.dp))
            Txt("Printer not in the list?", Type.Subtitle.copy(fontSize = 15.sp))
            Spacer(Modifier.height(14.dp))
            Tips(
                listOf(
                    "Check it is switched on and shows as connected to Wi-Fi.",
                    "Guest networks often hide devices from each other. Use the main Wi-Fi.",
                    "Still missing? Type its address below.",
                ),
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp, top = 12.dp)) {
            Txt("Printer's IP address", Type.Subtitle.copy(fontSize = 15.sp))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    state = ipState,
                    label = "Printer's IP address",
                    placeholder = "192.168.0.",
                    error = problem != null,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                    transform = TrimTo(15),
                    modifier = Modifier.weight(1f),
                )
                PillButton(if (asking) "Asking…" else "Connect", connect, primary = true, enabled = address != null && !asking, height = 52.dp)
            }
            Spacer(Modifier.height(6.dp))
            Txt(problem ?: "Its settings page or your router's device list shows it", Type.Small.copy(color = if (problem != null) Tok.Fault else Tok.Dim))
        }
    }
}

@Composable
private fun PrinterMain(printer: PrinterController, onBack: () -> Unit) {
    val ui by printer.ui.collectAsState()
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    val status = ui.printer
    val problems = if (ui.conn == PrinterConn.Online && status != null) PrinterChoices.problems(status) else emptyList()
    val lamp = printerLamp(ui.conn, status?.state, problems.isNotEmpty())
    val findAgain: () -> Unit = {
        searching = true
        notFound = false
        scope.launch {
            notFound = !printer.findAgain()
            searching = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            AcHeader("Printer", PrinterChoices.status(ui), lamp, onBack) {
                HeaderButton(Icon.More, "More options") { menuOpen = true }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(8.dp))
                if (ui.conn == PrinterConn.Unreachable) {
                    ProblemCard(
                        "Can't reach the printer",
                        if (notFound) {
                            "It didn't answer a search of the Wi-Fi either. Check it's switched on, and that Local Network is on for this app in Settings."
                        } else {
                            "It may be switched off or asleep, or your router gave it a new address. Last seen at ${ui.host}."
                        },
                    ) {
                        PillButton("Try again", printer::retry, Modifier.weight(1f), icon = Icon.Refresh)
                        PillButton(if (searching) "Searching…" else "Find it again", findAgain, Modifier.weight(1f), enabled = !searching, icon = Icon.Search)
                    }
                    Spacer(Modifier.height(20.dp))
                }
                if (status == null && ui.conn != PrinterConn.Unreachable) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Spinner()
                        Spacer(Modifier.width(10.dp))
                        Txt("Connecting to the printer…", Type.Body)
                    }
                } else if (status != null) {
                    problems.forEach { problem ->
                        ProblemCard(problem, "The printer reported this. Check it before printing.") {}
                        Spacer(Modifier.height(12.dp))
                    }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(18.dp)) {
                        Txt(status.model ?: status.name, Type.Title, maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Txt("${status.name} · ${ui.host}", Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim), maxLines = 1)
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Ico(Icon.Droplet, tint = Tok.Dim, size = 18.dp)
                            Spacer(Modifier.width(10.dp))
                            Txt("This printer doesn't report ink levels. Check the tanks on the printer.", Type.Small)
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    QueueSection(ui.jobs, ui.cancelling, ui.conn == PrinterConn.Online, printer)
                }
            }
        }
        if (menuOpen) {
            Menu(
                onDismiss = { menuOpen = false },
                items = listOf("Find it again" to findAgain, "Forget this printer" to { forgetting = true }),
            )
        }
        if (forgetting) {
            Confirm(
                title = "Forget the printer?",
                body = "The app stops watching this printer. Nothing on the printer changes.",
                action = "Forget",
                onConfirm = {
                    forgetting = false
                    printer.forget()
                },
                onDismiss = { forgetting = false },
            )
        }
    }
}

private fun printerLamp(conn: PrinterConn, state: PrinterState?, problem: Boolean): Lamp = when {
    conn == PrinterConn.Unreachable -> Lamp.Fault
    conn == PrinterConn.Connecting -> Lamp.Busy
    conn == PrinterConn.Idle -> Lamp.Idle
    problem || state == PrinterState.Stopped -> Lamp.Fault
    state == PrinterState.Printing -> Lamp.Busy
    else -> Lamp.Ok
}

@Composable
private fun QueueSection(jobs: List<PrintJob>, cancelling: Set<Int>, online: Boolean, printer: PrinterController) {
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt("Print queue", Type.Label, Modifier.weight(1f))
        Txt(if (jobs.isEmpty()) "Empty" else "${jobs.size} waiting", Type.Small.copy(fontSize = 14.sp))
    }
    if (jobs.isEmpty()) {
        Txt("Nothing is waiting to print.", Type.Body)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            jobs.forEach { job ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(job.name, Type.Subtitle, maxLines = 1)
                        Txt(if (job.id in cancelling) "Cancelling…" else PrinterChoices.jobState(job.state), Type.Small.copy(color = if (job.id in cancelling) Tok.Signal else Tok.Dim))
                    }
                    if (PrinterChoices.canCancel(job)) {
                        if (job.id in cancelling) {
                            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Spinner(size = 16.dp)
                            }
                        } else {
                            PillButton(
                                "Cancel",
                                onClick = {
                                    refused = false
                                    scope.launch { if (!printer.cancel(job.id)) refused = true }
                                },
                                enabled = online,
                                height = 40.dp,
                            )
                        }
                    }
                }
            }
        }
        if (refused) {
            Spacer(Modifier.height(10.dp))
            Txt("The printer wouldn't cancel that one. It may have just finished.", Type.Small.copy(color = Tok.Fault))
        }
    }
    Spacer(Modifier.height(24.dp))
}

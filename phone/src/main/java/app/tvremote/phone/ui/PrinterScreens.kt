package app.tvremote.phone.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import app.tvremote.lan.PrintJob
import app.tvremote.lan.PrinterChoices
import app.tvremote.lan.PrinterConn
import app.tvremote.lan.PrinterController
import app.tvremote.lan.PrinterInfo
import app.tvremote.lan.PrinterState
import app.tvremote.phone.R
import app.tvremote.phone.data.PrintInbox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The same screens as the iPhone's shared/.../PrinterScreens.kt, in this app's Material components. Keep them in step.

/** The printer: pick one until it is saved, then its status and print queue. */
@Composable
fun PrinterFlow(printer: PrinterController, inbox: PrintInbox, onBack: () -> Unit) {
    DisposableEffect(printer) {
        printer.setVisible(true)
        onDispose { printer.setVisible(false) }
    }
    val ui by printer.ui.collectAsState()
    val document by inbox.pending.collectAsState()
    val waiting = document
    // Back drops a file that is waiting to print; otherwise it leaves the printer.
    BackHandler { if (waiting != null) inbox.clear() else onBack() }
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        when {
            // A file is waiting: choose a printer first if there isn't one yet, then print it.
            ui.host == null -> PrinterFindScreen(printer, waiting?.name, onBack = { inbox.clear(); onBack() })
            waiting != null -> PrintScreen(waiting, printer, onBack = inbox::clear, onSent = inbox::clear)
            else -> PrinterMain(printer, onBack)
        }
    }
}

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
    var ip by remember { mutableStateOf("") }
    val address = ip.takeIf { looksLikeIpv4(it) }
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
            Text(
                if (printing != null) "Choose your printer to print “$printing”." else "Works with Wi-Fi printers on this network. Nothing is installed on the printer.",
                style = MaterialTheme.typography.bodyLarge,
                color = Tok.Dim,
            )
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (searching) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = Tok.Signal, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    when {
                        found.isNotEmpty() -> "${found.size} found on your Wi-Fi"
                        searching -> "Searching your Wi-Fi…"
                        else -> "Nothing found yet"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Tok.Dim,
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
                        Box(Modifier.size(52.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, pressed = false, radius = null), contentAlignment = Alignment.Center) {
                            Ico(R.drawable.ic_printer)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(info.model ?: info.name, style = MaterialTheme.typography.titleMedium, color = Tok.Bone, maxLines = 1)
                            Text("${info.host} · tap to connect", fontFamily = Mono, fontSize = 13.sp, color = Tok.Dim, maxLines = 1)
                        }
                        Ico(R.drawable.ic_chevron_right, tint = Tok.Dim)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
            Spacer(Modifier.height(20.dp))
            Text("Printer not in the list?", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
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
            Text("Printer's IP address", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    value = ip,
                    onChange = { ip = it.filterNot(Char::isWhitespace).take(15) },
                    label = "Printer's IP address",
                    placeholder = "192.168.0.",
                    error = problem != null,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    modifier = Modifier.weight(1f),
                )
                PillButton("Connect", connect, primary = true, enabled = address != null, busy = asking, height = 52.dp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                problem ?: "Its settings page or your router's device list shows it",
                style = MaterialTheme.typography.bodySmall,
                color = if (problem != null) Tok.Fault else Tok.Dim,
            )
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
    val lamp = when {
        ui.conn == PrinterConn.Unreachable -> Lamp.Fault
        ui.conn == PrinterConn.Connecting -> Lamp.Busy
        ui.conn == PrinterConn.Idle -> Lamp.Idle
        problems.isNotEmpty() || status?.state == PrinterState.Stopped -> Lamp.Fault
        status?.state == PrinterState.Printing -> Lamp.Busy
        else -> Lamp.Ok
    }
    val findAgain: () -> Unit = {
        searching = true
        notFound = false
        scope.launch {
            notFound = !printer.findAgain()
            searching = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        AcHeader("Printer", PrinterChoices.status(ui), lamp, onBack) {
            Box {
                HeaderButton(R.drawable.ic_ellipsis_vertical, "More options") { menuOpen = true }
                PanelMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    items = listOf(
                        MenuItem("Find it again", icon = R.drawable.ic_search, onClick = findAgain),
                        MenuItem("Forget this printer", danger = true, icon = R.drawable.ic_trash_2, divider = true) { forgetting = true },
                    ),
                )
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            if (ui.conn == PrinterConn.Unreachable) {
                ProblemCard(
                    "Can't reach the printer",
                    if (notFound) {
                        "It didn't answer a search of the Wi-Fi either. Check it's switched on and on the same Wi-Fi as this phone."
                    } else {
                        "It may be switched off or asleep, or your router gave it a new address. Last seen at ${ui.host}."
                    },
                ) {
                    PillButton("Try again", printer::retry, Modifier.weight(1f), icon = R.drawable.ic_refresh_cw, height = 48.dp)
                    PillButton("Find it again", findAgain, Modifier.weight(1f), busy = searching, icon = R.drawable.ic_search, height = 48.dp)
                }
                Spacer(Modifier.height(20.dp))
            }
            if (status == null && ui.conn != PrinterConn.Unreachable) {
                Row(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Tok.Signal, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Connecting to the printer…", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
                }
            } else if (status != null) {
                problems.forEach { problem ->
                    ProblemCard(problem, "The printer reported this. Check it before printing.") {}
                    Spacer(Modifier.height(12.dp))
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(18.dp)) {
                    Text(status.model ?: status.name, style = MaterialTheme.typography.titleLarge, color = Tok.Bone, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    Text("${status.name} · ${ui.host}", fontFamily = Mono, fontSize = 13.sp, color = Tok.Dim, maxLines = 1)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Ico(R.drawable.ic_droplet, tint = Tok.Dim, size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("This printer doesn't report ink levels. Check the tanks on the printer.", style = MaterialTheme.typography.bodySmall, color = Tok.Dim)
                    }
                }
                Spacer(Modifier.height(26.dp))
                QueueSection(ui.jobs, ui.cancelling, ui.conn == PrinterConn.Online, printer)
            }
        }
    }

    if (forgetting) {
        AlertDialog(
            onDismissRequest = { forgetting = false },
            containerColor = Tok.Panel,
            title = { Text("Forget the printer?", style = MaterialTheme.typography.headlineSmall, color = Tok.Bone) },
            text = { Text("The app stops watching this printer. Nothing on the printer changes.", style = MaterialTheme.typography.bodyMedium, color = Tok.Dim) },
            confirmButton = { PillButton("Forget", { forgetting = false; printer.forget() }, primary = true, height = 48.dp) },
            dismissButton = { TextAction("Cancel", { forgetting = false }) },
        )
    }
}

@Composable
private fun QueueSection(jobs: List<PrintJob>, cancelling: Set<Int>, online: Boolean, printer: PrinterController) {
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Print queue", style = MaterialTheme.typography.titleSmall, color = Tok.Bone, modifier = Modifier.weight(1f))
        Text(if (jobs.isEmpty()) "Empty" else "${jobs.size} waiting", style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
    }
    if (jobs.isEmpty()) {
        Text("Nothing is waiting to print.", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            jobs.forEach { job ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel)
                        .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(job.name, style = MaterialTheme.typography.titleMedium, color = Tok.Bone, maxLines = 1)
                        Text(
                            if (job.id in cancelling) "Cancelling…" else PrinterChoices.jobState(job.state),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (job.id in cancelling) Tok.Signal else Tok.Dim,
                        )
                    }
                    if (job.id in cancelling) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp).size(16.dp), color = Tok.Signal, strokeWidth = 2.dp)
                    } else if (PrinterChoices.canCancel(job)) {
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
        if (refused) {
            Spacer(Modifier.height(10.dp))
            Text("The printer wouldn't cancel that one. It may have just finished.", style = MaterialTheme.typography.bodySmall, color = Tok.Fault)
        }
    }
    Spacer(Modifier.height(24.dp))
}

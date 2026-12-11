package app.tvremote.phone.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.lan.AcChoices
import app.tvremote.lan.AcController
import app.tvremote.lan.AcInfo
import app.tvremote.lan.AcState
import app.tvremote.lan.AcStatus
import app.tvremote.lan.SetupResult
import app.tvremote.phone.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The same screens as the iPhone's shared/.../AcScreens.kt, in this app's Material components. Keep them in step.

/** The air conditioner: setup (find it, paste its key) until one is saved, then its controls. */
@Composable
fun AcFlow(ac: AcController, onBack: () -> Unit) {
    DisposableEffect(ac) {
        ac.setVisible(true)
        onDispose { ac.setVisible(false) }
    }
    val ui by ac.ui.collectAsState()
    var pasting by remember { mutableStateOf<AcInfo?>(null) }
    val target = pasting
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        when {
            target != null -> {
                BackHandler { pasting = null }
                AcKeyScreen(ac, target, onBack = { pasting = null }, onSaved = { pasting = null })
            }
            ui.host == null -> {
                BackHandler(onBack = onBack)
                AcFindScreen(ac, onBack = onBack, onPick = { pasting = it })
            }
            else -> {
                BackHandler(onBack = onBack)
                AcControls(ac, onBack = onBack, onNewKey = { pasting = ac.savedAc() })
            }
        }
    }
}

@Composable
internal fun AcHeader(title: String, status: String, lamp: Lamp?, onBack: () -> Unit, menu: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderButton(R.drawable.ic_arrow_left, "Back", onBack)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp).semantics(mergeDescendants = true) {}) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Tok.Bone, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(lamp?.color ?: Tok.Seam, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = Tok.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        menu?.invoke()
    }
}

@Composable
private fun AcFindScreen(ac: AcController, onBack: () -> Unit, onPick: (AcInfo) -> Unit) {
    var found by remember { mutableStateOf<List<AcInfo>>(emptyList()) }
    LaunchedEffect(ac) {
        while (true) {
            found = runCatching { ac.scan() }.getOrDefault(found)
            delay(3_000)
        }
    }
    val scope = rememberCoroutineScope()
    var ip by remember { mutableStateOf("") }
    val address = ip.takeIf { looksLikeIpv4(it) }
    var asking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val connect = {
        if (address != null && !asking) {
            asking = true
            problem = null
            scope.launch {
                val answer = runCatching { ac.scan(address) }.getOrDefault(emptyList()).firstOrNull()
                asking = false
                if (answer != null) onPick(answer) else problem = "No AC answered at $address."
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        AcHeader("Add the air conditioner", "Not set up yet", null, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("Works with Midea ACs you control in the MSmartHome app. The AC must be on this Wi-Fi.", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Tok.Signal, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (found.isEmpty()) "Searching your Wi-Fi…" else "Searching your Wi-Fi · ${found.size} found",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Tok.Dim,
                )
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                found.forEach { info ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel)
                            .clickable(role = Role.Button) { onPick(info) }
                            .clearAndSetSemantics { contentDescription = "Air conditioner at ${info.host}" }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(52.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, pressed = false, radius = null), contentAlignment = Alignment.Center) {
                            Ico(R.drawable.ic_air_vent)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Air conditioner", style = MaterialTheme.typography.titleMedium, color = Tok.Bone, maxLines = 1)
                            Text("${info.host} · tap to connect", fontFamily = Mono, fontSize = 13.sp, color = Tok.Dim, maxLines = 1)
                        }
                        Ico(R.drawable.ic_chevron_right, tint = Tok.Dim)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
            Spacer(Modifier.height(20.dp))
            Text("AC not in the list?", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Spacer(Modifier.height(14.dp))
            Tips(
                listOf(
                    "Check it still works in the MSmartHome app. If it doesn't, fix that first.",
                    "Guest networks often hide devices from each other. Use the main Wi-Fi.",
                    "Still missing? Type its address below.",
                ),
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp, top = 12.dp)) {
            Text("AC's IP address", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    value = ip,
                    onChange = { ip = it.filterNot(Char::isWhitespace).take(15) },
                    label = "AC's IP address",
                    placeholder = "192.168.0.",
                    error = problem != null,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    modifier = Modifier.weight(1f),
                )
                PillButton("Connect", connect, primary = true, enabled = address != null, busy = asking, height = 52.dp)
            }
            Spacer(Modifier.height(6.dp))
            Text(problem ?: "Your router's device list shows it", style = MaterialTheme.typography.bodySmall, color = if (problem != null) Tok.Fault else Tok.Dim)
        }
    }
}

@Composable
private fun AcKeyScreen(ac: AcController, info: AcInfo, onBack: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    val tokenProblem = AcChoices.credentialProblem(token, AcController.TOKEN_BYTES)
    val keyProblem = AcChoices.credentialProblem(key, AcController.KEY_BYTES)
    val ready = token.isNotEmpty() && key.isNotEmpty() && tokenProblem == null && keyProblem == null
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().imePadding()) {
        AcHeader("Air conditioner", "Needs its key", null, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(4.dp))
            Text(
                "This AC locks Wi-Fi control with a key. Get it once from a computer, then paste it here. It stays on this phone.",
                style = MaterialTheme.typography.bodyLarge,
                color = Tok.Dim,
            )
            Spacer(Modifier.height(18.dp))
            Tips(
                listOf(
                    "Add the AC in Midea's MSmartHome app, signed in with an email and password.",
                    "On a computer, get its token and key with a free tool such as midea-local, using that login.",
                    "Paste the token and key into the boxes below.",
                ),
            )
            Text("AC id ${info.id} · ${info.host}", fontFamily = Mono, fontSize = 13.sp, color = Tok.Dim)
            Spacer(Modifier.height(22.dp))
            Text("Token", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Spacer(Modifier.height(8.dp))
            Field(token, { token = it.filterNot(Char::isWhitespace).take(200) }, "Token", "128 characters", tokenProblem != null, SECRET_KEYBOARD)
            Spacer(Modifier.height(6.dp))
            Text(tokenProblem ?: "128 characters", style = MaterialTheme.typography.bodySmall, color = if (tokenProblem != null) Tok.Fault else Tok.Dim)
            Spacer(Modifier.height(18.dp))
            Text("Key", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Spacer(Modifier.height(8.dp))
            Field(key, { key = it.filterNot(Char::isWhitespace).take(100) }, "Key", "64 characters", keyProblem != null, SECRET_KEYBOARD)
            Spacer(Modifier.height(6.dp))
            Text(keyProblem ?: "64 characters", style = MaterialTheme.typography.bodySmall, color = if (keyProblem != null) Tok.Fault else Tok.Dim)
            failure?.let {
                Spacer(Modifier.height(18.dp))
                ProblemCard(if (it == KEY_REFUSED) "The AC refused this key" else "Can't reach the AC", it) {}
            }
            Spacer(Modifier.height(20.dp))
        }
        PillButton(
            "Connect",
            onClick = {
                busy = true
                failure = null
                scope.launch {
                    when (ac.connect(info, token, key)) {
                        SetupResult.Saved -> onSaved()
                        SetupResult.KeyRejected -> failure = KEY_REFUSED
                        SetupResult.Unreachable -> failure = "Nothing answered at ${info.host}. Check the AC is on, then try again."
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            primary = true,
            enabled = ready,
            busy = busy,
        )
    }
}

private const val KEY_REFUSED = "Check you copied the token and key for this AC, from the same run of the tool."

/** No suggestions or autocorrect for pasted credentials. */
private val SECRET_KEYBOARD = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)

@Composable
private fun AcControls(ac: AcController, onBack: () -> Unit, onNewKey: () -> Unit) {
    val ui by ac.ui.collectAsState()
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    val online = ui.status == AcStatus.Online
    val state = ui.state
    val lamp = when (ui.status) {
        AcStatus.Online -> Lamp.Ok
        AcStatus.Connecting, AcStatus.Idle -> Lamp.Busy
        else -> Lamp.Fault
    }
    val findAgain: () -> Unit = {
        searching = true
        notFound = false
        scope.launch {
            notFound = !ac.findAgain()
            searching = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        AcHeader("Air conditioner", AcChoices.status(ui), lamp, onBack) {
            Box {
                HeaderButton(R.drawable.ic_ellipsis_vertical, "More options") { menuOpen = true }
                PanelMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    items = listOf(
                        MenuItem("Find it again", icon = R.drawable.ic_search, onClick = findAgain),
                        MenuItem("Paste a new key", icon = R.drawable.ic_lock, onClick = onNewKey),
                        MenuItem("Forget this AC", danger = true, icon = R.drawable.ic_trash_2, divider = true) { forgetting = true },
                    ),
                )
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            when (ui.status) {
                AcStatus.Unreachable -> {
                    ProblemCard(
                        "Can't reach the AC",
                        if (notFound) {
                            "It didn't answer a search of the Wi-Fi either. Check it's switched on and on the same Wi-Fi as this phone."
                        } else {
                            "It may be switched off at the wall, or your router gave it a new address. Last seen at ${ui.host}."
                        },
                    ) {
                        PillButton("Try again", ac::retry, Modifier.weight(1f), icon = R.drawable.ic_refresh_cw, height = 48.dp)
                        PillButton("Find it again", findAgain, Modifier.weight(1f), busy = searching, icon = R.drawable.ic_search, height = 48.dp)
                    }
                    Spacer(Modifier.height(20.dp))
                }
                AcStatus.KeyRejected -> {
                    ProblemCard("The AC refused its key", "Its key may have changed, for example after it was set up again in the app. Paste a new one.") {
                        PillButton("Paste a new key", onNewKey, Modifier.weight(1f), primary = true, height = 48.dp)
                    }
                    Spacer(Modifier.height(20.dp))
                }
                else -> Unit
            }
            if (state == null && ui.status != AcStatus.Unreachable && ui.status != AcStatus.KeyRejected) {
                Row(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Tok.Signal, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Connecting to the AC…", style = MaterialTheme.typography.bodyLarge, color = Tok.Dim)
                }
            } else {
                Controls(state, online, { ac.toggleDisplay() }) { change -> ac.change(change) }
            }
        }
        if (state != null) {
            PillButton(
                if (state.power) "Turn off" else "Turn on",
                onClick = { ac.change { it.copy(power = !it.power) } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp, top = 8.dp),
                primary = true,
                enabled = online,
                icon = R.drawable.ic_power,
            )
        }
    }

    if (forgetting) {
        AlertDialog(
            onDismissRequest = { forgetting = false },
            containerColor = Tok.Panel,
            title = { Text("Forget the air conditioner?", style = MaterialTheme.typography.headlineSmall, color = Tok.Bone) },
            text = { Text("Its key is deleted from this phone. You'll need to paste it again to use the AC here.", style = MaterialTheme.typography.bodyMedium, color = Tok.Dim) },
            confirmButton = { PillButton("Forget", { forgetting = false; ac.forget() }, primary = true, height = 48.dp) },
            dismissButton = { TextAction("Cancel", { forgetting = false }) },
        )
    }
}

@Composable
private fun Controls(state: AcState?, online: Boolean, toggleDisplay: () -> Unit, change: ((AcState) -> AcState) -> Unit) {
    Column(Modifier.alpha(if (online) 1f else 0.4f)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(vertical = 20.dp, horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Set to", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Tok.Dim)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val target = state?.target
                val usesTarget = state == null || AcChoices.usesTarget(state.mode)
                RoundKey(R.drawable.ic_minus, "Lower temperature", online && usesTarget && target != null && target > AcChoices.MIN_TARGET) {
                    change { it.copy(target = AcChoices.step(it.target, -1)) }
                }
                Box(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = target?.let { "Set to ${AcChoices.degrees(it)} degrees" } ?: "Set temperature unknown"
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            target?.let { AcChoices.degrees(it) } ?: "–",
                            style = TextStyle(fontSize = 84.sp, fontWeight = FontWeight.Bold, letterSpacing = (-3).sp),
                            color = Tok.Bone,
                        )
                        Text("°", fontSize = 30.sp, color = Tok.Dim, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                RoundKey(R.drawable.ic_plus, "Raise temperature", online && usesTarget && target != null && target < AcChoices.MAX_TARGET) {
                    change { it.copy(target = AcChoices.step(it.target, 1)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(R.drawable.ic_thermometer, tint = Tok.Dim, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                val indoor = state?.indoor
                if (indoor != null) {
                    Text("Room is ", style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
                    Text("${AcChoices.degrees(indoor)}°", fontFamily = Mono, fontSize = 15.sp, color = Tok.Dim)
                } else {
                    Text("Room temperature unknown", style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
                }
            }
            if (state != null && !AcChoices.usesTarget(state.mode)) {
                Spacer(Modifier.height(8.dp))
                Text("This mode doesn't use a set temperature", style = MaterialTheme.typography.bodySmall, color = Tok.Dim)
            }
        }
        Spacer(Modifier.height(22.dp))
        val modeAt = state?.let { AcChoices.modeIndex(it.mode) } ?: -1
        OptionRow("Mode", AcChoices.modes.getOrNull(modeAt)?.first) {
            Segmented(
                AcChoices.modes.map { it.first },
                modeAt,
                { i -> if (online) change { it.copy(mode = AcChoices.modes[i].second) } },
                icons = listOf(R.drawable.ic_refresh_cw, R.drawable.ic_snowflake, R.drawable.ic_droplet, R.drawable.ic_sun, R.drawable.ic_wind),
                height = 52.dp,
            )
        }
        val fanAt = state?.let { AcChoices.fanIndex(it.fan) } ?: -1
        OptionRow("Fan speed", AcChoices.fans.getOrNull(fanAt)?.first) {
            Segmented(AcChoices.fans.map { it.first }, fanAt, { i -> if (online) change { it.copy(fan = AcChoices.fans[i].second) } }, height = 52.dp)
        }
        val swingAt = state?.let { AcChoices.swingIndex(it.swing) } ?: -1
        OptionRow("Swing", AcChoices.swings.getOrNull(swingAt)?.first) {
            Segmented(AcChoices.swings.map { it.first }, swingAt, { i -> if (online) change { it.copy(swing = AcChoices.swings[i].second) } }, height = 52.dp)
        }
        if (state != null) {
            OptionRow("Features", null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureToggle("Eco", state.eco, online && AcChoices.ecoAvailable(state.mode), Modifier.weight(1f)) { change { it.copy(eco = !it.eco) } }
                    FeatureToggle("Turbo", state.turbo, online && AcChoices.turboAvailable(state.mode), Modifier.weight(1f)) { change { it.copy(turbo = !it.turbo) } }
                    FeatureToggle("Sleep", state.sleep, online, Modifier.weight(1f)) { change { it.copy(sleep = !it.sleep) } }
                }
            }
            DisplayLightRow(state.displayOn, online, toggleDisplay)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
internal fun OptionRow(label: String, value: String?, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = Tok.Bone, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
    }
    content()
    Spacer(Modifier.height(20.dp))
}

/** An on/off switch for one AC feature; dimmed and inactive when the current mode doesn't offer it. */
@Composable
private fun FeatureToggle(label: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.Key)
    Box(
        modifier.height(52.dp).alpha(if (enabled) 1f else 0.4f).clip(shape)
            .background(if (on) Tok.Bone else Tok.Ground)
            .border(1.dp, if (on) Tok.Bone else Tok.Seam, shape)
            .clickable(enabled = enabled, role = Role.Switch, onClick = onClick)
            .semantics { contentDescription = "$label, ${if (on) "on" else "off"}" },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Tok.Ground else Tok.Dim) }
}

/** The AC's display light as a full-width switch row. */
@Composable
private fun DisplayLightRow(on: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(Radius.Medium)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).alpha(if (enabled) 1f else 0.45f).clip(shape)
            .background(Tok.Panel)
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Display light, ${if (on) "on" else "off"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Display light", style = MaterialTheme.typography.titleSmall, color = Tok.Bone)
            Text("The lit panel on the front of the AC", style = MaterialTheme.typography.bodySmall, color = Tok.Dim)
        }
        Spacer(Modifier.width(16.dp))
        Box(
            Modifier.size(width = 56.dp, height = 32.dp).clip(CircleShape)
                .background(if (on) Tok.Bone else Color.Transparent)
                .border(2.dp, if (on) Tok.Bone else Tok.Seam, CircleShape)
                .padding(horizontal = 3.dp),
        ) {
            Box(
                Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).size(22.dp)
                    .background(if (on) Tok.Ground else Tok.Dim, CircleShape),
            )
        }
    }
}

@Composable
private fun RoundKey(@DrawableRes icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(64.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, pressed = false, radius = null).clip(RoundedCornerShape(30))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (enabled) Tok.Bone else Tok.Dim, size = 26.dp) }
}

@Composable
internal fun Tips(tips: List<String>) {
    tips.forEachIndexed { i, tip ->
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(22.dp).border(1.dp, Tok.Seam, CircleShape), contentAlignment = Alignment.Center) {
                Text("${i + 1}", fontFamily = Mono, fontSize = 12.sp, color = Tok.Bone)
            }
            Spacer(Modifier.width(12.dp))
            Text(tip, style = MaterialTheme.typography.bodyMedium, color = Tok.Dim)
        }
    }
}

@Composable
internal fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    placeholder: String,
    error: Boolean,
    keyboard: KeyboardOptions,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(fontFamily = Mono, fontSize = 16.sp, color = Tok.Bone),
        cursorBrush = SolidColor(Tok.Signal),
        keyboardOptions = keyboard,
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .border(if (focused) 2.dp else 1.dp, if (error) Tok.Fault else if (focused) Tok.Signal else Tok.Seam, RoundedCornerShape(Radius.Medium))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, fontFamily = Mono, fontSize = 16.sp, color = Tok.Dim)
                inner()
            }
        },
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
    )
}

internal fun looksLikeIpv4(s: String): Boolean {
    val parts = s.split('.')
    return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }
}

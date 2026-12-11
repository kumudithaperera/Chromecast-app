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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.parseIpv4
import app.tvremote.lan.AcChoices
import app.tvremote.lan.AcController
import app.tvremote.lan.AcInfo
import app.tvremote.lan.AcState
import app.tvremote.lan.AcStatus
import app.tvremote.lan.SetupResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The air conditioner: setup (find it, paste its key) until one is saved, then its controls. */
@Composable
internal fun AcFlow(ac: AcController, onBack: () -> Unit) {
    DisposableEffect(ac) {
        ac.setVisible(true)
        onDispose { ac.setVisible(false) }
    }
    val ui by ac.ui.collectAsState()
    // The AC whose key is being pasted: a newly found one, or the saved one after it refused its key.
    var pasting by remember { mutableStateOf<AcInfo?>(null) }
    val target = pasting
    when {
        target != null -> AcKeyScreen(ac, target, onBack = { pasting = null }, onSaved = { pasting = null })
        ui.host == null -> AcFindScreen(ac, onBack = onBack, onPick = { pasting = it })
        else -> AcControls(ac, onBack = onBack, onNewKey = { pasting = ac.savedAc() })
    }
}

@Composable
internal fun AcHeader(title: String, status: String, lamp: Lamp?, onBack: () -> Unit, menu: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderButton(Icon.ArrowLeft, "Back", onBack)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp).semantics(mergeDescendants = true) {}) {
            Txt(title, Type.Title, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(lamp?.color ?: Tok.Seam, CircleShape))
                Spacer(Modifier.width(7.dp))
                Txt(status, Type.Small, maxLines = 1)
            }
        }
        menu?.invoke()
    }
}

/** "Add the air conditioner": ACs answering on the Wi-Fi, tips, and a typed address. */
@Composable
private fun AcFindScreen(ac: AcController, onBack: () -> Unit, onPick: (AcInfo) -> Unit) {
    var found by remember { mutableStateOf<List<AcInfo>>(emptyList()) }
    // Search again every few seconds while this screen shows.
    LaunchedEffect(ac) {
        while (true) {
            found = runCatching { ac.scan() }.getOrDefault(found)
            delay(3_000)
        }
    }
    val scope = rememberCoroutineScope()
    val ipState = rememberTextFieldState("")
    val address = parseIpv4(ipState.text.toString())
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
            Txt("Works with Midea ACs you control in the MSmartHome app. The AC must be on this Wi-Fi.", Type.Body)
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spinner(size = 14.dp)
                Spacer(Modifier.width(10.dp))
                Txt(if (found.isEmpty()) "Searching your Wi-Fi…" else "Searching your Wi-Fi · ${found.size} found", Type.Small.copy(fontWeight = FontWeight.SemiBold))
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
                        Box(Modifier.size(52.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false), contentAlignment = Alignment.Center) { Ico(Icon.AirVent) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Txt("Air conditioner", Type.Subtitle, maxLines = 1)
                            Txt("${info.host} · tap to connect", Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim), maxLines = 1)
                        }
                        Ico(Icon.ChevronRight, tint = Tok.Dim)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
            Spacer(Modifier.height(20.dp))
            Txt("AC not in the list?", Type.Subtitle.copy(fontSize = 15.sp))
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
            Txt("AC's IP address", Type.Subtitle.copy(fontSize = 15.sp))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(
                    state = ipState,
                    label = "AC's IP address",
                    placeholder = "192.168.0.",
                    error = problem != null,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                    transform = TrimTo(15),
                    modifier = Modifier.weight(1f),
                )
                PillButton(if (asking) "Asking…" else "Connect", connect, primary = true, enabled = address != null && !asking, height = 52.dp)
            }
            Spacer(Modifier.height(6.dp))
            Txt(problem ?: "Your router's device list shows it", Type.Small.copy(color = if (problem != null) Tok.Fault else Tok.Dim))
        }
    }
}

/** "Paste its key": how to get the token and key, and the two fields. */
@Composable
private fun AcKeyScreen(ac: AcController, info: AcInfo, onBack: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    val tokenState = rememberTextFieldState("")
    val keyState = rememberTextFieldState("")
    val token = tokenState.text.toString().trim()
    val key = keyState.text.toString().trim()
    val tokenProblem = AcChoices.credentialProblem(token, AcController.TOKEN_BYTES)
    val keyProblem = AcChoices.credentialProblem(key, AcController.KEY_BYTES)
    val ready = token.isNotEmpty() && key.isNotEmpty() && tokenProblem == null && keyProblem == null
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().imePadding()) {
        AcHeader("Air conditioner", "Needs its key", null, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(4.dp))
            Txt("This AC locks Wi-Fi control with a key. Get it once from a computer, then paste it here. It stays on this phone.", Type.Body)
            Spacer(Modifier.height(18.dp))
            Tips(
                listOf(
                    "Add the AC in Midea's MSmartHome app, signed in with an email and password.",
                    "On a computer, get its token and key with a free tool such as midea-local, using that login.",
                    "Paste the token and key into the boxes below.",
                ),
            )
            Txt("AC id ${info.id} · ${info.host}", Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim))
            Spacer(Modifier.height(22.dp))
            Txt("Token", Type.Label)
            Spacer(Modifier.height(8.dp))
            Field(tokenState, "Token", "128 characters", tokenProblem != null, KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false), TrimTo(200))
            Spacer(Modifier.height(6.dp))
            Txt(tokenProblem ?: "128 characters", Type.Small.copy(color = if (tokenProblem != null) Tok.Fault else Tok.Dim))
            Spacer(Modifier.height(18.dp))
            Txt("Key", Type.Label)
            Spacer(Modifier.height(8.dp))
            Field(keyState, "Key", "64 characters", keyProblem != null, KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false), TrimTo(100))
            Spacer(Modifier.height(6.dp))
            Txt(keyProblem ?: "64 characters", Type.Small.copy(color = if (keyProblem != null) Tok.Fault else Tok.Dim))
            failure?.let {
                Spacer(Modifier.height(18.dp))
                ProblemCard(if (it == KEY_REFUSED) "The AC refused this key" else "Can't reach the AC", it) {}
            }
            Spacer(Modifier.height(20.dp))
        }
        PillButton(
            if (busy) "Connecting…" else "Connect",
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
            enabled = ready && !busy,
            height = 56.dp,
        )
    }
}

private const val KEY_REFUSED = "Check you copied the token and key for this AC, from the same run of the tool."

/** The AC's controls, or what's wrong when it can't be reached. */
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

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            AcHeader("Air conditioner", AcChoices.status(ui), lamp, onBack) {
                HeaderButton(Icon.More, "More options") { menuOpen = true }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(8.dp))
                when (ui.status) {
                    AcStatus.Unreachable -> {
                        ProblemCard(
                            "Can't reach the AC",
                            if (notFound) {
                                "It didn't answer a search of the Wi-Fi either. Check it's switched on, and that Local Network is on for this app in Settings."
                            } else {
                                "It may be switched off at the wall, or your router gave it a new address. Last seen at ${ui.host}."
                            },
                        ) {
                            PillButton("Try again", ac::retry, Modifier.weight(1f), icon = Icon.Refresh)
                            PillButton(if (searching) "Searching…" else "Find it again", findAgain, Modifier.weight(1f), enabled = !searching, icon = Icon.Search)
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    AcStatus.KeyRejected -> {
                        ProblemCard("The AC refused its key", "Its key may have changed, for example after it was set up again in the app. Paste a new one.") {
                            PillButton("Paste a new key", onNewKey, Modifier.weight(1f), primary = true)
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    else -> Unit
                }
                if (state == null && ui.status != AcStatus.Unreachable && ui.status != AcStatus.KeyRejected) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Spinner()
                        Spacer(Modifier.width(10.dp))
                        Txt("Connecting to the AC…", Type.Body)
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
                    icon = Icon.Power,
                    height = 56.dp,
                )
            }
        }
        if (menuOpen) {
            Menu(
                onDismiss = { menuOpen = false },
                items = listOf(
                    "Find it again" to findAgain,
                    "Paste a new key" to onNewKey,
                    "Forget this AC" to { forgetting = true },
                ),
            )
        }
        if (forgetting) {
            Confirm(
                title = "Forget the air conditioner?",
                body = "Its key is deleted from this phone. You'll need to paste it again to use the AC here.",
                action = "Forget",
                onConfirm = {
                    forgetting = false
                    ac.forget()
                },
                onDismiss = { forgetting = false },
            )
        }
    }
}

/** Set temperature, room temperature, mode, fan and swing. Dimmed and inactive while not [online]. */
@Composable
private fun Controls(state: AcState?, online: Boolean, toggleDisplay: () -> Unit, change: ((AcState) -> AcState) -> Unit) {
    Column(Modifier.alpha(if (online) 1f else 0.4f)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(vertical = 20.dp, horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Txt("Set to", Type.Small.copy(fontWeight = FontWeight.SemiBold))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val target = state?.target
                val usesTarget = state == null || AcChoices.usesTarget(state.mode)
                RoundKey(Icon.Minus, "Lower temperature", online && usesTarget && target != null && target > AcChoices.MIN_TARGET) {
                    change { it.copy(target = AcChoices.step(it.target, -1)) }
                }
                Box(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = target?.let { "Set to ${AcChoices.degrees(it)} degrees" } ?: "Set temperature unknown"
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Txt(target?.let { AcChoices.degrees(it) } ?: "–", TextStyle(color = Tok.Bone, fontSize = 84.sp, fontWeight = FontWeight.Bold, letterSpacing = (-3).sp))
                        Txt("°", TextStyle(color = Tok.Dim, fontSize = 30.sp), Modifier.padding(top = 10.dp))
                    }
                }
                RoundKey(Icon.Plus, "Raise temperature", online && usesTarget && target != null && target < AcChoices.MAX_TARGET) {
                    change { it.copy(target = AcChoices.step(it.target, 1)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(Icon.Thermometer, tint = Tok.Dim, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                val indoor = state?.indoor
                if (indoor != null) {
                    Txt("Room is ", Type.Body.copy(fontSize = 15.sp))
                    Txt("${AcChoices.degrees(indoor)}°", Type.Mono.copy(fontSize = 15.sp, color = Tok.Dim))
                } else {
                    Txt("Room temperature unknown", Type.Body.copy(fontSize = 15.sp))
                }
            }
            if (state != null && !AcChoices.usesTarget(state.mode)) {
                Spacer(Modifier.height(8.dp))
                Txt("This mode doesn't use a set temperature", Type.Small)
            }
        }
        Spacer(Modifier.height(22.dp))
        val modeAt = state?.let { AcChoices.modeIndex(it.mode) } ?: -1
        OptionRow("Mode", AcChoices.modes.getOrNull(modeAt)?.first) {
            Segmented(
                AcChoices.modes.map { it.first },
                modeAt,
                { i -> if (online) change { it.copy(mode = AcChoices.modes[i].second) } },
                icons = listOf(Icon.Refresh, Icon.Snowflake, Icon.Droplet, Icon.Sun, Icon.Wind),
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
        Txt(label, Type.Label, Modifier.weight(1f))
        if (value != null) Txt(value, Type.Small.copy(fontSize = 14.sp))
    }
    content()
    Spacer(Modifier.height(20.dp))
}

/** An on/off switch for one AC feature; dimmed and inactive when the current mode doesn't offer it. */
@Composable
private fun FeatureToggle(label: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(52.dp).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(Radius.Key))
            .background(if (on) Tok.Bone else Tok.Ground)
            .border(1.dp, if (on) Tok.Bone else Tok.Seam, RoundedCornerShape(Radius.Key))
            .clickable(enabled = enabled, role = Role.Switch, onClick = onClick)
            .semantics { contentDescription = "$label, ${if (on) "on" else "off"}" },
        contentAlignment = Alignment.Center,
    ) { Txt(label, Type.Label.copy(color = if (on) Tok.Ground else Tok.Dim)) }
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
            Txt("Display light", Type.Subtitle)
            Txt("The lit panel on the front of the AC", Type.Small)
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

/** A 64dp round key cap with an icon, for − and +. */
@Composable
private fun RoundKey(icon: Icon, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(64.dp).keyCap(Tok.Key, Tok.KeyLip, Tok.KeyHighlight, false).clip(RoundedCornerShape(30))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (enabled) Tok.Bone else Tok.Dim, size = 26.dp) }
}

/** Numbered help steps. */
@Composable
internal fun Tips(tips: List<String>) {
    tips.forEachIndexed { i, tip ->
        Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(22.dp).border(1.dp, Tok.Seam, CircleShape), contentAlignment = Alignment.Center) {
                Txt("${i + 1}", Type.Mono.copy(fontSize = 12.sp))
            }
            Spacer(Modifier.width(12.dp))
            Txt(tip, Type.Body.copy(fontSize = 15.sp))
        }
    }
}

/** A single-line monospace field with a hairline box: yellow when focused, fault red on [error]. */
@Composable
internal fun Field(
    state: androidx.compose.foundation.text.input.TextFieldState,
    label: String,
    placeholder: String,
    error: Boolean,
    keyboard: KeyboardOptions,
    transform: InputTransformation,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        state = state,
        inputTransformation = transform,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = Type.Mono,
        cursorBrush = SolidColor(Tok.Signal),
        keyboardOptions = keyboard,
        decorator = TextFieldDecorator { inner ->
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .border(
                        if (focused) 2.dp else 1.dp,
                        when {
                            error -> Tok.Fault
                            focused -> Tok.Signal
                            else -> Tok.Seam
                        },
                        RoundedCornerShape(Radius.Medium),
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (state.text.isEmpty()) Txt(placeholder, Type.Mono.copy(color = Tok.Dim))
                inner()
            }
        },
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
    )
}

/** No spaces or line breaks, at most [max] characters. */
internal class TrimTo(private val max: Int) : InputTransformation {
    override fun androidx.compose.foundation.text.input.TextFieldBuffer.transformInput() {
        val text = asCharSequence().toString()
        val trimmed = text.filterNot { it.isWhitespace() }.take(max)
        if (trimmed != text) replace(0, length, trimmed)
    }
}

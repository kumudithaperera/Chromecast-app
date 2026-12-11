package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.KeyValueStore
import app.tvremote.atv.browser.BrowserLink
import app.tvremote.atv.browser.LinkState
import app.tvremote.atv.browser.addressCommand
import app.tvremote.atv.browser.typingCommands
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.KeyName
import app.tvremote.protocol.NavAction
import app.tvremote.protocol.TabAction
import app.tvremote.protocol.ZoomAction
import kotlinx.coroutines.delay

private val PIN_KEYS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf(" ", "0", " "),
)

/** The link the TV browser app's start page opens through the remote. */
internal const val BROWSER_APP_LINK = "tvbrowser://home"

private const val SPEED_KEY = "browser_pointer_speed"

/**
 * The Browser tab: drives the pointer in the TV Browser app. Connects while it is showing and
 * closes the link when it goes away.
 *
 * [remoteConnected]: the remote link is up, so the phone can start the browser on the TV ([onOpenOnTv]).
 */
@Composable
internal fun BrowserScreen(
    tvName: String,
    host: String,
    link: BrowserLink,
    prefs: KeyValueStore,
    remoteConnected: Boolean,
    onOpenOnTv: () -> Unit,
    onBack: () -> Unit,
) {
    val state by link.state.collectAsState()
    val launching by link.launching.collectAsState()

    DisposableEffect(host) {
        link.connect(host)
        onDispose { link.close() }
    }

    Column(Modifier.fillMaxSize()) {
        when (val s = state) {
            is LinkState.NeedPin -> CodeEntry(
                title = "Connect to the\nTV browser",
                subtitle = "Type the pairing code shown at the top right of the TV browser.",
                rows = PIN_KEYS,
                actionLabel = "Connect",
                onSubmit = { link.submitPin(host, it) },
                onCancel = onBack,
                error = when {
                    s.identityChanged ->
                        "This TV's security identity changed, so the phone has to pair again. That's normal if the TV app " +
                            "was reinstalled. The code check below stops anything else on the network from pairing in its place."
                    s.wrong -> "That code didn't match. The TV now shows a new code; type that one."
                    else -> null
                },
                // Shorter keys: this keypad shares the screen with the tab bar.
                keyHeight = 54.dp,
            )
            is LinkState.Ready -> Controls(link, prefs, tvName)
            else -> {
                val (status, lamp) = when (s) {
                    LinkState.Connecting, LinkState.Idle -> "Connecting to $tvName…" to Lamp.Busy
                    else -> "Not connected" to Lamp.Fault
                }
                Header("Browser on TV", status, lamp)
                Column(Modifier.padding(20.dp)) {
                    when (s) {
                        is LinkState.Locked -> ProblemCard("Too many wrong codes", "The TV is locked for about ${s.seconds} seconds.") {
                            PillButton("Try again", { link.connect(host) }, Modifier.weight(1f), primary = true)
                        }
                        is LinkState.Failed -> {
                            ProblemCard("Can't reach the TV browser", s.message) {
                                PillButton("Try again", { link.connect(host) }, Modifier.weight(1f), icon = Icon.Refresh)
                            }
                            Spacer(Modifier.height(16.dp))
                            PillButton(
                                if (launching) "Starting the browser…" else "Open the browser on the TV",
                                onOpenOnTv,
                                Modifier.fillMaxWidth(),
                                primary = true,
                                enabled = remoteConnected && !launching,
                                icon = Icon.Tv,
                            )
                            if (launching) {
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Spinner(size = 14.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Txt("Waiting for the TV browser to answer…", Type.Small)
                                }
                            }
                            if (!remoteConnected) {
                                Spacer(Modifier.height(8.dp))
                                Txt(
                                    "The remote isn't connected to the TV, so the phone can't start the browser there. " +
                                        "Open TV Browser on the TV yourself, or connect on the Remote tab.",
                                    Type.Small,
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun Controls(link: BrowserLink, prefs: KeyValueStore, tvName: String) {
    val page by link.browser.collectAsState()
    val video by link.video.collectAsState()
    val fullscreen = video?.fullscreen == true
    // Two pages, Trackpad and Video, side by side: tap a segment or swipe across. The Video page exists
    // while the TV reports a video, and opens by itself when that video goes full screen.
    val pager = rememberPagerState(pageCount = { if (video != null) 2 else 1 })
    val scope = rememberCoroutineScope()
    LaunchedEffect(fullscreen) { if (fullscreen && pager.currentPage != VIDEO_PAGE) pager.animateScrollToPage(VIDEO_PAGE) }
    var speed by remember { mutableFloatStateOf(prefs.get(SPEED_KEY)?.toFloatOrNull()?.coerceIn(0.5f, 2f) ?: 1f) }
    var menuOpen by remember { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    var keyboard by remember { mutableStateOf(false) }
    val send: (Command) -> Unit = link::send
    val focusManager = LocalFocusManager.current
    val softKeyboard = LocalSoftwareKeyboardController.current
    fun hideKeyboard() {
        focusManager.clearFocus()
        softKeyboard?.hide()
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Header("Browser on TV", if (fullscreen) "Playing full screen on $tvName" else "Cursor active on $tvName", Lamp.Ok) {
                // Open tabs at a glance; tapping goes to the next one.
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(Radius.Medium))
                        .semantics { contentDescription = "Next tab (${page.tabIndex + 1} of ${page.tabCount})" }
                        .clickable(role = Role.Button) { send(Command.Tab(TabAction.NEXT)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.heightIn(min = 32.dp).widthIn(min = 32.dp).border(1.5.dp, Tok.Bone, RoundedCornerShape(9.dp)).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) { Txt("${page.tabCount}", Type.Mono.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium)) }
                }
                HeaderButton(Icon.More, "More options") { menuOpen = true }
            }
            val current = video
            if (current != null) {
                Segmented(
                    options = listOf("Trackpad", if (current.playing) "Video · playing" else "Video"),
                    selected = pager.currentPage,
                    onSelect = { scope.launch { pager.animateScrollToPage(it) } },
                    icons = listOf(Icon.MousePointer, Icon.Clapperboard),
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
                )
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.Top, key = { it }) { index ->
                val v = video
                if (index == VIDEO_PAGE && v != null) {
                    VideoPanel(v, page, send, pointerSpeed = { speed })
                } else {
                    TrackpadPage(
                        send, page, speed = { speed }, keyboard = keyboard,
                        onKeyboard = {
                            if (keyboard) hideKeyboard()
                            keyboard = !keyboard
                        },
                        onPadTouched = {
                            hideKeyboard()
                            keyboard = false
                        },
                    )
                }
            }
        }

        if (menuOpen) {
            Menu(
                onDismiss = { menuOpen = false },
                dangerLast = false,
                items = listOfNotNull(
                    "Forward" to { send(Command.Nav(NavAction.FORWARD)) },
                    "Start page" to { send(Command.Nav(NavAction.HOME)) },
                    "New tab" to { send(Command.Tab(TabAction.NEW)) },
                    "Next tab (${page.tabIndex + 1} of ${page.tabCount})" to { send(Command.Tab(TabAction.NEXT)) },
                    "Close this tab" to { send(Command.Tab(TabAction.CLOSE)) },
                    (if (page.split) "One page at a time" else "Split screen (two tabs)") to { send(Command.Tab(TabAction.SPLIT)) },
                    "Zoom in (now ${page.zoom}%)" to { send(Command.Zoom(ZoomAction.IN)) },
                    "Zoom out" to { send(Command.Zoom(ZoomAction.OUT)) },
                    if (page.zoom != 100) "Reset zoom to 100%" to { send(Command.Zoom(ZoomAction.RESET)) } else null,
                    (if (page.desktop) "Use mobile sites" else "Use desktop sites") to { send(Command.Desktop(!page.desktop)) },
                    "Pointer speed" to { speedOpen = true },
                ),
            )
        }
        if (speedOpen) {
            fun done() {
                speedOpen = false
                prefs.set(SPEED_KEY, speed.toString())
            }
            Overlay(::done, Alignment.Center) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel).padding(20.dp)) {
                    Txt("Pointer speed", Type.Title)
                    Spacer(Modifier.height(12.dp))
                    Slider(
                        speed, 0.5f..2f, onChange = { speed = it },
                        description = "Pointer speed",
                        valueText = { "${(it * 100).toInt()} percent" },
                    )
                    Row {
                        Txt("Slower", Type.Small, Modifier.weight(1f))
                        Txt("Faster", Type.Small)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        PillButton("Done", ::done, primary = true)
                    }
                }
            }
        }
    }
}

/** Index of the Video page in the pager; the trackpad is 0. */
private const val VIDEO_PAGE = 1

/** The Trackpad page: address bar, notices, the pad with its scroll strip, and the key row. */
@Composable
private fun TrackpadPage(
    send: (Command) -> Unit,
    page: BrowserState,
    speed: () -> Float,
    keyboard: Boolean,
    onKeyboard: () -> Unit,
    onPadTouched: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        AddressBar(page, onGo = { typed -> addressCommand(typed)?.let(send) })
        if (page.blocked.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Large)).background(Tok.Panel)
                    .clickable(role = Role.Button, onClickLabel = "Allow once") { send(Command.Nav(NavAction.ALLOW_BLOCKED)) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Icon.ShieldCheck, tint = Tok.Ok, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Txt("Blocked ${page.blocked}", Type.Body.copy(color = Tok.Bone, fontSize = 14.sp), Modifier.weight(1f), maxLines = 1)
                Txt("Allow once", Type.Label.copy(color = Tok.Signal, fontSize = 14.sp))
            }
        }
        Spacer(Modifier.height(12.dp))
        // Touching the pad or the strip puts the iPhone keyboard away; the touch still drives the TV.
        val touched by rememberUpdatedState(onPadTouched)
        Row(
            Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp).pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touched()
                }
            },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Trackpad(send, speed = speed, modifier = Modifier.weight(1f).fillMaxHeight())
            // Its own scroll area, so scrolling doesn't need two fingers on the trackpad.
            ScrollStrip(send, speed = speed, modifier = Modifier.width(56.dp).fillMaxHeight())
        }
        Spacer(Modifier.height(12.dp))
        if (keyboard) {
            LiveKeyboard(send)
            Spacer(Modifier.height(10.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhysicalKey("Previous page", { send(Command.Nav(NavAction.BACK)) }, Modifier.weight(1f).height(60.dp)) { Ico(Icon.ArrowLeft) }
            PhysicalKey(
                if (page.loading) "Stop loading" else "Reload",
                { send(Command.Nav(if (page.loading) NavAction.STOP else NavAction.RELOAD)) },
                Modifier.weight(1f).height(60.dp),
            ) { Ico(if (page.loading) Icon.X else Icon.Refresh) }
            PhysicalKey("Reader mode", { send(Command.Nav(NavAction.READER)) }, Modifier.weight(1f).height(60.dp)) { Ico(Icon.BookOpen) }
            PhysicalKey(if (keyboard) "Hide keyboard" else "Keyboard", onKeyboard, Modifier.weight(1f).height(60.dp)) { Ico(Icon.Keyboard) }
            // Click shares the key row, so the trackpad gets the height a separate row would take.
            PhysicalKey("Click", { send(Command.Click) }, Modifier.weight(1.9f).height(60.dp), primary = true) {
                Txt("Click", Type.Label.copy(color = Tok.OnSignal, fontWeight = FontWeight.Bold))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The address pill: shows the page; tap to type an address or a search, then send it to the TV. */
@Composable
private fun AddressBar(page: BrowserState, onGo: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val field = rememberTextFieldState()
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    val shown = page.url.removePrefix("https://").removePrefix("http://").removeSuffix("/").ifEmpty { "Start page" }
    LaunchedEffect(shown, editing) { if (!editing) field.setTextAndPlaceCursorAtEnd(shown) }

    fun go() {
        val typed = field.text.toString()
        if (typed.isNotBlank()) onGo(typed)
        focusManager.clearFocus()
    }

    Row(
        Modifier.fillMaxWidth().height(52.dp).fieldBox(editing, radius = 26.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(if (page.url.startsWith("http://")) Icon.Globe else Icon.Lock, tint = Tok.Dim, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            state = field,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Tok.Bone),
            cursorBrush = SolidColor(Tok.Signal),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
            ),
            onKeyboardAction = { go() },
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged {
                if (it.isFocused && !editing) field.clearText()
                editing = it.isFocused
            }.semantics { contentDescription = "Address or search" },
        )
        HeaderButton(Icon.Send, "Send address to TV") {
            if (editing) go() else runCatching { focus.requestFocus() }
        }
    }
}

/**
 * Types straight into whatever is focused on the TV page. New characters at the end are sent as they
 * appear; deleting sends backspace; a replacement (autocorrect, paste over a selection) redoes the tail.
 */
@Composable
private fun LiveKeyboard(send: (Command) -> Unit) {
    val field = rememberTextFieldState()
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    // What the TV has, so each change is sent as a difference from it.
    val sent = remember { object { var text = "" } }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { now ->
            typingCommands(sent.text, now).forEach(send)
            sent.text = now
        }
    }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focus.requestFocus() }
    }
    fun enter() {
        // Send anything typed in the same moment as Enter first, so it reaches the TV before ENTER.
        val now = field.text.toString()
        typingCommands(sent.text, now).forEach(send)
        sent.text = now
        send(Command.Key(KeyName.ENTER))
        sent.text = ""
        field.clearText()
    }
    Row(
        Modifier.fillMaxWidth().height(52.dp).fieldBox(focused, radius = 26.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (field.text.isEmpty()) Txt("Click a text box on the TV, then type", Type.Body, maxLines = 1)
            BasicTextField(
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(fontSize = 16.sp, color = Tok.Bone),
                cursorBrush = SolidColor(Tok.Signal),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Send,
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.None,
                ),
                onKeyboardAction = { enter() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = "Type on the TV" },
            )
        }
        HeaderButton(Icon.CornerDownLeft, "Enter") { enter() }
    }
}

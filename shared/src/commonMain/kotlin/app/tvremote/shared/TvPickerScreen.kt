package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.Tv
import app.tvremote.atv.parseIpv4

/** "Choose your TV": TVs found on the Wi-Fi, tips when yours is missing, and a typed address. */
@Composable
internal fun TvPickerScreen(
    discovery: Discovery,
    current: Tv?,
    isPaired: (String) -> Boolean,
    onPick: (Tv) -> Unit,
    onBack: (() -> Unit)?,
    openSettings: () -> Unit,
) {
    // Search only while this screen is showing.
    DisposableEffect(discovery) {
        discovery.start()
        onDispose { discovery.stop() }
    }
    val found by discovery.found.collectAsState()
    val denied by discovery.localNetworkDenied.collectAsState()
    val ipState = rememberTextFieldState(current?.host ?: "")
    val ip = ipState.text.toString()
    var focused by remember { mutableStateOf(false) }
    val address = parseIpv4(ip)

    Column(Modifier.fillMaxSize().imePadding()) {
        if (onBack != null) {
            Box(Modifier.padding(start = 8.dp, top = 4.dp)) { HeaderButton(Icon.ArrowLeft, "Back", onBack) }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = if (onBack != null) 4.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Txt("Choose your TV", Type.Display)
                Spacer(Modifier.height(10.dp))
                Txt("Your phone and the Chromecast must be on the same Wi-Fi network.", Type.Body)
                Spacer(Modifier.height(26.dp))
                if (denied) {
                    LocalNetworkCard(openSettings)
                } else {
                    Txt(if (found.isEmpty()) "Looking for TVs…" else "Looking for TVs · ${found.size} found", Type.Small.copy(fontSize = 14.sp))
                }
                Spacer(Modifier.height(4.dp))
            }
            items(found, key = { it.host }) { tv ->
                val paired = isPaired(tv.host)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(RoundedCornerShape(Radius.Medium)).background(Tok.Panel)
                        .clickable(role = Role.Button) { onPick(tv) }
                        .semantics { contentDescription = "${tv.name}, ${if (paired) "paired" else "new"}, ${tv.host}" }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp).background(Tok.Key, RoundedCornerShape(30)), contentAlignment = Alignment.Center) { Ico(Icon.Tv) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(tv.name, Type.Subtitle, Modifier.weight(1f, fill = false), maxLines = 1)
                            Spacer(Modifier.width(8.dp))
                            if (paired) Tag("Paired", Tok.Ok, Tok.Ok) else Tag("New", Tok.Dim, Tok.Seam)
                        }
                        Txt(if (tv.host == current?.host) "${tv.host} · current TV" else tv.host, Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim), maxLines = 1)
                    }
                    Ico(Icon.ChevronRight, tint = Tok.Dim)
                }
            }
            item {
                Spacer(Modifier.height(18.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.Seam))
                Spacer(Modifier.height(20.dp))
                Txt("TV not in the list?", Type.Subtitle.copy(fontSize = 15.sp))
                Spacer(Modifier.height(14.dp))
                listOf(
                    "Wake the TV with its own remote. A sleeping Chromecast may not answer.",
                    "Check both are on the same Wi-Fi. Guest networks often hide devices from each other.",
                    "Still missing? Type its address below.",
                ).forEachIndexed { i, tip ->
                    Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(22.dp).border(1.dp, Tok.Seam, CircleShape), contentAlignment = Alignment.Center) {
                            Txt("${i + 1}", Type.Mono.copy(fontSize = 12.sp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Txt(tip, Type.Body.copy(fontSize = 15.sp))
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Txt("TV's IP address", Type.Subtitle.copy(fontSize = 15.sp))
            Spacer(Modifier.height(4.dp))
            Txt("On the TV: Settings › Network & Internet › your Wi-Fi", Type.Small)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicTextField(
                    state = ipState,
                    inputTransformation = TrimToAddress,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = Type.Mono,
                    cursorBrush = SolidColor(Tok.Signal),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                    onKeyboardAction = KeyboardActionHandler { address?.let { a -> onPick(Tv(a, a)) } },
                    decorator = TextFieldDecorator { inner ->
                        Box(
                            Modifier.fillMaxWidth().height(52.dp)
                                .border(if (focused) 2.dp else 1.dp, if (focused) Tok.Signal else Tok.Seam, RoundedCornerShape(Radius.Medium))
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (ip.isEmpty()) Txt("192.168.1.20", Type.Mono.copy(color = Tok.Dim))
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "TV's IP address" },
                )
                PillButton("Connect", { address?.let { onPick(Tv(it, it)) } }, primary = true, enabled = address != null, height = 52.dp)
            }
        }
    }
}

/** An IPv4 address has no spaces and at most 15 characters. */
private val TrimToAddress = InputTransformation {
    val text = asCharSequence().toString()
    val trimmed = text.trim().take(15)
    if (trimmed != text) replace(0, length, trimmed)
}

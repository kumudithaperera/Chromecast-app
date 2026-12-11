package app.tvremote.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tvremote.atv.Keys
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.VideoAction
import app.tvremote.protocol.VideoState
import app.tvremote.protocol.endsAtMillis
import app.tvremote.protocol.formatClock
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** How much one press of a volume key changes the video's own volume (0 to 1). */
private const val VOLUME_STEP = 0.05f

/** The playback speeds offered, as one row so the current one is always visible. */
private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** 0.75 -> "0.75×", 1 -> "1×". */
internal fun speedLabel(rate: Float): String {
    val c = (rate * 100).roundToInt()
    return "${c / 100}.${(c % 100).toString().padStart(2, '0')}".trimEnd('0').trimEnd('.') + "×"
}

/** "https://www.example.com/x" -> "example.com"; anything unparseable -> "". */
internal fun siteOf(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfterLast('@').substringBefore(':').removePrefix("www.")

/**
 * The Video tab: remote control for the video playing on the TV. Nothing is drawn on the TV.
 * What is playing sits at the top and is only read; the controls fill the lower part of the screen in
 * thumb reach: a small pointer pad for the player's own buttons, the scrubber, the transport keys, then
 * sound and speed, and the screen mode last.
 */
@Composable
internal fun VideoPanel(video: VideoState, page: BrowserState, send: (Command) -> Unit, pointerSpeed: () -> Float) {
    val known = video.position >= 0f
    // The video's own sound in the page: it works with any TV, up to the TV's current level.
    val volumeKey: (Int) -> Unit = { code ->
        when (code) {
            Keys.VOLUME_UP -> send(Command.Video(VideoAction.VOLUME, VOLUME_STEP))
            Keys.VOLUME_DOWN -> send(Command.Video(VideoAction.VOLUME, -VOLUME_STEP))
            Keys.MUTE -> send(Command.Video(VideoAction.MUTE))
        }
    }

    var dragging by remember { mutableStateOf(false) }
    var dragTo by remember { mutableFloatStateOf(0f) }
    var pendingSeek by remember { mutableStateOf<Float?>(null) }
    // Hold the thumb where it was released until the TV reports the new position.
    LaunchedEffect(pendingSeek) {
        if (pendingSeek != null) {
            delay(1_500)
            pendingSeek = null
        }
    }
    LaunchedEffect(video.position, pendingSeek) {
        pendingSeek?.let { if (abs(video.position - it) < 2f) pendingSeek = null }
    }
    // Same for the speed: show what was chosen at once, so quick taps never act on a stale reading.
    var pendingRate by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(pendingRate) {
        if (pendingRate != null) {
            delay(1_500)
            pendingRate = null
        }
    }
    LaunchedEffect(video.rate, pendingRate) {
        pendingRate?.let { if (abs(video.rate - it) < 0.01f) pendingRate = null }
    }
    val rate = pendingRate ?: video.rate
    val shown = when {
        dragging -> dragTo
        pendingSeek != null -> pendingSeek!!
        else -> video.position
    }
    val host = remember(page.url) { siteOf(page.url) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = screen)
                .padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            NowPlaying(video, title = page.title.ifBlank { host.ifBlank { "Video" } }, host = host)

            Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                // For the player's own buttons on the TV (skip intro, quality, next episode) without leaving this tab.
                Trackpad(send, speed = pointerSpeed, hint = "Move the pointer · Tap to click", modifier = Modifier.fillMaxWidth().height(120.dp))
                Spacer(Modifier.height(18.dp))
                when {
                    known && video.duration > 0f -> Scrubber(
                        shown = shown,
                        video = video,
                        rate = rate,
                        dragging = dragging,
                        onDrag = { dragging = true; dragTo = it },
                        onRelease = {
                            dragging = false
                            pendingSeek = dragTo
                            send(Command.Video(VideoAction.SEEK, dragTo))
                        },
                    )
                    known -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(
                            "LIVE",
                            Type.Small.copy(color = Tok.Ground, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
                            Modifier.background(Tok.Fault, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Txt(formatClock(video.position), Type.Mono.copy(fontSize = 14.sp))
                    }
                    else -> Txt("This player doesn't share its position, so only play and pause can be sent.", Type.Small)
                }

                Spacer(Modifier.height(18.dp))
                Transport(video, enabled = known, send = send)

                PanelSection("Sound") {
                    VolumeRocker(volumeKey, enabled = known, vertical = false, modifier = Modifier.fillMaxWidth().height(56.dp))
                    Spacer(Modifier.height(8.dp))
                    Txt(
                        if (known) "Changes the video's own sound, up to the TV's current level." else "This player doesn't share its volume.",
                        Type.Small,
                    )
                }

                if (known) {
                    PanelSection("Speed", trailing = if (abs(rate - 1f) < 0.01f) "Normal" else speedLabel(rate)) {
                        Segmented(
                            options = SPEEDS.map(::speedLabel),
                            selected = SPEEDS.indexOfFirst { abs(it - rate) < 0.01f },
                            onSelect = { i ->
                                pendingRate = SPEEDS[i]
                                send(Command.Video(VideoAction.RATE, SPEEDS[i]))
                            },
                            height = 44.dp,
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))
                // One button for the screen mode: full screen when the video is in the page, back out when it's full.
                PillButton(
                    if (video.fullscreen) "Exit full screen" else "Full screen",
                    { send(Command.Video(if (video.fullscreen) VideoAction.EXIT_FULLSCREEN else VideoAction.FULLSCREEN)) },
                    Modifier.fillMaxWidth(),
                    icon = if (video.fullscreen) Icon.X else Icon.Maximize,
                    height = 52.dp,
                )
            }
        }
    }
}

/** What is playing: the player and its state, the title, the site. Read, never touched. */
@Composable
private fun NowPlaying(video: VideoState, title: String, host: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (video.playing) Tok.Signal else Tok.Dim, CircleShape))
            Spacer(Modifier.width(8.dp))
            Txt(
                listOfNotNull(
                    if (video.fullscreen) "FULL SCREEN" else "IN THE PAGE",
                    when {
                        video.position < 0f -> null
                        video.playing -> "PLAYING"
                        else -> "PAUSED"
                    },
                ).joinToString(" · "),
                Type.Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Txt(title, Type.Title.copy(lineHeight = 27.sp), maxLines = 2)
        if (host.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Txt(host, Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim), maxLines = 1)
        }
    }
}

/** Position bar with elapsed time, when it ends (at the current speed) and the length. */
@Composable
private fun Scrubber(shown: Float, video: VideoState, rate: Float, dragging: Boolean, onDrag: (Float) -> Unit, onRelease: () -> Unit) {
    val endsAt = endsAtMillis(nowMillis(), shown, video.duration, rate)?.let(::localTime)
    Slider(
        value = shown.coerceIn(0f, video.duration),
        range = 0f..video.duration,
        onChange = onDrag,
        onDone = onRelease,
        description = "Position",
        valueText = { "${formatClock(it)} of ${formatClock(video.duration)}" },
        // A little larger while held, so the finger doesn't hide it.
        thumb = if (dragging) 28.dp else 22.dp,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // While dragging, the time to jump to stands out: it is what will happen on release.
        Txt(formatClock(shown), Type.Mono.copy(fontSize = 13.sp, color = if (dragging) Tok.Signal else Tok.Bone))
        Spacer(Modifier.weight(1f))
        if (endsAt != null) Txt("Ends $endsAt", Type.Small)
        Spacer(Modifier.weight(1f))
        Txt(formatClock(video.duration), Type.Mono.copy(fontSize = 13.sp, color = Tok.Dim))
    }
}

/** Back 10 s, play or pause (the one yellow key, largest and in the middle), forward 10 s. */
@Composable
private fun Transport(video: VideoState, enabled: Boolean, send: (Command) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PhysicalKey("Back 10 seconds", { send(Command.Video(VideoAction.SKIP, -10f)) }, Modifier.weight(1f).height(64.dp), enabled = enabled) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Ico(Icon.Rewind, size = 24.dp)
                Txt("10", Type.Mono.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium))
            }
        }
        PhysicalKey(
            if (video.playing) "Pause" else "Play",
            { send(Command.Video(VideoAction.TOGGLE)) },
            Modifier.weight(1.4f).height(76.dp),
            primary = true,
        ) { Ico(if (video.playing) Icon.Pause else Icon.Play, tint = Tok.OnSignal, size = 32.dp) }
        PhysicalKey("Forward 10 seconds", { send(Command.Video(VideoAction.SKIP, 10f)) }, Modifier.weight(1f).height(64.dp), enabled = enabled) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt("10", Type.Mono.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium))
                Ico(Icon.FastForward, size = 24.dp)
            }
        }
    }
}

/** A labelled group in the Video tab, with the setting's current value on the right. */
@Composable
private fun PanelSection(title: String, trailing: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(title.uppercase(), Type.Small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp), Modifier.weight(1f))
            if (trailing != null) Txt(trailing, Type.Mono.copy(fontSize = 13.sp))
        }
        content()
    }
}

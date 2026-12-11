package app.tvremote.lan

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A set-up AC: where it is and the credentials it accepts. [token] and [key] are hex. */
data class AcSetup(val host: String, val port: Int, val id: Long, val token: String, val key: String) {
    /** One line for secure storage. */
    fun encode(): String = listOf(host, port, id, token, key).joinToString("|")

    override fun toString() = "AcSetup($host:$port, id $id)"

    companion object {
        fun decode(text: String): AcSetup? {
            val p = text.split("|")
            if (p.size != 5) return null
            return AcSetup(p[0], p[1].toIntOrNull() ?: return null, p[2].toLongOrNull() ?: return null, p[3], p[4])
        }
    }
}

/** Keeps the one [AcSetup] in the platform's secure storage (Keychain on iOS, Keystore-encrypted on Android). */
interface AcStore {
    fun load(): AcSetup?
    fun save(setup: AcSetup)
    fun clear()
}

/** How the link to the AC is doing. */
enum class AcStatus {
    /** Set up, but the AC screen isn't showing, so there's no connection. */
    Idle,
    Connecting,
    Online,

    /** Nothing answers at the saved address. */
    Unreachable,

    /** The AC answers but refuses the saved token and key. */
    KeyRejected,
}

data class AcUi(
    /** Address of the set-up AC, or null when none is set up. */
    val host: String? = null,
    val status: AcStatus = AcStatus.Idle,
    /** Last state the AC reported, with the user's unsent changes on top. */
    val state: AcState? = null,
)

/** What [AcController.connect] found when trying a pasted token and key. */
enum class SetupResult { Saved, KeyRejected, Unreachable }

/**
 * The AC for the screens: connects while the AC screen shows and the app is in the foreground, reads the state
 * every [poll], and sends changes (the latest one wins when several come quickly).
 */
class AcController(
    private val store: AcStore,
    private val connector: LanConnector,
    private val udp: LanUdp,
    private val scope: CoroutineScope,
    private val poll: Duration = 15.seconds,
) {
    private val _ui = MutableStateFlow(AcUi(host = store.load()?.host))
    val ui: StateFlow<AcUi> = _ui.asStateFlow()

    private var setup: AcSetup? = store.load()
    private var link: AcLink? = null
    private var visible = false
    private var foreground = true
    private var session: Job? = null
    private var changes = Channel<AcState>(Channel.CONFLATED)
    /** One entry per tap: unlike [changes] these must not merge, because two flips cancel out. */
    private var displayFlips = Channel<Unit>(Channel.UNLIMITED)

    /** The AC screen appeared or went away. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        update()
    }

    fun onForeground() {
        foreground = true
        update()
    }

    fun onBackground() {
        foreground = false
        update()
    }

    /** Try the saved address again now. */
    fun retry() {
        stop()
        update()
    }

    /** Shows [change] at once and sends it to the AC. */
    fun change(change: (AcState) -> AcState) {
        val now = _ui.value.state ?: return
        if (_ui.value.status != AcStatus.Online) return
        val next = change(now)
        _ui.update { it.copy(state = next) }
        changes.trySend(next)
    }

    /** Flips the AC's display light: shown at once, then sent (the AC only has a toggle for it). */
    fun toggleDisplay() {
        val now = _ui.value.state ?: return
        if (_ui.value.status != AcStatus.Online) return
        _ui.update { it.copy(state = now.copy(displayOn = !now.displayOn)) }
        displayFlips.trySend(Unit)
    }

    /** Midea ACs answering on the Wi-Fi, or at [host] only. */
    suspend fun scan(host: String? = null): List<AcInfo> = findAcs(udp, host)

    /** The saved AC, for pasting a new key when it refused the old one. */
    fun savedAc(): AcInfo? = setup?.let { AcInfo(it.host, it.port, it.id, version = 3, type = 0xAC, serial = "", name = "") }

    /** Looks for the saved AC on the Wi-Fi and, if it has a new address, switches to it. True when found. */
    suspend fun findAgain(): Boolean {
        val saved = setup ?: return false
        val found = findAcs(udp).firstOrNull { it.id == saved.id } ?: return false
        if (found.host != saved.host || found.port != saved.port) {
            replace(saved.copy(host = found.host, port = found.port))
        }
        retry()
        return true
    }

    /** Tries [token] and [key] (hex) on [ac]; saves them only when the AC accepts them. */
    suspend fun connect(ac: AcInfo, token: String, key: String): SetupResult {
        val candidate = AcSetup(ac.host, ac.port, ac.id, token.lowercase(), key.lowercase())
        val trial = linkFor(candidate) ?: return SetupResult.KeyRejected
        return try {
            val state = trial.state()
            stop()
            replace(candidate)
            link = trial
            _ui.update { it.copy(state = state) }
            update()
            SetupResult.Saved
        } catch (e: AcException) {
            trial.close()
            if (e.kind == AcException.Kind.KeyRejected) SetupResult.KeyRejected else SetupResult.Unreachable
        }
    }

    /** Deletes the saved AC and its credentials. */
    fun forget() {
        stop()
        store.clear()
        setup = null
        _ui.value = AcUi()
    }

    private fun replace(next: AcSetup) {
        stop()
        store.save(next)
        setup = next
        _ui.update { AcUi(host = next.host, state = it.state) }
    }

    private fun update() {
        val s = setup
        if (s == null || !visible || !foreground) {
            stop()
            return
        }
        if (session?.isActive == true) return
        val l = link ?: linkFor(s)?.also { link = it }
        if (l == null) {
            _ui.update { it.copy(status = AcStatus.KeyRejected) }
            return
        }
        changes = Channel(Channel.CONFLATED)
        displayFlips = Channel(Channel.UNLIMITED)
        val inbox = changes
        val flips = displayFlips
        session = scope.launch {
            _ui.update { it.copy(status = if (it.status == AcStatus.Online) AcStatus.Online else AcStatus.Connecting) }
            try {
                while (true) {
                    report(l.state())
                    // Wait for the next poll, sending any change that comes in meanwhile.
                    var waited = Duration.ZERO
                    while (waited < poll) {
                        val next = inbox.tryReceive().getOrNull()
                        if (flips.tryReceive().isSuccess) {
                            val shown = _ui.value.state
                            val reported = l.toggleDisplay(beep = true)
                            // Keep showing what the user did meanwhile; the next read puts the rest right.
                            if (_ui.value.state == shown) report(reported)
                            if (next != null) changes.trySend(next)
                            waited = Duration.ZERO
                        } else if (next != null) {
                            // The beep matches the AC's own remote: a chirp for each change.
                            val reported = l.apply(next, beep = true)
                            // Keep showing a newer change the user made while this one was on its way.
                            if (_ui.value.state == next) report(reported)
                            waited = Duration.ZERO
                        } else {
                            delay(STEP)
                            waited += STEP
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AcException) {
                l.close()
                _ui.update {
                    it.copy(status = if (e.kind == AcException.Kind.KeyRejected) AcStatus.KeyRejected else AcStatus.Unreachable)
                }
            }
        }
    }

    private fun report(state: AcState) {
        _ui.update { it.copy(status = AcStatus.Online, state = state) }
    }

    private fun stop() {
        session?.cancel()
        session = null
        link?.close()
        link = null
        _ui.update { if (it.status == AcStatus.Online || it.status == AcStatus.Connecting) it.copy(status = AcStatus.Idle) else it }
    }

    private fun linkFor(s: AcSetup): AcLink? {
        val token = hexToBytes(s.token)?.takeIf { it.size == TOKEN_BYTES } ?: return null
        val key = hexToBytes(s.key)?.takeIf { it.size == KEY_BYTES } ?: return null
        return AcLink(connector, s.host, s.port, s.id, token, key)
    }

    companion object {
        const val TOKEN_BYTES = 64
        const val KEY_BYTES = 32
        private val STEP = 100.milliseconds
    }
}

/** UDP on the home Wi-Fi, done by the platform. */
interface LanUdp {
    /**
     * Sends [request] to each of [ports] on [host], or on every address of the phone's Wi-Fi network when [host]
     * is null, and returns the (sender address, reply) pairs heard within [listen].
     */
    suspend fun ask(host: String?, ports: List<Int>, request: ByteArray, listen: Duration): List<Pair<String, ByteArray>>

    /** Every other address on the phone's Wi-Fi network, for sweeps that aren't UDP (finding a printer). */
    suspend fun hosts(): List<String> = emptyList()
}

/** Midea ACs answering on the Wi-Fi, or at [host] only. */
suspend fun findAcs(udp: LanUdp, host: String? = null): List<AcInfo> =
    udp.ask(host, AcDiscovery.ports, AcDiscovery.request, if (host != null) 2.seconds else 3.seconds)
        .mapNotNull { (from, reply) -> AcDiscovery.parse(from, reply) }
        .filter { it.type == AC_TYPE }
        .distinctBy { it.id }

private const val AC_TYPE = 0xAC

/** Largest discovery reply read; Midea's are about 130 bytes. */
internal const val MAX_REPLY = 1024

/**
 * The other host addresses on [self]'s network, as IPv4 ints. Networks larger than /22 are searched as the /24
 * around [self], so a sweep stays at most 1022 packets per port.
 */
internal fun subnetAddresses(self: Int, prefix: Int): List<Int> {
    val bits = if (prefix in 22..30) prefix else 24
    val mask = -1 shl (32 - bits)
    val network = self and mask
    val broadcast = network or mask.inv()
    return (network + 1 until broadcast).filter { it != self }
}

package app.tvremote.atv.browser

import app.tvremote.atv.Connector
import app.tvremote.atv.KeyValueStore
import app.tvremote.atv.TransportException
import app.tvremote.protocol.AdBlockState
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.Credential
import app.tvremote.protocol.PORT
import app.tvremote.protocol.VideoState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState

    /** Waiting for the code shown on the TV. [identityChanged]: the TV's certificate changed since it was paired. */
    data class NeedPin(val wrong: Boolean, val identityChanged: Boolean = false) : LinkState
    data class Locked(val seconds: Int) : LinkState

    /** [dropped] means a working link was lost, which is worth retrying without being asked. */
    data class Failed(val message: String, val dropped: Boolean = false) : LinkState
    data class Ready(val tvName: String) : LinkState
}

/**
 * The phone's connection to the browser app on the TV, ported from the Android phone app's BrowserLink
 * and its Browser tab's retry rules. Call everything from [scope]'s single thread.
 *
 * [secrets] holds one encoded [Credential] per TV address; on iOS it is the Keychain.
 */
class BrowserLink(
    private val connector: Connector,
    private val secrets: KeyValueStore,
    private val scope: CoroutineScope,
    private val port: Int = PORT,
    /** Tests shrink every wait by setting this below one second. */
    private val second: Long = 1_000,
) {
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state

    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser

    private val _video = MutableStateFlow<VideoState?>(null)

    /** The video playing in the TV browser, or null when there is none. */
    val video: StateFlow<VideoState?> = _video

    private val _ads = MutableStateFlow<AdBlockState?>(null)

    /** The TV's ad blocking settings; null until it sends them. */
    val ads: StateFlow<AdBlockState?> = _ads

    private val _launching = MutableStateFlow(false)

    /** True for up to 20 s after [openedOnTv], while the link keeps trying until the browser answers. */
    val launching: StateFlow<Boolean> = _launching

    private var client: BrowserClient? = null
    private var host: String? = null

    /** The TV whose certificate changed since it was paired; shown as a warning while pairing again. */
    private var repairingHost: String? = null

    /** Unasked retries of a working link that dropped; reset once it works again. */
    private var retries = 0
    private var retryJob: Job? = null
    private var launchJob: Job? = null

    /** The TV address while the Browser tab is showing, kept across background and foreground. */
    private var wanted: String? = null

    /** Connects with the key from an earlier pairing, or starts pairing ([LinkState.NeedPin]). */
    fun connect(host: String) {
        wanted = host
        open(host, credential(host), wrong = false)
    }

    /** The code the person typed from the TV screen. */
    fun submitPin(host: String, code: String) {
        val c = client
        if (c != null && this.host == host && _state.value is LinkState.NeedPin) {
            _state.value = LinkState.Connecting
            c.submitCode(code)
        } else {
            connect(host)
        }
    }

    /** The person asked the remote to start the browser on the TV: keep trying for 20 s. */
    fun openedOnTv() {
        _launching.value = true
        launchJob?.cancel()
        launchJob = scope.launch {
            delay(20 * second)
            _launching.value = false
        }
        if (_state.value is LinkState.Failed) scheduleRetry()
    }

    fun onForeground() {
        val h = wanted ?: return
        val s = _state.value
        if (s is LinkState.Idle || s is LinkState.Failed) connect(h)
    }

    /** No network in the background: drop the link now, reconnect in [onForeground]. */
    fun onBackground() {
        val h = wanted
        close()
        wanted = h
    }

    /** Deletes the key for [host], as part of forgetting that TV. */
    fun forget(host: String) {
        if (this.host == host) close()
        secrets.set(key(host), null)
    }

    private fun credential(host: String): Credential? = Credential.decode(secrets.get(key(host)))

    private fun open(host: String, credential: Credential?, wrong: Boolean) {
        retryJob?.cancel()
        client?.close()
        _ads.value = null
        this.host = host
        _state.value = LinkState.Connecting
        var pairing = false
        lateinit var self: BrowserClient
        self = BrowserClient(
            connector, host, credential,
            object : BrowserClient.Listener {
                override fun onCodeRequested() {
                    if (client !== self) return
                    pairing = true
                    _state.value = LinkState.NeedPin(wrong = wrong, identityChanged = repairingHost == host)
                }

                override fun onPaired(credential: Credential) {
                    if (client !== self) return
                    secrets.set(key(host), credential.encode())
                    if (repairingHost == host) repairingHost = null
                }

                override fun onReady(tvName: String) {
                    if (client !== self) return
                    retries = 0
                    _launching.value = false
                    launchJob?.cancel()
                    _state.value = LinkState.Ready(tvName)
                }

                override fun onState(state: BrowserState) {
                    if (client === self) _browser.value = state
                }

                override fun onVideo(video: VideoState?) {
                    if (client === self) _video.value = video
                }

                override fun onAdBlock(state: AdBlockState) {
                    if (client === self) _ads.value = state
                }

                override fun onFailure(failure: BrowserFailure) {
                    if (client !== self) return
                    client = null
                    _video.value = null
                    when (failure) {
                        // Each attempt has its own code; start a new one so the TV shows the next code.
                        BrowserFailure.WrongPin -> open(host, null, wrong = true)
                        // The TV no longer knows this phone (its list was full, or it was reset): pair again.
                        BrowserFailure.NotPaired -> {
                            secrets.set(key(host), null)
                            open(host, null, wrong = false)
                        }
                        // Pairing again is safe: the code check catches a device in the middle.
                        BrowserFailure.IdentityChanged -> {
                            secrets.set(key(host), null)
                            repairingHost = host
                            open(host, null, wrong = false)
                        }
                        else -> {
                            _state.value = failureState(failure, pairing)
                            scheduleRetry()
                        }
                    }
                }
            },
            scope,
            port,
        )
        client = self
        self.start()
    }

    /** A dropped link is retried up to 3 times; after [openedOnTv], until the browser answers. A timed-out pairing never. */
    private fun scheduleRetry() {
        val s = _state.value as? LinkState.Failed ?: return
        val h = host ?: return
        val launched = _launching.value
        if (!launched && !(s.dropped && retries < 3)) return
        if (!launched) retries++
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(if (launched) 2_500 * second / 1_000 else 1_200 * second / 1_000)
            if (_state.value is LinkState.Failed) connect(h)
        }
    }

    private fun failureState(failure: BrowserFailure, pairing: Boolean): LinkState = when (failure) {
        BrowserFailure.Busy ->
            LinkState.Failed("The TV is pairing with another phone. Try again in a minute.")
        BrowserFailure.SecureFailed ->
            LinkState.Failed("Couldn't make a secure connection to the TV browser. Update the browser app on the TV to the latest version.")
        BrowserFailure.Untrusted ->
            LinkState.Failed(
                "Pairing stopped: the device at this address couldn't prove it's the TV showing the code. " +
                    "If you typed the code correctly, something on this network may be intercepting the connection.",
            )
        is BrowserFailure.Locked -> LinkState.Locked(failure.seconds)
        is BrowserFailure.Unreachable -> LinkState.Failed(
            when (failure.kind) {
                TransportException.Kind.Refused -> "The browser isn't running on the TV."
                TransportException.Kind.LocalNetworkDenied -> "Local Network access is off for this app."
                else -> "Can't reach the TV browser. Check it's on the same Wi-Fi."
            },
        )
        // A pairing that timed out isn't retried unasked: each try counts towards the TV's lockout.
        BrowserFailure.Dropped ->
            if (pairing) LinkState.Failed("Pairing timed out. Try again and type the code shown on the TV.")
            else LinkState.Failed("Lost the connection to the TV browser.", dropped = true)
        BrowserFailure.WrongPin, BrowserFailure.NotPaired, BrowserFailure.IdentityChanged -> LinkState.Idle
    }

    fun send(c: Command) {
        client?.send(c)
    }

    /** Ends the link, for example when the Browser tab closes. */
    fun close() {
        wanted = null
        retryJob?.cancel()
        client?.close()
        client = null
        _browser.value = BrowserState()
        _video.value = null
        _ads.value = null
        val s = _state.value
        if (s is LinkState.Ready || s is LinkState.Connecting || s is LinkState.NeedPin) _state.value = LinkState.Idle
    }

    private fun key(host: String) = "browser.$host"
}

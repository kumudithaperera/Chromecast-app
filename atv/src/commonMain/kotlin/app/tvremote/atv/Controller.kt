package app.tvremote.atv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class PairingStage { Starting, EnterCode, Verifying }

sealed interface Connection {
    data object Idle : Connection
    data object Connecting : Connection
    data object Connected : Connection
    data class Pairing(val stage: PairingStage, val error: String? = null) : Connection

    /**
     * [needsRepair] means retrying won't help; the user has to pair again.
     * [localNetworkDenied] means iOS blocked the connection until Local Network access is switched on.
     */
    data class Failed(
        val message: String,
        val needsRepair: Boolean = false,
        val localNetworkDenied: Boolean = false,
    ) : Connection
}

data class UiState(
    val tv: Tv? = null,
    val connection: Connection = Connection.Idle,
    val model: String? = null,
    val poweredOn: Boolean? = null,
    /** False when the TV reported that volume keys won't do anything; null until it says. */
    val volumeControl: Boolean? = null,
)

/**
 * Owns the connection to the TV. Connects while the app is in the foreground, retrying with backoff,
 * and drops the link as soon as it goes to the background. Call everything from one thread
 * (the main thread on iOS); [scope] must run its coroutines there too.
 *
 * @param identity the phone's client certificate (DER), made on first use.
 */
class TvController(
    private val connector: Connector,
    store: KeyValueStore,
    private val identity: suspend () -> ByteArray,
    private val clientName: String,
    private val scope: CoroutineScope,
    /** Tests shrink every wait by setting this below one second. */
    private val second: Long = 1_000,
    private val silenceTimeoutMs: Long = RemoteSession.SILENCE_TIMEOUT_MS,
) {
    private val prefs = Prefs(store)

    private val _state = MutableStateFlow(UiState(tv = prefs.tv))
    val state: StateFlow<UiState> = _state

    private var session: RemoteSession? = null
    private var connectJob: Job? = null
    private var pairing: PairingSession? = null
    private var pairingJob: Job? = null
    private var inForeground = false

    /** Set when the current session reaches Ready; read after it ends to reset the backoff. */
    private var sessionWasReady = false

    // ---- lifecycle ----

    fun onForeground() {
        inForeground = true
        val c = _state.value.connection
        if (_state.value.tv != null && (c is Connection.Idle || (c is Connection.Failed && !c.needsRepair))) connect()
    }

    /** Closes the remote link at once. An open pairing is left alone; if it dies, submitting the code says so. */
    fun onBackground() {
        inForeground = false
        disconnect()
    }

    // ---- choosing a TV ----

    fun choose(tv: Tv) {
        disconnect()
        cancelPairing()
        prefs.tv = tv
        _state.value = UiState(tv = tv)
        connect()
    }

    fun forgetTv() {
        val tv = _state.value.tv
        disconnect()
        cancelPairing()
        if (tv != null) {
            prefs.setPin(tv.host, null)
            prefs.setConnected(tv.host, false)
        }
        prefs.tv = null
        _state.value = UiState()
    }

    /** True once this phone has fully connected to the TV at [host]. */
    fun isPaired(host: String): Boolean = prefs.hasConnected(host)

    // ---- connection ----

    fun connect() {
        val tv = _state.value.tv ?: return
        stopSession()
        connectJob = scope.launch {
            var failures = 0
            var retriedAuth = false
            while (isActive) {
                // A fresh connection gets a fresh volume report: volume control may have been switched since.
                _state.update { it.copy(connection = Connection.Connecting, volumeControl = null) }
                val s = RemoteSession(connector, tv.host, prefs.pin(tv.host), listenerFor(tv), silenceTimeoutMs = silenceTimeoutMs)
                session = s
                sessionWasReady = false
                try {
                    s.run()
                    return@launch // run() returns normally only when we closed it ourselves.
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RemoteException.NotPaired) {
                    // A phone that connected before is rarely unpaired; one retry
                    // avoids asking for a new code after a network hiccup.
                    if (prefs.hasConnected(tv.host) && !retriedAuth) {
                        retriedAuth = true
                        delay(second)
                        continue
                    }
                    prefs.setConnected(tv.host, false)
                    startPairing()
                    return@launch
                } catch (e: RemoteException.CertificateChanged) {
                    setConnection(Connection.Failed(e.message!!, needsRepair = true))
                    return@launch
                } catch (e: Exception) {
                    // s.isReady is already false here (close() ran), so use the flag set in onReady.
                    if (sessionWasReady) failures = 0
                    failures++
                    val failed = failure(e, tv)
                    setConnection(failed)
                    if (!inForeground || failed.localNetworkDenied) return@launch
                    delay(minOf(10 * second, second shl minOf(failures, 4)))
                } finally {
                    if (session === s) session = null
                }
            }
        }
    }

    private fun stopSession() {
        connectJob?.cancel()
        connectJob = null
        session?.close()
        session = null
    }

    fun disconnect() {
        stopSession()
        _state.update {
            when (it.connection) {
                Connection.Connecting, Connection.Connected -> it.copy(connection = Connection.Idle)
                else -> it
            }
        }
    }

    private fun listenerFor(tv: Tv) = object : RemoteSession.Listener {
        override fun onConnected(fingerprint: String) {
            if (prefs.pin(tv.host) == null) prefs.setPin(tv.host, fingerprint)
        }

        override fun onConfigured(model: String?, vendor: String?) {
            _state.update { it.copy(model = listOfNotNull(vendor, model).joinToString(" ").ifBlank { null }) }
        }

        override fun onReady() {
            sessionWasReady = true
            prefs.setConnected(tv.host, true)
            setConnection(Connection.Connected)
        }

        override fun onPowerChanged(on: Boolean) = _state.update { it.copy(poweredOn = on) }

        override fun onVolumeControl(available: Boolean) = _state.update { it.copy(volumeControl = available) }
    }

    // ---- pairing ----

    fun startPairing() {
        val tv = _state.value.tv ?: return
        stopSession()
        closePairing()
        pairingJob = scope.launch {
            setConnection(Connection.Pairing(PairingStage.Starting))
            val certificate = try {
                identity()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setConnection(Connection.Failed("Couldn't set up this phone's security key.", needsRepair = true))
                return@launch
            }
            val p = PairingSession(connector, tv.host, certificate, clientName)
            pairing = p
            try {
                p.start()
                setConnection(Connection.Pairing(PairingStage.EnterCode))
            } catch (e: CancellationException) {
                p.close()
                throw e
            } catch (e: Exception) {
                dropPairing(p)
                setConnection(failure(e, tv, pairingStep = "Couldn't start pairing. ").copy(needsRepair = true))
            }
        }
    }

    /** [code] is used once and not kept. */
    fun submitCode(code: String) {
        val tv = _state.value.tv ?: return
        val p = pairing ?: return
        if (!PairingSecret.isWellFormed(code)) return
        pairingJob = scope.launch {
            setConnection(Connection.Pairing(PairingStage.Verifying))
            try {
                p.finish(code)
                if (prefs.pin(tv.host) == null) p.serverFingerprint?.let { prefs.setPin(tv.host, it) }
                dropPairing(p)
                connect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PairingException.WrongCode) {
                if (e.canRetry) {
                    setConnection(Connection.Pairing(PairingStage.EnterCode, e.message))
                } else {
                    dropPairing(p)
                    setConnection(Connection.Failed("The TV didn't accept that code. Pair again for a new code.", needsRepair = true))
                }
            } catch (e: Exception) {
                dropPairing(p)
                val failed = failure(e, tv)
                // Anything else after the code was on screen means the TV's side went away.
                setConnection(if (failed.localNetworkDenied) failed.copy(needsRepair = true) else Connection.Failed(PairingException.Interrupted().message!!, needsRepair = true))
            }
        }
    }

    /** Ends [p] from inside its own job, so the job is not cancelled under itself. */
    private fun dropPairing(p: PairingSession) {
        p.close()
        if (pairing === p) pairing = null
    }

    private fun closePairing() {
        pairingJob?.cancel()
        pairingJob = null
        pairing?.close()
        pairing = null
    }

    fun cancelPairing() {
        closePairing()
        _state.update { if (it.connection is Connection.Pairing) it.copy(connection = Connection.Idle) else it }
    }

    /** "Pair again" after a certificate change or a failed pairing. */
    fun repair() {
        _state.value.tv?.let { prefs.setPin(it.host, null) }
        startPairing()
    }

    // ---- commands ----

    fun key(code: Int) {
        session?.sendKey(code)
    }

    /** Opens an app link on the TV, such as `tvbrowser://home`. Does nothing while not connected. */
    fun launch(link: String) {
        session?.launchLink(link)
    }

    // ---- helpers ----

    private fun setConnection(c: Connection) = _state.update { it.copy(connection = c) }

    /** User-facing wording only: no exception text from the platform. */
    private fun failure(e: Throwable, tv: Tv, pairingStep: String = ""): Connection.Failed = when {
        e is TransportException && e.kind == TransportException.Kind.LocalNetworkDenied ->
            Connection.Failed("Local Network access is off for this app.", localNetworkDenied = true)
        e is TransportException && (e.kind == TransportException.Kind.Unreachable || e.kind == TransportException.Kind.Refused) ->
            Connection.Failed("${pairingStep}Nothing answered at ${tv.host}. Is the TV on, and on the same Wi-Fi as this phone?")
        e is RemoteException.Timeout -> Connection.Failed("${pairingStep}The TV stopped responding.")
        e is PairingException.Interrupted -> Connection.Failed(e.message!!)
        e is PairingException.Rejected -> Connection.Failed("${pairingStep}The TV turned down pairing.")
        e is TransportException && e.kind == TransportException.Kind.Tls ->
            Connection.Failed("${pairingStep}The TV refused a secure connection.")
        else -> Connection.Failed("${pairingStep}The connection to the TV dropped.")
    }
}

package app.tvremote.atv

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Android key codes the remote protocol accepts (same numbers as android.view.KeyEvent). */
object Keys {
    const val HOME = 3
    const val BACK = 4
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val DPAD_CENTER = 23
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val POWER = 26
    const val MUTE = 164 // KEYCODE_VOLUME_MUTE: mutes the speaker, not the mic
}

object Direction {
    const val SHORT = 3
}

/** Feature bits exchanged in remote_configure / remote_set_active. */
object Features {
    const val PING = 1 shl 0
    const val KEY = 1 shl 1
    const val IME = 1 shl 2
    const val VOICE = 1 shl 3
    const val POWER = 1 shl 5
    const val VOLUME = 1 shl 6
    const val APP_LINK = 1 shl 9

    // The same set the Android app asks for, which the TV is known to accept.
    const val WANTED = PING or KEY or IME or POWER or VOLUME or APP_LINK
}

/**
 * Whether volume keys do anything, from the TV's set-volume-level message (field 50).
 *
 * A TV with its own volume sends a maximum (field 6) and a level (field 7). A Chromecast with Google TV
 * sends neither, because it adjusts the TV over HDMI-CEC and never learns the level. For it, field 4 was
 * 0 while HDMI-CEC volume control was off (volume keys silently ignored) and 1 once it was switched on
 * (observed on a Chromecast with Google TV, Android 14, 2026-11-10).
 */
internal fun volumeControlAvailable(volumeMessage: ProtoMessage): Boolean =
    volumeMessage.int(6) > 0 || volumeMessage.bool(4)

/** Builders for RemoteMessage (remotemessage.proto). */
object RemoteMessages {
    const val PORT = 6466

    const val F_CONFIGURE = 1
    const val F_SET_ACTIVE = 2
    const val F_ERROR = 3
    const val F_PING_REQUEST = 8
    const val F_PING_RESPONSE = 9
    const val F_KEY_INJECT = 10
    const val F_START = 40
    const val F_SET_VOLUME_LEVEL = 50
    const val F_APP_LINK_LAUNCH = 90

    /** Same device_info values androidtvremote2 sends, which TVs accept. */
    fun configure(features: Int) = ProtoWriter().message(F_CONFIGURE) {
        int(1, features)
        message(2) { // device_info
            int(3, 1)
            string(4, "1")
            string(5, "atvremote")
            string(6, "1.0.0")
        }
    }.toByteArray()

    fun setActive(features: Int) = ProtoWriter().message(F_SET_ACTIVE) { int(1, features) }.toByteArray()

    fun pingResponse(value: Int) = ProtoWriter().message(F_PING_RESPONSE) { int(1, value) }.toByteArray()

    fun key(code: Int, direction: Int = Direction.SHORT) = ProtoWriter().message(F_KEY_INJECT) {
        int(1, code)
        int(2, direction)
    }.toByteArray()

    /** Opens [link] on the TV, for example `tvbrowser://home`. */
    fun appLink(link: String) = ProtoWriter().message(F_APP_LINK_LAUNCH) { string(1, link) }.toByteArray()
}

sealed class RemoteException(message: String) : Exception(message) {
    /** The TV refused our certificate. It needs pairing (again). */
    class NotPaired : RemoteException("This phone isn't paired with the TV.")

    class CertificateChanged : RemoteException("The TV's security certificate changed. Pair again.")

    class Timeout : RemoteException("The TV stopped responding.")
}

/**
 * Control connection on TCP 6466. [run] suspends for the life of the connection.
 * [sendKey] can be called at any time and does nothing until the TV is ready.
 */
class RemoteSession(
    private val connector: Connector,
    private val host: String,
    private val pinnedFingerprint: String?,
    private val listener: Listener,
    private val port: Int = RemoteMessages.PORT,
    private val silenceTimeoutMs: Long = SILENCE_TIMEOUT_MS,
) {

    interface Listener {
        /** Called once TLS is up and the pin matched, with the TV certificate's fingerprint. */
        fun onConnected(fingerprint: String) {}
        fun onConfigured(model: String?, vendor: String?) {}
        fun onReady() {}
        fun onPowerChanged(on: Boolean) {}

        /** False when the TV says it can't pass volume keys on (see [volumeControlAvailable]). */
        fun onVolumeControl(available: Boolean) {}
    }

    private var transport: Transport? = null
    private var closed = false
    var isReady = false
        private set
    private var activeFeatures = Features.WANTED

    /**
     * Returns normally only after [close]. Throws [RemoteException] for the cases the user acts on,
     * [TransportException] when the network failed.
     */
    suspend fun run() {
        val t = try {
            connector.connect(host, port)
        } catch (e: TransportException) {
            if (e.kind == TransportException.Kind.Tls) throw RemoteException.NotPaired()
            throw e
        }
        if (closed) {
            t.close()
            return
        }
        try {
            val fp = fingerprint(t.peerCertificate)
            // Checked before anything is sent, so a different TV at this address learns nothing.
            if (pinnedFingerprint != null && fp != pinnedFingerprint) throw RemoteException.CertificateChanged()
            transport = t
            listener.onConnected(fp)
            val reader = FrameReader(t)
            var configured = false
            while (!closed) {
                val raw = try {
                    // The TV pings every 5 seconds, so 20 seconds of silence means it's gone.
                    withTimeout(silenceTimeoutMs) { reader.next() }
                } catch (_: TimeoutCancellationException) {
                    if (closed) return
                    throw RemoteException.Timeout()
                } catch (e: TransportException) {
                    if (closed) return
                    // A TLS 1.3 TV rejects an unknown client certificate after the handshake,
                    // so an unpaired phone fails here rather than in connect().
                    if (!configured) throw RemoteException.NotPaired()
                    throw e
                }
                if (raw == null) {
                    if (closed) return
                    if (!configured) throw RemoteException.NotPaired()
                    throw TransportException(TransportException.Kind.Failed, "The TV closed the connection.")
                }
                val msg = ProtoMessage.parse(raw)
                if (msg.has(RemoteMessages.F_CONFIGURE)) configured = true
                handle(msg)
            }
        } finally {
            close()
            t.close()
        }
    }

    private fun handle(msg: ProtoMessage) {
        msg.message(RemoteMessages.F_CONFIGURE)?.let { cfg ->
            activeFeatures = Features.WANTED and cfg.int(1)
            val info = cfg.message(2)
            listener.onConfigured(info?.string(1), info?.string(2))
            send(RemoteMessages.configure(activeFeatures))
        }
        if (msg.has(RemoteMessages.F_SET_ACTIVE)) {
            send(RemoteMessages.setActive(activeFeatures))
        }
        msg.message(RemoteMessages.F_PING_REQUEST)?.let { ping ->
            send(RemoteMessages.pingResponse(ping.int(1)))
        }
        msg.message(RemoteMessages.F_START)?.let { start ->
            if (!isReady) {
                isReady = true
                listener.onReady()
            }
            listener.onPowerChanged(start.bool(1))
        }
        msg.message(RemoteMessages.F_SET_VOLUME_LEVEL)?.let { v ->
            listener.onVolumeControl(volumeControlAvailable(v))
        }
    }

    fun sendKey(code: Int) {
        if (isReady) send(RemoteMessages.key(code))
    }

    fun launchLink(link: String) {
        if (isReady) send(RemoteMessages.appLink(link))
    }

    private fun send(bytes: ByteArray) {
        if (!closed) transport?.send(Framing.frame(bytes))
    }

    fun close() {
        closed = true
        isReady = false
        transport?.close()
        transport = null
    }

    companion object {
        const val SILENCE_TIMEOUT_MS = 20_000L
    }
}

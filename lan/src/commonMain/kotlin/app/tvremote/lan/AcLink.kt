package app.tvremote.lan

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/** One TCP connection, opened by the platform. */
interface LanSocket {
    /** The next bytes, or null once the other side closed the connection. */
    suspend fun read(): ByteArray?

    suspend fun write(bytes: ByteArray)

    fun close()
}

fun interface LanConnector {
    /** @throws AcException with [AcException.Kind.Unreachable] when nothing answers. */
    suspend fun connect(host: String, port: Int): LanSocket
}

class AcException(val kind: Kind, message: String? = null) : Exception(message ?: kind.name) {
    enum class Kind {
        /** Nothing answered at that address and port, or the connection dropped. */
        Unreachable,

        /** The AC answered but refused the token, or the key doesn't match it. */
        KeyRejected,

        /** Connected, but the AC didn't answer in time. */
        NoAnswer,

        /** The AC sent something this app can't read. */
        Protocol,
    }
}

/**
 * Talks to one V3 Midea AC over the LAN. Connects on first use and keeps the connection; after a failure the
 * next call connects again. Calls run one at a time.
 *
 * [token] (64 bytes) and [key] (32 bytes) are the device's credentials from Midea's cloud, as printed by
 * msmart-ng. They never leave this object except in the handshake, which sends only the token.
 */
@OptIn(ExperimentalTime::class)
class AcLink(
    private val connector: LanConnector,
    private val host: String,
    private val port: Int,
    private val deviceId: Long,
    private val token: ByteArray,
    private val key: ByteArray,
    private val answerTimeout: Duration = 2.seconds,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val padding: ((Int) -> ByteArray)? = null,
) {
    private val lock = Mutex()
    private var session: Session? = null
    private var messageId = 0

    suspend fun state(): AcState = lock.withLock { exchange { AcFrames.query(it) } }

    /** Sends [state] as the AC's whole new state and returns what the AC then reports. */
    suspend fun apply(state: AcState, beep: Boolean = false): AcState = lock.withLock { exchange { AcFrames.set(state, it, beep) } }

    /** Flips the AC's display light and returns what the AC then reports. */
    suspend fun toggleDisplay(beep: Boolean = false): AcState = lock.withLock { exchange { AcFrames.toggleDisplay(it, beep) } }

    fun close() {
        session?.socket?.close()
        session = null
    }

    private suspend fun exchange(frame: (Int) -> ByteArray): AcState {
        val request = frame(nextMessageId())
        try {
            val s = openSession()
            // Like msmart-ng: resend up to three times on silence, but give up at once on anything else.
            repeat(ATTEMPTS) {
                s.socket.write(s.v3.encrypt(V2.encode(deviceId, request, nowMillis())))
                try {
                    return withTimeout(answerTimeout) { s.readState() }
                } catch (_: TimeoutCancellationException) {
                }
            }
            throw AcException(AcException.Kind.NoAnswer)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private suspend fun openSession(): Session {
        session?.let { if (nowMillis() - it.startedAt < SESSION_LIFETIME.inWholeMilliseconds) return it }
        close()
        val socket = connector.connect(host, port)
        val s = Session(socket, padding?.let { V3(it) } ?: V3(), nowMillis())
        session = s
        socket.write(s.v3.handshakeRequest(token))
        val answer = try {
            withTimeout(answerTimeout) { s.nextPacket() }
        } catch (_: TimeoutCancellationException) {
            throw AcException(AcException.Kind.NoAnswer, "no answer to the handshake")
        }
        s.v3.finishHandshake(answer, key)
        return s
    }

    private fun nextMessageId(): Int {
        messageId = (messageId + 1) and 0xFF
        return messageId
    }

    private class Session(val socket: LanSocket, val v3: V3, val startedAt: Long) {
        private val ready = ArrayDeque<ByteArray>()

        suspend fun nextPacket(): ByteArray {
            while (ready.isEmpty()) {
                val bytes = socket.read() ?: throw AcException(AcException.Kind.Unreachable, "the AC closed the connection")
                ready.addAll(v3.feed(bytes))
            }
            return ready.removeFirst()
        }

        /** Skips anything that isn't a state report, such as unrequested status messages. */
        suspend fun readState(): AcState {
            while (true) {
                AcFrames.parseState(V2.decode(v3.decrypt(nextPacket())))?.let { return it }
            }
        }
    }

    private companion object {
        const val ATTEMPTS = 3

        /** The AC stops accepting a session key after about 12 hours. */
        val SESSION_LIFETIME = 11.hours
    }
}

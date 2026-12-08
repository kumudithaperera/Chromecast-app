package app.tvremote.atv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** An RSA-shaped public key for tests: 2^2047 + [low], exponent 65537. Never used to sign anything. */
internal fun testKeyPkcs1(low: Int): ByteArray {
    val modulus = ByteArray(256)
    modulus[0] = 0x80.toByte()
    modulus[254] = (low shr 8).toByte()
    modulus[255] = low.toByte()
    return Der.seq(Der.integer(byteArrayOf(0) + modulus), Der.integer(byteArrayOf(1, 0, 1)))
}

/** A certificate with the right shape around [testKeyPkcs1]; the signature is filler. */
internal fun testCertificate(low: Int): ByteArray =
    ClientCertificate.assemble(ClientCertificate.tbs(testKeyPkcs1(low), 1_765_000_000_000), ByteArray(256) { 7 })

/** One in-memory connection. The phone uses it as a [Transport]; the test plays the TV on the other end. */
internal class Link(override val peerCertificate: ByteArray) : Transport {
    private val fromTv = Channel<ByteArray>(Channel.UNLIMITED)
    private val toTv = Channel<ByteArray>(Channel.UNLIMITED)
    val sent = mutableListOf<ByteArray>()
    var closed = false
        private set

    override suspend fun read(): ByteArray? {
        val r = fromTv.receiveCatching()
        if (r.isClosed) {
            if (r.exceptionOrNull() != null) throw TransportException(TransportException.Kind.Failed)
            return null
        }
        return r.getOrThrow()
    }

    override fun send(bytes: ByteArray) {
        sent += bytes
        toTv.trySend(bytes)
    }

    override fun close() {
        closed = true
        fromTv.close()
        toTv.close()
    }

    // ---- the TV's side ----

    private val tvReader = FrameReader(object : Transport {
        override val peerCertificate = ByteArray(0)
        override suspend fun read(): ByteArray? = toTv.receiveCatching().getOrNull()
        override fun send(bytes: ByteArray) = Unit
        override fun close() = Unit
    })

    /** The next message from the phone, or null once the phone closed the link. */
    suspend fun receive(): ProtoMessage? = tvReader.next()?.let { ProtoMessage.parse(it) }

    fun reply(message: ByteArray) {
        fromTv.trySend(Framing.frame(message))
    }

    /** Closes cleanly, like a TV ending the connection between messages. */
    fun hangUp() {
        fromTv.close()
    }

    /** Breaks the link, like a reset. */
    fun reset() {
        fromTv.close(IllegalStateException("reset"))
    }
}

/** A TV the tests script. Each connect runs [onPairing] or [onRemote] on a new [Link]. */
internal class FakeTv(private val scope: CoroutineScope) : Connector {
    val certificate = testCertificate(999)
    var refuse: TransportException? = null
    /** When set, the remote port shows this certificate instead of [certificate], like an impostor. */
    var remoteCertificate: ByteArray? = null
    var onPairing: suspend Link.() -> Unit = {}
    var onRemote: suspend Link.() -> Unit = {}
    val links = mutableListOf<Pair<Int, Link>>()

    override suspend fun connect(host: String, port: Int): Transport {
        refuse?.let { throw it }
        val link = Link(if (port == Polo.PORT) certificate else remoteCertificate ?: certificate)
        links += port to link
        val script = if (port == Polo.PORT) onPairing else onRemote
        scope.launch { script(link) }
        return link
    }

    fun connects(port: Int) = links.count { it.first == port }
}

/** The remote handshake a real TV runs, ending with START. */
internal suspend fun Link.configureAndStart(features: Int = Features.WANTED or Features.VOICE) {
    reply(ProtoWriter().message(RemoteMessages.F_CONFIGURE) {
        int(1, features)
        message(2) { string(1, "Chromecast"); string(2, "Google") }
    }.toByteArray())
    receive()
    reply(ProtoWriter().message(RemoteMessages.F_SET_ACTIVE) { int(1, 0) }.toByteArray())
    receive()
    reply(ProtoWriter().message(RemoteMessages.F_START) { bool(1, true) }.toByteArray())
}

internal fun outer(status: Long = 200, block: ProtoWriter.() -> Unit) =
    ProtoWriter().varint(1, 2).varint(2, status).apply(block).toByteArray()

/** What a real TV does: hash both keys with [nonce], show the code, then check the secret. */
internal fun codeFor(client: ByteArray, server: ByteArray, nonce: ByteArray): Pair<String, ByteArray> {
    val c = RsaPublicKey.fromCertificate(client)
    val s = RsaPublicKey.fromCertificate(server)
    val hash = sha256(c.modulus + c.exponent + s.modulus + s.exponent + nonce)
    val code = (byteArrayOf(hash[0]) + nonce).toHex().uppercase()
    return code to hash
}

/** Runs the pairing exchange up to the code, then answers the secret with [secretStatus]. */
internal suspend fun Link.pairingTv(clientCert: ByteArray, nonce: ByteArray, onCode: (String) -> Unit, secretStatus: Long = 200) {
    receive() // pairing request
    reply(outer { message(Polo.F_PAIRING_REQUEST_ACK) { string(1, "Fake TV") } })
    receive() // options
    reply(outer { message(Polo.F_OPTIONS) { varint(3, 1) } })
    receive() // configuration
    reply(outer { message(Polo.F_CONFIGURATION_ACK) {} })
    val (code, hash) = codeFor(clientCert, peerCertificate, nonce)
    onCode(code)
    val secret = receive()?.message(Polo.F_SECRET)?.bytes(1) ?: return
    val ok = secret.contentEquals(hash) && secretStatus == 200L
    reply(outer(if (ok) 200 else 402) { if (ok) message(Polo.F_SECRET_ACK) { bytes(1, secret) } })
}

internal suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T = withTimeout(5_000) { first(predicate) }

internal class MapStore : KeyValueStore {
    val map = mutableMapOf<String, String>()
    override fun get(key: String) = map[key]
    override fun set(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

/** Reads and ignores everything until the phone closes the link. */
internal suspend fun Link.drain() {
    while (receive() != null) continue
}

package app.tvremote.atv.browser

import app.tvremote.atv.Connector
import app.tvremote.atv.Transport
import app.tvremote.atv.TransportException
import app.tvremote.atv.fingerprint
import app.tvremote.atv.testCertificate
import app.tvremote.protocol.Auth
import app.tvremote.protocol.Passkey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** One in-memory connection; the phone reads and writes bytes, the test plays the TV in lines. */
internal class LineLink(override val peerCertificate: ByteArray) : Transport {
    private val fromTv = Channel<ByteArray>(Channel.UNLIMITED)
    private val toTv = Channel<ByteArray>(Channel.UNLIMITED)
    val sent = StringBuilder()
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
        sent.append(bytes.decodeToString())
        toTv.trySend(bytes)
    }

    override fun close() {
        closed = true
        fromTv.close()
        toTv.close()
    }

    // ---- the TV's side ----

    val fp: String get() = fingerprint(peerCertificate)
    private val pending = StringBuilder()

    /** The next line from the phone, or null once it closed the link. */
    suspend fun line(): String? {
        while (true) {
            val i = pending.indexOf("\n")
            if (i >= 0) return pending.substring(0, i).also { pending.deleteRange(0, i + 1) }
            pending.append((toTv.receiveCatching().getOrNull() ?: return null).decodeToString())
        }
    }

    fun say(line: String) {
        fromTv.trySend((line + "\n").encodeToByteArray())
    }

    fun sayRaw(bytes: ByteArray) {
        fromTv.trySend(bytes)
    }

    fun hangUp() {
        fromTv.close()
    }
}

/** A TV browser the tests script. Each connect runs [script] on a new [LineLink]. */
internal class FakeBrowserTv(private val scope: CoroutineScope) : Connector {
    var certificate = testCertificate(777)
    var refuse: TransportException? = null
    var script: suspend LineLink.() -> Unit = {}
    val links = mutableListOf<LineLink>()

    override suspend fun connect(host: String, port: Int): Transport {
        refuse?.let { throw it }
        val link = LineLink(certificate)
        links += link
        val s = script
        scope.launch { s(link) }
        return link
    }
}

internal const val NONCE = "00112233445566778899aabbccddeeff"
internal const val ID = "0123456789abcdef"
internal val KEY = "5a".repeat(32)

/** The TV's side of a reconnect with a key: CHAL, AUTH, OK with its own proof. */
internal suspend fun LineLink.authTv(secret: String = KEY, name: String = "Fake_TV", proveWith: String = secret): Boolean {
    say("CHAL $NONCE")
    val auth = line()?.split(' ') ?: return false
    if (auth.size != 3 || auth[0] != "AUTH" || auth[1] != ID || !Auth.verify(secret, NONCE, fp, Auth.CLIENT, auth[2])) {
        say("ERR badtoken")
        return false
    }
    say("OK $name ${Auth.proof(proveWith, NONCE, fp, Auth.SERVER)}")
    return true
}

/**
 * The TV's side of pairing with [code], shown on screen. An [impostor] doesn't check the phone's
 * answers and opens its own commitments whatever they were. Returns true when the phone paired.
 */
internal suspend fun LineLink.pairTv(code: String, onCode: () -> Unit = {}, impostor: Boolean = false): Boolean {
    say("CHAL $NONCE")
    if (line() != "PAIR") return false
    say("CODE")
    onCode()
    for (i in 0 until Passkey.BITS) {
        val pc = line()?.split(' ') ?: return false
        val nb = Passkey.newNonce()
        val myBit = Passkey.bit(code, i)
        say("PC $i ${Passkey.commit(Passkey.TV, i, nb, fp, myBit)}")
        val pn = line()?.split(' ') ?: return false
        if (!impostor && !Passkey.opens(pc[2], Passkey.PHONE, i, pn[2], fp, myBit)) {
            say("ERR badcode")
            return false
        }
        say("PN $i ${Passkey.hex(nb)}")
    }
    say("PAIRED Fake_TV $ID $KEY")
    return true
}

/** Reads and drops everything until the phone closes. */
internal suspend fun LineLink.drain() {
    while (line() != null) {}
}

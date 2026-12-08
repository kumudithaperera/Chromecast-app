package app.tvremote.atv.browser

import app.tvremote.atv.Connector
import app.tvremote.atv.Transport
import app.tvremote.atv.TransportException
import app.tvremote.atv.fingerprint
import app.tvremote.protocol.AdBlockState
import app.tvremote.protocol.Auth
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.Credential
import app.tvremote.protocol.PORT
import app.tvremote.protocol.Passkey
import app.tvremote.protocol.VideoState
import app.tvremote.protocol.formatCommand
import app.tvremote.protocol.parseAdBlock
import app.tvremote.protocol.parseState
import app.tvremote.protocol.parseVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Why a [BrowserClient] stopped. The same cases as the Android ControlClient's ClientFailure. */
sealed interface BrowserFailure {
    /** The code typed on the phone isn't the one the TV showed. */
    data object WrongPin : BrowserFailure

    /** The TV doesn't know this phone's key any more; pair again. */
    data object NotPaired : BrowserFailure

    /** Another phone is pairing with the TV right now. */
    data object Busy : BrowserFailure

    /** The TV presented a different certificate from the one remembered. Nothing was sent. */
    data object IdentityChanged : BrowserFailure

    /** The TLS handshake failed, for example a TV app too old for it. */
    data object SecureFailed : BrowserFailure

    /** The other end couldn't prove it is the TV: a wrong key proof, or pairing answers that don't match the code. */
    data object Untrusted : BrowserFailure
    data class Locked(val seconds: Int) : BrowserFailure

    /** Nothing answered. [kind] tells a closed port (browser not running) from no answer at all. */
    data class Unreachable(val kind: TransportException.Kind) : BrowserFailure
    data object Dropped : BrowserFailure
}

/**
 * The phone side of the link to the TV browser app (TCP 8765, TLS), the common-code twin of the Android
 * ControlClient: the same lines in the same order. With a [credential] it accepts only the certificate it
 * paired with, checked before anything is written, and both sides prove they hold the key. Without one it
 * pairs with the code shown on the TV.
 *
 * Call everything from [scope]'s single thread (the main thread on iOS); [listener] is called there too.
 * Cursor movement is summed and sent at most every 16 ms.
 */
class BrowserClient(
    private val connector: Connector,
    private val host: String,
    private val credential: Credential?,
    private val listener: Listener,
    private val scope: CoroutineScope,
    private val port: Int = PORT,
    private val replyTimeoutMs: Long = 5_000,
    private val codeTimeoutMs: Long = 85_000,
    private val pingIntervalMs: Long = 20_000,
) {
    interface Listener {
        /** Pairing: the TV now shows a code. Pass the typed code to [submitCode]. */
        fun onCodeRequested() {}

        /** Pairing finished. Store [credential] for the next [BrowserClient]. */
        fun onPaired(credential: Credential) {}
        fun onReady(tvName: String)
        fun onState(state: BrowserState) {}

        /** The video in the TV browser changed, or went away (null). */
        fun onVideo(video: VideoState?) {}
        fun onAdBlock(state: AdBlockState) {}
        fun onFailure(failure: BrowserFailure)
    }

    private var job: Job? = null
    private var transport: Transport? = null
    private var closed = false
    private var code: CompletableDeferred<String>? = null

    var isReady = false
        private set

    private var moveX = 0f
    private var moveY = 0f
    private var moveJob: Job? = null
    private var pingJob: Job? = null

    fun start() {
        job = scope.launch { run() }
    }

    /** The code the person typed, after [Listener.onCodeRequested]. Used once, not kept. */
    fun submitCode(code: String) {
        this.code?.complete(code)
    }

    private suspend fun run() {
        val t = try {
            connector.connect(host, port)
        } catch (e: TransportException) {
            return fail(
                when (e.kind) {
                    TransportException.Kind.Tls -> BrowserFailure.SecureFailed
                    TransportException.Kind.Failed -> BrowserFailure.Dropped
                    else -> BrowserFailure.Unreachable(e.kind)
                },
            )
        }
        if (closed) return t.close()
        transport = t
        try {
            val fp = fingerprint(t.peerCertificate)
            // Checked before anything is written, so a different device at this address learns nothing.
            if (credential != null && fp != credential.fingerprint) return fail(BrowserFailure.IdentityChanged)
            val lines = Lines(t)
            suspend fun reply(): String? = withTimeout(replyTimeoutMs) { lines.next() }

            val chal = reply() ?: return fail(BrowserFailure.Dropped)
            if (chal.startsWith("ERR locked")) return fail(locked(chal))
            val parts = chal.split(' ')
            if (parts.size != 2 || parts[0] != "CHAL") return fail(BrowserFailure.Dropped)
            val nonce = parts[1]

            val tvName: String
            if (credential != null) {
                write("AUTH ${credential.id} ${Auth.proof(credential.secret, nonce, fp, Auth.CLIENT)}")
                val r = reply() ?: return fail(BrowserFailure.Dropped)
                when {
                    r.startsWith("OK ") -> {
                        val ok = r.split(' ')
                        // The TV has to prove it holds the key too, over this connection's certificate.
                        if (ok.size != 3 || !Auth.verify(credential.secret, nonce, fp, Auth.SERVER, ok[2])) {
                            return fail(BrowserFailure.Untrusted)
                        }
                        tvName = ok[1]
                    }
                    r.startsWith("ERR badtoken") -> return fail(BrowserFailure.NotPaired)
                    r.startsWith("ERR locked") -> return fail(locked(r))
                    else -> return fail(BrowserFailure.Dropped)
                }
            } else {
                tvName = pair(lines, fp, ::reply) ?: return
            }

            isReady = true
            // Keep-alive: the TV drops a phone that has been silent for a minute.
            pingJob = scope.launch {
                while (true) {
                    delay(pingIntervalMs)
                    send(Command.Ping)
                }
            }
            listener.onReady(tvName.replace('_', ' '))

            while (!closed) {
                val line = lines.next() ?: break
                when {
                    line.startsWith("STATE ") -> parseState(line)?.let(listener::onState)
                    line.startsWith("VIDEO ") -> parseVideo(line)?.let { listener.onVideo(it.state) }
                    line.startsWith("ADBLOCK ") -> parseAdBlock(line)?.let(listener::onAdBlock)
                }
            }
            fail(BrowserFailure.Dropped)
        } catch (e: TimeoutCancellationException) {
            fail(BrowserFailure.Unreachable(TransportException.Kind.Unreachable))
        } catch (e: CancellationException) {
            throw e
        } catch (e: TransportException) {
            fail(BrowserFailure.Dropped)
        } catch (e: LineTooLongException) {
            fail(BrowserFailure.Dropped)
        }
    }

    /** The [Passkey] exchange. Returns the TV's name, or null after reporting a failure. */
    private suspend fun pair(lines: Lines, fp: String, reply: suspend () -> String?): String? {
        write("PAIR")
        val first = reply() ?: return null.also { fail(BrowserFailure.Dropped) }
        when {
            first == "CODE" -> Unit
            first.startsWith("ERR busy") -> return null.also { fail(BrowserFailure.Busy) }
            first.startsWith("ERR locked") -> return null.also { fail(locked(first)) }
            else -> return null.also { fail(BrowserFailure.Dropped) }
        }
        val pending = CompletableDeferred<String>()
        code = pending
        listener.onCodeRequested()
        val typed = withTimeoutOrNull(codeTimeoutMs) { pending.await() }
        code = null
        if (typed == null || closed) return null.also { fail(BrowserFailure.Dropped) }
        // Anything that isn't six digits can't match. Bit value 2 never opens on the TV,
        // so the attempt fails at the first round and counts towards the lockout.
        val valid = Passkey.isCode(typed)

        for (i in 0 until Passkey.BITS) {
            val bit = if (valid) Passkey.bit(typed, i) else 2
            val na = Passkey.newNonce()
            write("PC $i ${Passkey.commit(Passkey.PHONE, i, na, fp, bit)}")
            val cb = expect(reply, "PC", i) ?: return null
            write("PN $i ${Passkey.hex(na)}")
            val r = reply() ?: return null.also { fail(BrowserFailure.Dropped) }
            if (r.startsWith("ERR badcode")) return null.also { fail(BrowserFailure.WrongPin) }
            val p = r.split(' ')
            if (p.size != 3 || p[0] != "PN" || p[1] != i.toString()) return null.also { fail(BrowserFailure.Dropped) }
            // The TV committed before seeing our nonce; if it opens to a different bit, it doesn't know the code.
            if (!Passkey.opens(cb, Passkey.TV, i, p[2], fp, bit)) return null.also { fail(BrowserFailure.Untrusted) }
        }
        val done = (reply() ?: return null.also { fail(BrowserFailure.Dropped) }).split(' ')
        if (done.size != 4 || done[0] != "PAIRED") return null.also { fail(BrowserFailure.Dropped) }
        val cred = Credential(done[2], done[3], fp)
        if (Credential.decode(cred.encode()) == null) return null.also { fail(BrowserFailure.Dropped) }
        listener.onPaired(cred)
        return done[1]
    }

    private suspend fun expect(reply: suspend () -> String?, tag: String, i: Int): String? {
        val line = reply() ?: return null.also { fail(BrowserFailure.Dropped) }
        if (line.startsWith("ERR badcode")) return null.also { fail(BrowserFailure.WrongPin) }
        val p = line.split(' ')
        return if (p.size == 3 && p[0] == tag && p[1] == i.toString()) p[2] else null.also { fail(BrowserFailure.Dropped) }
    }

    private fun locked(line: String) = BrowserFailure.Locked(line.substringAfterLast(' ').toIntOrNull() ?: 30)

    private fun write(line: String) {
        transport?.send((line + "\n").encodeToByteArray())
    }

    fun send(c: Command) {
        if (!isReady || closed) return
        if (c is Command.Move) {
            moveX += c.dx
            moveY += c.dy
            if (moveJob == null) {
                moveJob = scope.launch {
                    delay(MOVE_BATCH_MS)
                    flushMove()
                }
            }
        } else {
            flushMove()
            write(formatCommand(c))
        }
    }

    private fun flushMove() {
        moveJob?.cancel()
        moveJob = null
        val dx = moveX
        val dy = moveY
        moveX = 0f
        moveY = 0f
        if (dx != 0f || dy != 0f) write(formatCommand(Command.Move(dx, dy)))
    }

    private fun fail(f: BrowserFailure) {
        if (closed) return
        shutdown()
        listener.onFailure(f)
    }

    private fun shutdown() {
        closed = true
        isReady = false
        code?.cancel()
        moveJob?.cancel()
        pingJob?.cancel()
        transport?.close()
        transport = null
    }

    /** Ends the link without a callback. */
    fun close() {
        if (closed) return
        shutdown()
        job?.cancel()
    }

    companion object {
        const val MOVE_BATCH_MS = 16L
    }
}

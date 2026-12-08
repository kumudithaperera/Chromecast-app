package app.tvremote.atv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class SessionTest {
    private val phoneCert = testCertificate(12345)

    /** Runs [block] with a [FakeTv] whose scripts are cancelled afterwards. */
    private fun withTv(block: suspend CoroutineScope.(FakeTv) -> Unit) = runBlocking {
        val tvScope = CoroutineScope(coroutineContext + Job())
        try {
            withTimeout(10_000) { block(FakeTv(tvScope)) }
        } finally {
            tvScope.cancel()
        }
    }

    // ---- pairing ----

    @Test
    fun pairingCompletesWithCorrectCodeAndCatchesATypoLocally() = withTv { tv ->
        val code = CompletableDeferred<String>()
        val nonce = byteArrayOf(0x3c, 0x7f)
        tv.onPairing = { pairingTv(phoneCert, nonce, onCode = { code.complete(it) }) }
        val session = PairingSession(tv, "tv", phoneCert, "iPhone")
        session.start()
        val link = tv.links.single().second
        val request = ProtoMessage.parse(link.sent.first().drop(1).toByteArray()).message(Polo.F_PAIRING_REQUEST)!!
        assertEquals("atvremote", request.string(1))
        assertEquals("iPhone", request.string(2))

        val shown = code.await()
        val typo = (shown.substring(0, 2).toInt(16) xor 1).toString(16).padStart(2, '0') + shown.substring(2)
        val sentBefore = link.sent.size
        val e = assertFailsWith<PairingException.WrongCode> { session.finish(typo) }
        assertTrue(e.canRetry)
        assertEquals(sentBefore, link.sent.size, "a caught typo sends nothing")
        session.finish(shown.lowercase())
        session.close()
        assertTrue(link.closed)
    }

    @Test
    fun codeTheTvRejectsCannotBeRetried() = withTv { tv ->
        val code = CompletableDeferred<String>()
        tv.onPairing = { pairingTv(phoneCert, byteArrayOf(1, 2), onCode = { code.complete(it) }, secretStatus = 402) }
        val session = PairingSession(tv, "tv", phoneCert, "iPhone")
        session.start()
        val e = assertFailsWith<PairingException.WrongCode> { session.finish(code.await()) }
        assertFalse(e.canRetry)
    }

    @Test
    fun tvClosingDuringPairingIsAnInterruption() = withTv { tv ->
        tv.onPairing = { receive(); hangUp() }
        assertFailsWith<PairingException.Interrupted> { PairingSession(tv, "tv", phoneCert, "iPhone").start() }
    }

    // ---- remote session ----

    @Test
    fun remoteSessionConfiguresAnswersPingsAndSendsKeys() = withTv { tv ->
        val ready = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        var volumeControl: Boolean? = null
        var configured: String? = null
        tv.onRemote = {
            reply(ProtoWriter().message(RemoteMessages.F_CONFIGURE) {
                int(1, Features.WANTED or Features.VOICE)
                message(2) { string(1, "Chromecast"); string(2, "Google") }
            }.toByteArray())
            val cfg = receive()!!.message(RemoteMessages.F_CONFIGURE)!!
            assertEquals(Features.WANTED, cfg.int(1))
            assertEquals("atvremote", cfg.message(2)!!.string(5))

            reply(ProtoWriter().message(RemoteMessages.F_SET_ACTIVE) { int(1, 0) }.toByteArray())
            assertEquals(Features.WANTED, receive()!!.message(RemoteMessages.F_SET_ACTIVE)!!.int(1))

            reply(ProtoWriter().message(RemoteMessages.F_PING_REQUEST) { int(1, 7); int(2, 9) }.toByteArray())
            assertEquals(7, receive()!!.message(RemoteMessages.F_PING_RESPONSE)!!.int(1))

            reply(ProtoWriter().message(RemoteMessages.F_SET_VOLUME_LEVEL) { int(4, 0) }.toByteArray())
            reply(ProtoWriter().message(RemoteMessages.F_START) { bool(1, true) }.toByteArray())

            val key = receive()!!.message(RemoteMessages.F_KEY_INJECT)!!
            assertEquals(Keys.DPAD_DOWN, key.int(1))
            assertEquals(Direction.SHORT, key.int(2))
            done.complete(Unit)
        }
        var fp: String? = null
        val session = RemoteSession(tv, "tv", null, object : RemoteSession.Listener {
            override fun onConnected(fingerprint: String) { fp = fingerprint }
            override fun onConfigured(model: String?, vendor: String?) { configured = "$vendor $model" }
            override fun onReady() { ready.complete(Unit) }
            override fun onVolumeControl(available: Boolean) { volumeControl = available }
        })
        session.sendKey(Keys.HOME) // not ready yet: dropped
        val run = async { session.run() }
        ready.await()
        assertEquals(fingerprint(tv.certificate), fp)
        assertEquals("Google Chromecast", configured)
        assertEquals(false, volumeControl)
        session.sendKey(Keys.DPAD_DOWN)
        done.await()
        session.close()
        run.await() // returns normally after close()
    }

    @Test
    fun closedBeforeConfigureMeansNotPaired() = withTv { tv ->
        tv.onRemote = { reset() }
        assertFailsWith<RemoteException.NotPaired> { RemoteSession(tv, "tv", null, object : RemoteSession.Listener {}).run() }
        tv.onRemote = { hangUp() }
        assertFailsWith<RemoteException.NotPaired> { RemoteSession(tv, "tv", null, object : RemoteSession.Listener {}).run() }
        tv.refuse = TransportException(TransportException.Kind.Tls)
        assertFailsWith<RemoteException.NotPaired> { RemoteSession(tv, "tv", null, object : RemoteSession.Listener {}).run() }
    }

    @Test
    fun closedAfterConfigureIsANetworkFailure() = withTv { tv ->
        tv.onRemote = { configureAndStart(); reset() }
        assertFailsWith<TransportException> { RemoteSession(tv, "tv", null, object : RemoteSession.Listener {}).run() }
    }

    @Test
    fun changedTvCertificateIsRefusedBeforeSendingAnything() = withTv { tv ->
        tv.onRemote = { configureAndStart() }
        val session = RemoteSession(tv, "tv", "00".repeat(32), object : RemoteSession.Listener {
            override fun onConnected(fingerprint: String) = fail("must not report a connection")
        })
        assertFailsWith<RemoteException.CertificateChanged> { session.run() }
        val link = tv.links.single().second
        assertTrue(link.sent.isEmpty())
        assertTrue(link.closed)
    }

    @Test
    fun silenceIsATimeout() = withTv { tv ->
        tv.onRemote = { configureAndStart() } // then says nothing
        assertFailsWith<RemoteException.Timeout> {
            RemoteSession(tv, "tv", null, object : RemoteSession.Listener {}, silenceTimeoutMs = 200).run()
        }
    }
}

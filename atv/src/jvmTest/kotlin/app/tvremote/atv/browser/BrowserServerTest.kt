package app.tvremote.atv.browser

import app.tvremote.atv.JsseConnector
import app.tvremote.atv.TransportException
import app.tvremote.protocol.AdBlockState
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.ControlHandler
import app.tvremote.protocol.ControlServer
import app.tvremote.protocol.Credential
import app.tvremote.protocol.LineReader
import app.tvremote.protocol.MAX_LINE
import app.tvremote.protocol.PairedPhones
import app.tvremote.protocol.Passkey
import app.tvremote.protocol.VideoState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket

/** The common [BrowserClient] against the real TV-side [ControlServer], over real TLS sockets. */
class BrowserServerTest {
    private val received = LinkedBlockingQueue<Command>()
    private val clientEvents = CopyOnWriteArrayList<Boolean>()
    private val shown = LinkedBlockingQueue<Optional>()
    private var now = 1_000_000L
    private val servers = mutableListOf<ControlServer>()
    private val executor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
    private val connector = JsseConnector(null)

    data class Optional(val code: String?)

    private val handler = object : ControlHandler {
        override fun onCommand(command: Command) { received.add(command) }
        override fun onClientChanged(connected: Boolean) { clientEvents.add(connected) }
        override fun onPairingCode(code: String?) { shown.add(Optional(code)) }
    }

    private class Phones : PairedPhones {
        val map = ConcurrentHashMap<String, String>()
        override fun secret(id: String) = map[id]
        override fun add(id: String, secret: String) { map[id] = secret }
    }

    private val tv = TestServerTls.a
    private val phones = Phones()

    private fun server(idle: Int = 60_000, id: ServerIdentity = tv): ControlServer =
        ControlServer(0, phones, "Test TV", id.ssl, id.fingerprint, handler, clock = { now }, idleTimeoutMs = idle)
            .also { it.start(); servers += it }

    private class Result : BrowserClient.Listener {
        val codeRequested = LinkedBlockingQueue<Unit>()
        val paired = LinkedBlockingQueue<Credential>()
        val ready = LinkedBlockingQueue<String>()
        val failures = LinkedBlockingQueue<BrowserFailure>()
        val states = LinkedBlockingQueue<BrowserState>()
        val videos = LinkedBlockingQueue<List<VideoState?>>()
        val ads = LinkedBlockingQueue<AdBlockState>()
        override fun onCodeRequested() { codeRequested.add(Unit) }
        override fun onPaired(credential: Credential) { paired.add(credential) }
        override fun onReady(tvName: String) { ready.add(tvName) }
        override fun onState(state: BrowserState) { states.add(state) }
        override fun onVideo(video: VideoState?) { videos.add(listOf(video)) }
        override fun onAdBlock(state: AdBlockState) { ads.add(state) }
        override fun onFailure(failure: BrowserFailure) { failures.add(failure) }
    }

    /** Runs [block] on the client's thread, as the app does. */
    private fun <T> onClient(block: () -> T): T = executor.submit(block).get(3, TimeUnit.SECONDS)

    private fun client(port: Int, r: Result, credential: Credential? = null, pingMs: Long = 20_000) = onClient {
        BrowserClient(connector, "127.0.0.1", credential, r, scope, port = port, pingIntervalMs = pingMs).also { it.start() }
    }

    private fun startPairing(s: ControlServer, r: Result): Pair<BrowserClient, String> {
        val c = client(s.boundPort, r)
        assertNotNull("phone was never asked for a code", r.codeRequested.poll(3, TimeUnit.SECONDS))
        val code = shown.poll(3, TimeUnit.SECONDS)?.code ?: error("TV showed no code")
        return c to code
    }

    private fun pair(s: ControlServer, r: Result = Result()): Pair<BrowserClient, Credential> {
        val (c, code) = startPairing(s, r)
        onClient { c.submitCode(code) }
        val cred = r.paired.poll(5, TimeUnit.SECONDS) ?: error("not paired: ${r.failures.peek()}")
        assertEquals("Test TV", r.ready.poll(3, TimeUnit.SECONDS))
        return c to cred
    }

    private fun wrongCode(code: String) = ((code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')

    @After fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
        servers.forEach { it.close() }
    }

    @Test fun pairsWithTheShownCodeAndCommandsArrive() {
        val s = server()
        val (c, cred) = pair(s)
        assertEquals(tv.fingerprint, cred.fingerprint)
        assertEquals(cred.secret, phones.secret(cred.id))
        onClient {
            c.send(Command.Click)
            c.send(Command.Text("hi"))
        }
        assertEquals(Command.Click, received.poll(3, TimeUnit.SECONDS))
        assertEquals(Command.Text("hi"), received.poll(3, TimeUnit.SECONDS))
    }

    @Test fun reconnectsWithTheKeyAndNoCode() {
        val s = server()
        val (first, cred) = pair(s)
        onClient { first.close() }
        shown.clear()
        val r = Result()
        client(s.boundPort, r, cred)
        assertEquals("Test TV", r.ready.poll(3, TimeUnit.SECONDS))
        assertTrue(r.codeRequested.isEmpty())
        assertTrue(shown.isEmpty())
    }

    @Test fun aWrongCodeIsWrongPin() {
        val s = server()
        val r = Result()
        val (c, code) = startPairing(s, r)
        onClient { c.submitCode(wrongCode(code)) }
        assertEquals(BrowserFailure.WrongPin, r.failures.poll(5, TimeUnit.SECONDS))
        assertTrue(phones.map.isEmpty())
        assertTrue(received.isEmpty())
    }

    @Test fun somethingThatIsNotACodeIsWrongPin() {
        val s = server()
        val r = Result()
        val (c, _) = startPairing(s, r)
        onClient { c.submitCode("12ab56") }
        assertEquals(BrowserFailure.WrongPin, r.failures.poll(5, TimeUnit.SECONDS))
        assertTrue(phones.map.isEmpty())
    }

    @Test fun anUnknownKeyIsNotPaired() {
        val s = server()
        val r = Result()
        client(s.boundPort, r, Credential("0011223344556677", "ab".repeat(32), tv.fingerprint))
        assertEquals(BrowserFailure.NotPaired, r.failures.poll(3, TimeUnit.SECONDS))
        assertTrue(clientEvents.isEmpty())
    }

    @Test fun onlyOnePairingAtATime() {
        val s = server()
        startPairing(s, Result())
        val second = Result()
        client(s.boundPort, second)
        assertEquals(BrowserFailure.Busy, second.failures.poll(3, TimeUnit.SECONDS))
    }

    @Test fun repeatedWrongCodesLock() {
        val s = server()
        repeat(ControlServer.ATTEMPTS_BEFORE_LOCK) {
            val r = Result()
            val (c, code) = startPairing(s, r)
            onClient { c.submitCode(wrongCode(code)) }
            assertEquals(BrowserFailure.WrongPin, r.failures.poll(5, TimeUnit.SECONDS))
            shown.poll(3, TimeUnit.SECONDS)
        }
        val locked = Result()
        client(s.boundPort, locked)
        val f = locked.failures.poll(3, TimeUnit.SECONDS)
        assertTrue("expected Locked, got $f", f is BrowserFailure.Locked)
    }

    @Test fun aRelayInTheMiddleCannotCompletePairing() {
        val s = server()
        val mitm = TestServerTls.b.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val relay = Thread {
            runCatching {
                mitm.accept().use { phoneSide ->
                    TestServerTls.rawClient(s.boundPort).use { tvSide ->
                        Thread { runCatching { phoneSide.inputStream.copyTo(tvSide.outputStream) } }.apply { isDaemon = true; start() }
                        runCatching {
                            val buf = ByteArray(4096)
                            while (true) {
                                val n = tvSide.inputStream.read(buf)
                                if (n < 0) break
                                phoneSide.outputStream.write(buf, 0, n)
                                phoneSide.outputStream.flush()
                            }
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        val c = client(mitm.localPort, r)
        assertNotNull(r.codeRequested.poll(3, TimeUnit.SECONDS))
        val code = shown.poll(3, TimeUnit.SECONDS)!!.code!!
        onClient { c.submitCode(code) }
        val f = r.failures.poll(5, TimeUnit.SECONDS)
        assertTrue("expected the pairing to fail, got $f", f == BrowserFailure.WrongPin || f == BrowserFailure.Untrusted)
        assertTrue(r.paired.isEmpty())
        assertTrue(phones.map.isEmpty())
        mitm.close()
        relay.join(1000)
    }

    @Test fun anImpostorTvThatDoesNotKnowTheCodeIsUntrusted() {
        val fake = TestServerTls.b.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val itsGuess = "135791"
        val t = Thread {
            runCatching {
                fake.accept().use { sock ->
                    val reader = LineReader(sock.getInputStream())
                    val out = sock.getOutputStream()
                    fun w(l: String) { out.write("$l\n".toByteArray()); out.flush() }
                    w("CHAL 00112233445566778899aabbccddeeff")
                    reader.readLine()
                    w("CODE")
                    for (i in 0 until Passkey.BITS) {
                        reader.readLine()
                        val n = Passkey.newNonce()
                        w("PC $i ${Passkey.commit(Passkey.TV, i, n, TestServerTls.b.fingerprint, Passkey.bit(itsGuess, i))}")
                        reader.readLine() ?: break
                        w("PN $i ${Passkey.hex(n)}")
                    }
                    w("PAIRED Fake_TV 0011223344556677 ${"ab".repeat(32)}")
                    Thread.sleep(500)
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        val c = client(fake.localPort, r)
        assertNotNull(r.codeRequested.poll(3, TimeUnit.SECONDS))
        onClient { c.submitCode("246802") }
        assertEquals(BrowserFailure.Untrusted, r.failures.poll(5, TimeUnit.SECONDS))
        assertTrue(r.paired.isEmpty())
        fake.close()
        t.join(1000)
    }

    @Test fun aTvThatCannotProveTheKeyIsUntrusted() {
        val fake = TestServerTls.b.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val t = Thread {
            runCatching {
                fake.accept().use { sock ->
                    val reader = LineReader(sock.getInputStream())
                    sock.getOutputStream().write("CHAL 00112233445566778899aabbccddeeff\n".toByteArray())
                    reader.readLine()
                    sock.getOutputStream().write("OK Fake_TV ${"0".repeat(64)}\n".toByteArray())
                    sock.getOutputStream().flush()
                    Thread.sleep(500)
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        client(fake.localPort, r, Credential("0011223344556677", "ab".repeat(32), TestServerTls.b.fingerprint))
        assertEquals(BrowserFailure.Untrusted, r.failures.poll(3, TimeUnit.SECONDS))
        assertTrue(r.ready.isEmpty())
        fake.close()
        t.join(1000)
    }

    @Test fun aDifferentCertificateFailsWithNothingWritten() {
        val fake = TestServerTls.b.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val got = LinkedBlockingQueue<Int>()
        val t = Thread {
            runCatching {
                fake.accept().use { sock ->
                    sock.getOutputStream().write("CHAL 00112233445566778899aabbccddeeff\n".toByteArray())
                    sock.getOutputStream().flush()
                    sock.soTimeout = 2_000
                    // -1 when the phone closes without writing a byte.
                    got.add(runCatching { sock.getInputStream().read() }.getOrDefault(-2))
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        client(fake.localPort, r, Credential("0011223344556677", "ab".repeat(32), tv.fingerprint))
        assertEquals(BrowserFailure.IdentityChanged, r.failures.poll(3, TimeUnit.SECONDS))
        assertEquals(-1, got.poll(3, TimeUnit.SECONDS))
        fake.close()
        t.join(1000)
    }

    @Test fun aPlaintextServerIsSecureFailed() {
        val plain = ServerSocket(0)
        val t = Thread {
            runCatching {
                plain.accept().use { sock ->
                    sock.getOutputStream().write("CHAL 00112233445566778899aabbccddeeff\n".toByteArray())
                    sock.getOutputStream().flush()
                    Thread.sleep(500)
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        client(plain.localPort, r)
        assertEquals(BrowserFailure.SecureFailed, r.failures.poll(5, TimeUnit.SECONDS))
        assertTrue(r.ready.isEmpty())
        plain.close()
        t.join(1000)
    }

    @Test fun aClosedPortIsRefused() {
        val port = ServerSocket(0).use { it.localPort }
        val r = Result()
        client(port, r)
        assertEquals(BrowserFailure.Unreachable(TransportException.Kind.Refused), r.failures.poll(5, TimeUnit.SECONDS))
    }

    @Test fun anOversizedLineFromTheTvDropsTheLink() {
        val fake = TestServerTls.b.ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        val key = "ab".repeat(32)
        val t = Thread {
            runCatching {
                fake.accept().use { sock ->
                    val nonce = "00112233445566778899aabbccddeeff"
                    val reader = LineReader(sock.getInputStream())
                    val out = sock.getOutputStream()
                    out.write("CHAL $nonce\n".toByteArray())
                    reader.readLine()
                    val proof = app.tvremote.protocol.Auth.proof(key, nonce, TestServerTls.b.fingerprint, app.tvremote.protocol.Auth.SERVER)
                    out.write("OK Fake_TV $proof\n".toByteArray())
                    out.write(("STATE " + "a".repeat(MAX_LINE * 2) + "\n").toByteArray())
                    out.flush()
                    Thread.sleep(1_000)
                }
            }
        }.apply { isDaemon = true; start() }
        val r = Result()
        client(fake.localPort, r, Credential("0011223344556677", key, TestServerTls.b.fingerprint))
        assertEquals("Fake TV", r.ready.poll(3, TimeUnit.SECONDS))
        assertEquals(BrowserFailure.Dropped, r.failures.poll(3, TimeUnit.SECONDS))
        assertTrue(r.states.isEmpty())
        fake.close()
        t.join(1000)
    }

    @Test fun movesAreSummedAndKeepTheirOrderBeforeAClick() {
        val s = server()
        val (c, _) = pair(s)
        received.clear()
        onClient {
            repeat(10) { c.send(Command.Move(1f, 1f)) }
            c.send(Command.Click)
        }
        var dx = 0f
        var moves = 0
        while (true) {
            val cmd = received.poll(3, TimeUnit.SECONDS) ?: error("timeout")
            if (cmd is Command.Move) { dx += cmd.dx; moves++ } else { assertEquals(Command.Click, cmd); break }
        }
        assertEquals(10f, dx, 0.01f)
        assertEquals(1, moves)
    }

    @Test fun stateVideoAndAdBlockCrossTheLink() {
        val s = server()
        val r = Result()
        val (c2, _) = pair(s, r)
        val deadline = System.currentTimeMillis() + 3000
        while (clientEvents.count { it } < 1 && System.currentTimeMillis() < deadline) Thread.sleep(10)

        s.sendState(BrowserState("https://a.test", "A", 2, 1))
        assertEquals("https://a.test", r.states.poll(3, TimeUnit.SECONDS)?.url)
        val v = VideoState(playing = true, position = 12f, duration = 60f, fullscreen = true)
        s.sendVideo(v)
        s.sendVideo(null)
        assertEquals(listOf<VideoState?>(v), r.videos.poll(3, TimeUnit.SECONDS))
        assertEquals(listOf<VideoState?>(null), r.videos.poll(3, TimeUnit.SECONDS))
        s.sendAdBlock(AdBlockState())
        assertNotNull(r.ads.poll(3, TimeUnit.SECONDS))

        received.clear()
        onClient { c2.send(Command.Video(app.tvremote.protocol.VideoAction.SEEK, 33f)) }
        assertEquals(Command.Video(app.tvremote.protocol.VideoAction.SEEK, 33f), received.poll(3, TimeUnit.SECONDS))
    }

    @Test fun pingsKeepAnIdleLinkAlive() {
        val s = server(idle = 3_000)
        val (first, cred) = pair(s)
        onClient { first.close() }
        val r = Result()
        client(s.boundPort, r, cred, pingMs = 1_000)
        assertEquals("Test TV", r.ready.poll(3, TimeUnit.SECONDS))
        // Without pings the TV would drop the phone after 3 s of silence.
        assertNull(r.failures.poll(5, TimeUnit.SECONDS))
    }
}

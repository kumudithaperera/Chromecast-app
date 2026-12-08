package app.tvremote.atv.browser

import app.tvremote.atv.TransportException
import app.tvremote.atv.fingerprint
import app.tvremote.atv.testCertificate
import app.tvremote.protocol.BrowserState
import app.tvremote.protocol.Command
import app.tvremote.protocol.Credential
import app.tvremote.protocol.MAX_LINE
import app.tvremote.protocol.formatCommand
import app.tvremote.protocol.formatState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BrowserClientTest {
    private class Events : BrowserClient.Listener {
        val code = CompletableDeferred<Unit>()
        val paired = CompletableDeferred<Credential>()
        val ready = CompletableDeferred<String>()
        val state = CompletableDeferred<BrowserState>()
        val failure = CompletableDeferred<BrowserFailure>()
        override fun onCodeRequested() { code.complete(Unit) }
        override fun onPaired(credential: Credential) { paired.complete(credential) }
        override fun onReady(tvName: String) { ready.complete(tvName) }
        override fun onState(state: BrowserState) { this.state.complete(state) }
        override fun onFailure(failure: BrowserFailure) { this.failure.complete(failure) }
    }

    private class Rig(val tv: FakeBrowserTv, val scope: CoroutineScope) {
        val events = Events()
        fun client(credential: Credential?, pingMs: Long = 20_000) =
            BrowserClient(tv, "tv", credential, events, scope, replyTimeoutMs = 2_000, pingIntervalMs = pingMs).also { it.start() }
    }

    private fun rig(block: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            withTimeout(10_000) { Rig(FakeBrowserTv(scope), scope).block() }
        } finally {
            scope.cancel()
        }
    }

    private fun Rig.credential() = Credential(ID, KEY, fingerprint(tv.certificate))

    @Test fun pairsWithTheCodeShownOnTheTv() = rig {
        tv.script = { if (pairTv("123456")) drain() }
        val c = client(null)
        events.code.await()
        c.submitCode("123456")
        assertEquals(credential(), events.paired.await())
        assertEquals("Fake TV", events.ready.await())
        assertTrue(c.isReady)
    }

    @Test fun aWrongCodeIsReportedAsWrongPin() = rig {
        tv.script = { pairTv("123456") }
        val c = client(null)
        events.code.await()
        c.submitCode("123457")
        assertEquals(BrowserFailure.WrongPin, events.failure.await())
    }

    @Test fun aCodeThatIsNotSixDigitsFailsAtTheTv() = rig {
        tv.script = { pairTv("123456") }
        val c = client(null)
        events.code.await()
        c.submitCode("12a456")
        assertEquals(BrowserFailure.WrongPin, events.failure.await())
    }

    @Test fun aDeviceThatDoesNotKnowTheCodeIsUntrusted() = rig {
        tv.script = { pairTv("000000", impostor = true) }
        val c = client(null)
        events.code.await()
        c.submitCode("123456")
        assertEquals(BrowserFailure.Untrusted, events.failure.await())
    }

    @Test fun reconnectsWithTheKey() = rig {
        tv.script = { if (authTv()) drain() }
        client(credential())
        assertEquals("Fake TV", events.ready.await())
    }

    @Test fun aTvThatCannotProveTheKeyIsUntrusted() = rig {
        tv.script = { authTv(proveWith = "77".repeat(32)) }
        client(credential())
        assertEquals(BrowserFailure.Untrusted, events.failure.await())
    }

    @Test fun anUnknownKeyMeansNotPaired() = rig {
        tv.script = { authTv(secret = "66".repeat(32)) }
        client(credential())
        assertEquals(BrowserFailure.NotPaired, events.failure.await())
    }

    @Test fun aDifferentCertificateFailsBeforeAnythingIsWritten() = rig {
        val cred = credential()
        tv.certificate = testCertificate(778)
        tv.script = { say("CHAL $NONCE") }
        client(cred)
        assertEquals(BrowserFailure.IdentityChanged, events.failure.await())
        assertEquals("", tv.links.single().sent.toString())
        assertTrue(tv.links.single().closed)
    }

    @Test fun busyAndLockedAreReported() = rig {
        tv.script = { say("CHAL $NONCE"); line(); say("ERR busy") }
        client(null)
        assertEquals(BrowserFailure.Busy, events.failure.await())
    }

    @Test fun lockedBeforeTheChallenge() = rig {
        tv.script = { say("ERR locked 60") }
        client(null)
        assertEquals(BrowserFailure.Locked(60), events.failure.await())
    }

    @Test fun refusedAndTlsFailuresAreTold() = rig {
        tv.refuse = TransportException(TransportException.Kind.Refused)
        client(null)
        assertEquals(BrowserFailure.Unreachable(TransportException.Kind.Refused), events.failure.await())
    }

    @Test fun aHandshakeFailureIsSecureFailed() = rig {
        tv.refuse = TransportException(TransportException.Kind.Tls)
        client(null)
        assertEquals(BrowserFailure.SecureFailed, events.failure.await())
    }

    @Test fun anOversizedLineDropsTheLink() = rig {
        tv.script = { if (authTv()) { sayRaw(ByteArray(MAX_LINE + 10) { 'a'.code.toByte() }); drain() } }
        client(credential())
        events.ready.await()
        assertEquals(BrowserFailure.Dropped, events.failure.await())
        assertTrue(tv.links.single().closed)
    }

    @Test fun movesAreSummedAndSentBeforeTheNextCommand() = rig {
        val lines = mutableListOf<String>()
        val done = CompletableDeferred<Unit>()
        tv.script = {
            if (authTv()) {
                while (true) {
                    val l = line() ?: break
                    lines += l
                    if (l == formatCommand(Command.Click)) done.complete(Unit)
                }
            }
        }
        val c = client(credential())
        events.ready.await()
        c.send(Command.Move(1f, 2f))
        c.send(Command.Move(3f, -1f))
        c.send(Command.Click)
        done.await()
        assertEquals(listOf(formatCommand(Command.Move(4f, 1f)), formatCommand(Command.Click)), lines)
    }

    @Test fun movesAloneAreFlushedAfterABatch() = rig {
        val got = CompletableDeferred<String>()
        tv.script = { if (authTv()) got.complete(line()!!) }
        val c = client(credential())
        events.ready.await()
        c.send(Command.Move(2f, 2f))
        c.send(Command.Move(2f, 2f))
        assertEquals(formatCommand(Command.Move(4f, 4f)), got.await())
    }

    @Test fun stateLinesReachTheListener() = rig {
        val s = BrowserState(url = "https://example.com/", title = "Example", tabCount = 2)
        tv.script = { if (authTv()) { say(formatState(s)); drain() } }
        client(credential())
        assertEquals(s, events.state.await())
    }

    @Test fun pingsWhileIdle() = rig {
        val ping = CompletableDeferred<String>()
        tv.script = { if (authTv()) ping.complete(line()!!) }
        client(credential(), pingMs = 50)
        assertEquals(formatCommand(Command.Ping), ping.await())
    }

    @Test fun closeSendsNoFailure() = rig {
        tv.script = { if (authTv()) drain() }
        val c = client(credential())
        events.ready.await()
        c.close()
        delay(100)
        assertTrue(!events.failure.isCompleted)
        assertTrue(tv.links.single().closed)
    }
}

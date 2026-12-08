package app.tvremote.atv.browser

import app.tvremote.atv.MapStore
import app.tvremote.atv.await
import app.tvremote.atv.fingerprint
import app.tvremote.atv.testCertificate
import app.tvremote.protocol.Credential
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BrowserLinkTest {
    private val host = "192.168.0.20"

    private class Rig(val tv: FakeBrowserTv, val store: MapStore, val link: BrowserLink)

    private fun rig(store: MapStore = MapStore(), block: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val tv = FakeBrowserTv(scope)
            withTimeout(10_000) { Rig(tv, store, BrowserLink(tv, store, scope, second = 10)).block() }
        } finally {
            scope.cancel()
        }
    }

    private fun Rig.saved() = Credential.decode(store.map["browser.$host"])
    private fun Rig.save() { store.map["browser.$host"] = Credential(ID, KEY, fingerprint(tv.certificate)).encode() }

    @Test fun pairsStoresTheKeyAndReconnectsWithIt() = rig {
        tv.script = { if (pairTv("111111")) drain() }
        link.connect(host)
        link.state.await { it is LinkState.NeedPin }
        link.submitPin(host, "111111")
        assertEquals(LinkState.Ready("Fake TV"), link.state.await { it is LinkState.Ready })
        assertEquals(KEY, saved()?.secret)

        link.close()
        tv.script = { if (authTv()) drain() }
        link.connect(host)
        link.state.await { it is LinkState.Ready }
    }

    @Test fun aWrongCodeStartsANewAttempt() = rig {
        tv.script = { pairTv("111111") }
        link.connect(host)
        link.state.await { it is LinkState.NeedPin }
        link.submitPin(host, "222222")
        assertEquals(LinkState.NeedPin(wrong = true), link.state.await { it is LinkState.NeedPin && it.wrong })
        assertEquals(2, tv.links.size)
    }

    @Test fun aForgottenPhonePairsAgain() = rig {
        save()
        tv.script = { if (tv.links.size == 1) authTv(secret = "66".repeat(32)) else pairTv("111111") }
        link.connect(host)
        assertEquals(LinkState.NeedPin(wrong = false), link.state.await { it is LinkState.NeedPin })
        assertNull(store.map["browser.$host"])
    }

    @Test fun aChangedIdentityWarnsAndPairsAgain() = rig {
        save()
        tv.certificate = testCertificate(778)
        tv.script = { pairTv("111111") }
        link.connect(host)
        assertEquals(LinkState.NeedPin(wrong = false, identityChanged = true), link.state.await { it is LinkState.NeedPin })
        assertNull(store.map["browser.$host"])
        assertEquals("", tv.links.first().sent.toString())
    }

    @Test fun aDroppedLinkIsRetriedThreeTimes() = rig {
        save()
        val drop = CompletableDeferred<Unit>()
        tv.script = { if (authTv()) { drop.await(); hangUp() } }
        link.connect(host)
        link.state.await { it is LinkState.Ready }
        // A retry that reached Ready would reset the count, so the retries drop before that.
        tv.script = { say("CHAL $NONCE"); line(); hangUp() }
        drop.complete(Unit)
        delay(400)
        // The first connection plus 3 retries.
        assertEquals(LinkState.Failed("Lost the connection to the TV browser.", dropped = true), link.state.value)
        assertEquals(4, tv.links.size)
    }

    @Test fun aPairingTimeoutIsNotRetried() = rig {
        // The TV gives up on the pairing; the phone finds out when the code is sent.
        tv.script = { say("CHAL $NONCE"); line(); say("CODE"); hangUp() }
        link.connect(host)
        link.state.await { it is LinkState.NeedPin }
        link.submitPin(host, "111111")
        val s = link.state.await { it is LinkState.Failed }
        assertEquals(LinkState.Failed("Pairing timed out. Try again and type the code shown on the TV."), s)
        delay(200)
        assertEquals(1, tv.links.size)
    }

    @Test fun openingTheBrowserKeepsTryingUntilItAnswers() = rig {
        tv.refuse = app.tvremote.atv.TransportException(app.tvremote.atv.TransportException.Kind.Refused)
        link.connect(host)
        assertEquals(LinkState.Failed("The browser isn't running on the TV."), link.state.await { it is LinkState.Failed })
        save()
        link.openedOnTv()
        delay(60)
        tv.refuse = null
        tv.script = { if (authTv()) drain() }
        link.state.await { it is LinkState.Ready }
        assertEquals(false, link.launching.value)
    }

    @Test fun backgroundClosesAndForegroundReconnects() = rig {
        save()
        val first = CompletableDeferred<Unit>()
        tv.script = { if (authTv()) { first.complete(Unit); drain() } }
        link.connect(host)
        link.state.await { it is LinkState.Ready }
        link.onBackground()
        assertEquals(LinkState.Idle, link.state.value)
        link.onForeground()
        link.state.await { it is LinkState.Ready }
        assertEquals(2, tv.links.size)
        link.close()
        link.onForeground()
        assertEquals(LinkState.Idle, link.state.value)
    }
}

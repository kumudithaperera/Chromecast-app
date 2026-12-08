package app.tvremote.atv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ControllerTest {
    private val phoneCert = testCertificate(12345)
    private val bedroom = Tv("192.168.0.10", "Bedroom TV")

    private class Rig(val tv: FakeTv, val store: MapStore, val controller: TvController)

    /** A controller on a 10 ms "second", in the foreground, with no TV chosen yet. */
    private fun withController(store: MapStore = MapStore(), block: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val tv = FakeTv(scope)
            val controller = TvController(tv, store, { phoneCert }, "iPhone", scope, second = 10, silenceTimeoutMs = 500)
            controller.onForeground()
            withTimeout(10_000) { Rig(tv, store, controller).block() }
        } finally {
            scope.cancel()
        }
    }

    private suspend fun Rig.awaitConnection(predicate: (Connection) -> Boolean) =
        controller.state.await { predicate(it.connection) }.connection

    @Test
    fun firstConnectionPairsThenConnectsAndRemembersThePin() = withController {
        val code = CompletableDeferred<String>()
        tv.onRemote = { reset() } // not paired yet
        tv.onPairing = { pairingTv(phoneCert, byteArrayOf(9, 9), onCode = { code.complete(it) }) }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Pairing(PairingStage.EnterCode) }

        // A typo is caught on the phone and the same screen asks again.
        val shown = code.await()
        val typo = (shown.substring(0, 2).toInt(16) xor 1).toString(16).padStart(2, '0') + shown.substring(2)
        controller.submitCode(typo)
        val retry = awaitConnection { it is Connection.Pairing && it.error != null }
        assertEquals(PairingStage.EnterCode, (retry as Connection.Pairing).stage)

        tv.onRemote = { configureAndStart(); drain() }
        controller.submitCode(shown)
        awaitConnection { it == Connection.Connected }
        assertEquals(fingerprint(tv.certificate), store.map["pin_${bedroom.host}"])
        assertEquals("1", store.map["ok_${bedroom.host}"])
        assertEquals(bedroom, controller.state.value.tv)
        assertEquals("Google Chromecast", controller.state.value.model)
    }

    @Test
    fun thePinComesFromTheCertificateThePairingCodeChecked() = withController {
        val code = CompletableDeferred<String>()
        tv.onRemote = { reset() }
        tv.onPairing = { pairingTv(phoneCert, byteArrayOf(9, 9), onCode = { code.complete(it) }) }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Pairing(PairingStage.EnterCode) }

        // Something else answers on the remote port right after pairing: it must not become the pin.
        tv.remoteCertificate = testCertificate(777)
        tv.onRemote = { configureAndStart(); drain() }
        controller.submitCode(code.await())
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertTrue(failed.needsRepair)
        assertEquals(fingerprint(tv.certificate), store.map["pin_${bedroom.host}"])
    }

    @Test
    fun backoffStartsOverAfterAConnectionThatWorked() = withController(MapStore().apply { map["ok_192.168.0.10"] = "1" }) {
        tv.onRemote = { configureAndStart(); drain() }
        controller.choose(bedroom)
        // Each drop follows a good connection, so the wait stays at the first step (2 "seconds" = 20 ms)
        // instead of growing to the 100 ms cap.
        repeat(5) {
            awaitConnection { it == Connection.Connected }
            val before = tv.links.size
            val dropped = kotlin.time.TimeSource.Monotonic.markNow()
            tv.links.last().second.reset()
            controller.state.await { tv.links.size > before }
            if (it == 4) assertTrue(dropped.elapsedNow().inWholeMilliseconds < 80, "waited ${dropped.elapsedNow()}")
        }
    }

    @Test
    fun codeRejectedByTheTvAsksToPairAgain() = withController {
        val code = CompletableDeferred<String>()
        tv.onRemote = { reset() }
        tv.onPairing = { pairingTv(phoneCert, byteArrayOf(1, 1), onCode = { code.complete(it) }, secretStatus = 402) }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Pairing(PairingStage.EnterCode) }
        controller.submitCode(code.await())
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertTrue(failed.needsRepair)
    }

    @Test
    fun pairingThatDiesWhileTheCodeIsShownIsReportedAsInterrupted() = withController {
        val code = CompletableDeferred<String>()
        tv.onRemote = { reset() }
        tv.onPairing = { pairingTv(phoneCert, byteArrayOf(1, 1), onCode = { code.complete(it); reset() }) }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Pairing(PairingStage.EnterCode) }
        controller.submitCode(code.await())
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertEquals("Pairing was interrupted. Pair again.", failed.message)
        assertTrue(failed.needsRepair)
    }

    @Test
    fun unreachableTvIsRetriedWithBackoffWhileInTheForeground() = withController {
        tv.refuse = TransportException(TransportException.Kind.Unreachable)
        controller.choose(bedroom)
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertEquals("Nothing answered at 192.168.0.10. Is the TV on, and on the same Wi-Fi as this phone?", failed.message)
        assertFalse(failed.needsRepair)
        // Backoff of 2, 4, 8 "seconds" (10 ms each): a few attempts within 300 ms, not hundreds.
        val start = tv.links.size
        tv.refuse = null
        tv.onRemote = { configureAndStart(); drain() }
        awaitConnection { it == Connection.Connected }
        assertEquals(start + 1, tv.links.size)
    }

    @Test
    fun backoffStopsInTheBackground() = withController {
        tv.refuse = TransportException(TransportException.Kind.Unreachable)
        controller.choose(bedroom)
        awaitConnection { it is Connection.Failed }
        controller.onBackground()
        val before = tv.links.size
        delay(300)
        assertEquals(before, tv.links.size)
    }

    @Test
    fun aPhoneThatConnectedBeforeRetriesOnceBeforeAskingForACode() = withController(
        MapStore().apply { map["ok_192.168.0.10"] = "1" },
    ) {
        var remoteTries = 0
        tv.onRemote = {
            remoteTries++
            if (remoteTries == 1) reset() else { configureAndStart(); drain() }
        }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Connected }
        assertEquals(2, remoteTries)
        assertEquals(0, tv.connects(Polo.PORT))
    }

    @Test
    fun aSecondNotPairedAsksForACode() = withController(MapStore().apply { map["ok_192.168.0.10"] = "1" }) {
        tv.onRemote = { reset() }
        controller.choose(bedroom)
        awaitConnection { it is Connection.Pairing }
        assertEquals(2, tv.connects(RemoteMessages.PORT))
        assertNull(store.map["ok_192.168.0.10"])
    }

    @Test
    fun changedCertificateAsksToPairAgainWithoutRetrying() = withController(MapStore().apply { map["pin_192.168.0.10"] = "ab".repeat(32) }) {
        tv.onRemote = { configureAndStart() }
        controller.choose(bedroom)
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertTrue(failed.needsRepair)
        delay(300)
        assertEquals(1, tv.links.size)
        // Pair again forgets the old pin.
        tv.onPairing = { receive() }
        controller.repair()
        awaitConnection { it is Connection.Pairing }
        assertNull(store.map["pin_192.168.0.10"])
    }

    @Test
    fun localNetworkDeniedIsItsOwnStateAndIsNotRetriedInALoop() = withController {
        tv.refuse = TransportException(TransportException.Kind.LocalNetworkDenied)
        controller.choose(bedroom)
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertTrue(failed.localNetworkDenied)
        delay(300)
        assertEquals(0, tv.links.size)
        // Back from Settings: foreground tries again.
        tv.refuse = null
        tv.onRemote = { configureAndStart(); drain() }
        controller.onBackground()
        controller.onForeground()
        awaitConnection { it == Connection.Connected }
    }

    @Test
    fun silentTvTimesOutAndIsRetried() = withController(MapStore().apply { map["ok_192.168.0.10"] = "1" }) {
        tv.onRemote = { configureAndStart() } // then silence
        controller.choose(bedroom)
        awaitConnection { it == Connection.Connected }
        val failed = awaitConnection { it is Connection.Failed } as Connection.Failed
        assertEquals("The TV stopped responding.", failed.message)
        awaitConnection { it == Connection.Connected } // retried
    }

    @Test
    fun backgroundClosesTheLinkAndForegroundReconnectsWithoutACode() = withController(MapStore().apply { map["ok_192.168.0.10"] = "1" }) {
        tv.onRemote = { configureAndStart(); drain() }
        controller.choose(bedroom)
        awaitConnection { it == Connection.Connected }
        controller.onBackground()
        assertEquals(Connection.Idle, controller.state.value.connection)
        assertTrue(tv.links.last().second.closed)
        controller.onForeground()
        awaitConnection { it == Connection.Connected }
        assertEquals(2, tv.connects(RemoteMessages.PORT))
        assertEquals(0, tv.connects(Polo.PORT))
    }

    @Test
    fun keysReachTheTvOnlyWhenReady() = withController(MapStore().apply { map["ok_192.168.0.10"] = "1" }) {
        val got = CompletableDeferred<Int>()
        tv.onRemote = {
            configureAndStart()
            while (true) {
                val m = receive() ?: break
                m.message(RemoteMessages.F_KEY_INJECT)?.let { got.complete(it.int(1)) }
            }
        }
        controller.key(Keys.POWER) // no session: ignored
        controller.choose(bedroom)
        awaitConnection { it == Connection.Connected }
        controller.key(Keys.VOLUME_UP)
        assertEquals(Keys.VOLUME_UP, got.await())
    }

    @Test
    fun relaunchUsesTheSavedTvAndForgetClearsIt() = withController(
        MapStore().apply {
            map["tv_host"] = "192.168.0.10"; map["tv_name"] = "Bedroom TV"; map["ok_192.168.0.10"] = "1"
            map["pin_192.168.0.10"] = fingerprint(testCertificate(999))
        },
    ) {
        tv.onRemote = { configureAndStart(); drain() }
        // withController already called onForeground with the saved TV.
        awaitConnection { it == Connection.Connected }
        assertEquals(bedroom, controller.state.value.tv)
        controller.forgetTv()
        assertNull(controller.state.value.tv)
        assertIs<Connection.Idle>(controller.state.value.connection)
        assertTrue(store.map.isEmpty())
    }
}

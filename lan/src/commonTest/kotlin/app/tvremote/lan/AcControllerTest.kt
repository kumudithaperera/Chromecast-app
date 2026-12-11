package app.tvremote.lan

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class AcControllerTest {
    private val ac = FakeAc()
    private val token = ByteArray(64) { it.toByte() }.toHex()
    private val key = ByteArray(32) { (100 + it).toByte() }.toHex()
    private val info = AcInfo("192.168.0.109", 6444, 0x123456785672, 3, 0xAC, "serial", "net_ac_A3CA")

    private class MemoryStore(var saved: AcSetup? = null) : AcStore {
        override fun load() = saved
        override fun save(setup: AcSetup) { saved = setup }
        override fun clear() { saved = null }
    }

    /** Answers discovery with [answers], whatever was asked. */
    private class FakeUdp(var answers: List<AcInfo> = emptyList()) : LanUdp {
        override suspend fun ask(host: String?, ports: List<Int>, request: ByteArray, listen: Duration) =
            answers.filter { host == null || it.host == host }.map { it.host to discoveryReply(it) }
    }

    private fun TestScope.controller(store: AcStore, udp: LanUdp = FakeUdp()) =
        AcController(store, ac, udp, backgroundScope)

    @Test
    fun savesTheKeyOnlyWhenTheAcAcceptsIt() = runTest {
        val store = MemoryStore()
        val c = controller(store)
        assertEquals(SetupResult.KeyRejected, c.connect(info, token, "00".repeat(32)))
        assertNull(store.saved)
        assertEquals(SetupResult.Saved, c.connect(info, token.uppercase(), key))
        assertEquals(AcSetup(info.host, 6444, info.id, token, key), store.saved)
        assertEquals(info.host, c.ui.value.host)
    }

    @Test
    fun anUnreachableAcIsNotSaved() = runTest {
        ac.reachable = false
        val store = MemoryStore()
        assertEquals(SetupResult.Unreachable, controller(store).connect(info, token, key))
        assertNull(store.saved)
    }

    @Test
    fun connectsOnlyWhileTheScreenShowsAndTheAppIsInFront() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        runCurrent()
        assertEquals(AcStatus.Idle, c.ui.value.status)
        assertEquals(0, ac.connections)

        c.setVisible(true)
        runCurrent()
        assertEquals(AcStatus.Online, c.ui.value.status)
        assertEquals(24.0, c.ui.value.state?.target)

        c.onBackground()
        runCurrent()
        assertEquals(AcStatus.Idle, c.ui.value.status)
        c.onForeground()
        runCurrent()
        assertEquals(AcStatus.Online, c.ui.value.status)
        assertEquals(2, ac.connections)
    }

    @Test
    fun pollsWhileShowing() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        c.setVisible(true)
        runCurrent()
        ac.target = 21.0
        advanceTimeBy(15_100)
        runCurrent()
        assertEquals(21.0, c.ui.value.state?.target)
    }

    @Test
    fun aChangeShowsAtOnceAndReachesTheAc() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        c.setVisible(true)
        runCurrent()
        c.change { it.copy(power = true, target = 26.0) }
        assertEquals(26.0, c.ui.value.state?.target)
        advanceTimeBy(200)
        runCurrent()
        assertTrue(ac.power)
        assertEquals(26.0, ac.target)
    }

    @Test
    fun theDisplayLightFlipsOnceForEachTap() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        c.setVisible(true)
        runCurrent()
        assertEquals(true, c.ui.value.state?.displayOn)
        c.toggleDisplay()
        assertEquals(false, c.ui.value.state?.displayOn)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(false, ac.displayOn)
        assertEquals(true, ac.lastBeep)
        // Two quick taps are two flips, not one: they must not merge.
        c.toggleDisplay()
        c.toggleDisplay()
        advanceTimeBy(400)
        runCurrent()
        assertEquals(false, ac.displayOn)
        assertEquals(false, c.ui.value.state?.displayOn)
    }

    @Test
    fun quickChangesSendOnlyTheLatest() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        c.setVisible(true)
        runCurrent()
        val before = ac.commands
        c.change { it.copy(target = 25.0) }
        c.change { it.copy(target = 26.0) }
        c.change { it.copy(target = 27.0) }
        advanceTimeBy(200)
        runCurrent()
        assertEquals(27.0, ac.target)
        assertEquals(27.0, c.ui.value.state?.target)
        assertEquals(before + 1, ac.commands)
    }

    @Test
    fun reportsAnUnreachableAcAndTriesAgain() = runTest {
        ac.reachable = false
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, key)))
        c.setVisible(true)
        runCurrent()
        assertEquals(AcStatus.Unreachable, c.ui.value.status)
        ac.reachable = true
        c.retry()
        runCurrent()
        assertEquals(AcStatus.Online, c.ui.value.status)
    }

    @Test
    fun reportsARefusedKey() = runTest {
        val c = controller(MemoryStore(AcSetup(info.host, 6444, info.id, token, "00".repeat(32))))
        c.setVisible(true)
        runCurrent()
        assertEquals(AcStatus.KeyRejected, c.ui.value.status)
    }

    @Test
    fun findAgainMovesToTheAcsNewAddress() = runTest {
        val store = MemoryStore(AcSetup("192.168.0.50", 6444, info.id, token, key))
        val udp = FakeUdp(listOf(info.copy(id = 99, host = "192.168.0.7"), info))
        val c = controller(store, udp)
        assertTrue(c.findAgain())
        assertEquals(info.host, store.saved?.host)
        assertEquals(info.host, c.ui.value.host)

        udp.answers = emptyList()
        assertFalse(c.findAgain())
    }

    @Test
    fun forgetDeletesTheCredentials() = runTest {
        val store = MemoryStore(AcSetup(info.host, 6444, info.id, token, key))
        val c = controller(store)
        c.forget()
        assertNull(store.saved)
        assertEquals(AcUi(), c.ui.value)
    }

    @Test
    fun findsAcsAndIgnoresOtherDevices() = runTest {
        val udp = FakeUdp(listOf(info, info.copy(id = 5, host = "192.168.0.8", type = 0xDB, name = "net_db_0005")))
        assertEquals(listOf(info.host), findAcs(udp).map { it.host })
    }

    @Test
    fun setupRoundTripsThroughStorage() {
        val s = AcSetup("192.168.0.109", 6444, 141837000095672, token, key)
        assertEquals(s, AcSetup.decode(s.encode()))
        assertNull(AcSetup.decode("garbage"))
        assertFalse(s.toString().contains(key))
    }

    @Test
    fun subnetSkipsNetworkBroadcastAndSelf() {
        val self = (192 shl 24) or (168 shl 16) or 5
        val hosts = subnetAddresses(self, 24)
        assertEquals(253, hosts.size)
        assertFalse(self in hosts)
        assertEquals(254, subnetAddresses(self, 16).size + 1)
    }
}

private fun ByteArray.toHex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** A V2 discovery answer from [ac], laid out as [AcDiscovery.parse] reads it. */
private fun discoveryReply(ac: AcInfo): ByteArray {
    val name = ac.name.encodeToByteArray()
    val body = ByteArray(41 + name.size)
    body[4] = ac.port.toByte()
    body[5] = (ac.port shr 8).toByte()
    ac.serial.encodeToByteArray().copyInto(body, 8, 0, minOf(32, ac.serial.length))
    body[40] = name.size.toByte()
    name.copyInto(body, 41)
    return V2.encode(ac.id, body, 0)
}

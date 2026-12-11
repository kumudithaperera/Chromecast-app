package app.tvremote.lan

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AcLinkTest {
    private val ac = FakeAc()
    private var now = 1_796_811_072_340L

    private fun link(
        token: ByteArray = ByteArray(64) { it.toByte() },
        key: ByteArray = ByteArray(32) { (100 + it).toByte() },
    ) = AcLink(ac, "192.168.0.109", 6444, 0x123456785672, token, key, nowMillis = { now })

    @Test
    fun readsTheState() = runTest {
        ac.power = true
        ac.target = 23.5
        ac.mode = AcMode.HEAT
        val state = link().state()
        assertTrue(state.power)
        assertEquals(23.5, state.target)
        assertEquals(AcMode.HEAT, state.mode)
        assertEquals(AcFan.AUTO, state.fan)
        assertEquals(22.5, state.indoor)
        assertNull(state.outdoor)
    }

    @Test
    fun appliesAChangeAndReturnsWhatTheAcReports() = runTest {
        val link = link()
        val before = link.state()
        val after = link.apply(before.copy(power = true, target = 26.5, mode = AcMode.DRY, fan = AcFan.LOW, swing = AcSwing.VERTICAL))
        assertEquals(true to 26.5, ac.power to ac.target)
        assertEquals(AcMode.DRY, ac.mode)
        assertEquals(AcFan.LOW, ac.fan)
        assertEquals(AcSwing.VERTICAL, ac.swing)
        assertEquals(false, ac.lastBeep)
        assertEquals(after, before.copy(power = true, target = 26.5, mode = AcMode.DRY, fan = AcFan.LOW, swing = AcSwing.VERTICAL))
    }

    @Test
    fun flipsTheDisplayLightAndReturnsTheNewState() = runTest {
        val link = link()
        assertTrue(link.state().displayOn)
        assertEquals(false, link.toggleDisplay(beep = true).displayOn)
        assertEquals(true, ac.lastBeep)
        assertEquals(true, link.toggleDisplay().displayOn)
        assertEquals(false, ac.lastBeep)
    }

    @Test
    fun keepsOneConnectionAcrossCalls() = runTest {
        val link = link()
        repeat(3) { link.state() }
        assertEquals(1, ac.connections)
        assertEquals(3, ac.commands)
    }

    @Test
    fun aWrongKeyIsReportedAsRejected() = runTest {
        val e = assertFailsWith<AcException> { link(key = ByteArray(32) { 7 }).state() }
        assertEquals(AcException.Kind.KeyRejected, e.kind)
    }

    @Test
    fun aWrongTokenIsReportedAsRejected() = runTest {
        val e = assertFailsWith<AcException> { link(token = ByteArray(64) { 7 }).state() }
        assertEquals(AcException.Kind.KeyRejected, e.kind)
    }

    @Test
    fun silenceRetriesThreeTimesThenReconnectsNextTime() = runTest {
        val link = link()
        ac.silent = true
        val e = assertFailsWith<AcException> { link.state() }
        assertEquals(AcException.Kind.NoAnswer, e.kind)
        assertEquals(3, ac.commands)
        ac.silent = false
        link.state()
        assertEquals(2, ac.connections)
    }

    @Test
    fun handlesSplitPacketsAndUnrequestedMessages() = runTest {
        ac.chunked = true
        ac.chatter = true
        ac.power = true
        assertTrue(link().state().power)
    }

    @Test
    fun unreachableIsReported() = runTest {
        ac.reachable = false
        val e = assertFailsWith<AcException> { link().state() }
        assertEquals(AcException.Kind.Unreachable, e.kind)
    }

    @Test
    fun startsANewSessionBeforeTheKeyExpires() = runTest {
        val link = link()
        link.state()
        now += 11 * 3_600_000L
        link.state()
        assertEquals(2, ac.connections)
    }

    @Test
    fun closeDropsTheConnection() = runTest {
        val link = link()
        assertFalse(ac.connections > 0)
        link.state()
        link.close()
        link.state()
        assertEquals(2, ac.connections)
    }
}

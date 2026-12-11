package app.tvremote.lan

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Byte-for-byte checks against msmart-ng 2026.11.1. The expected bytes were produced by running msmart-ng's
 * own encoder with the same inputs (fixed time, fixed random padding), and the state frames are from its tests.
 */
class WireTest {
    private fun hex(s: String) = hexToBytes(s)!!

    @Test
    fun queryFrameMatchesMsmart() {
        assertContentEquals(hex("aa21ac00000000000003418100ff03ff00020000000000000000000000000311f463"), AcFrames.query(0x11))
    }

    @Test
    fun toggleDisplayFrameMatchesMsmart() {
        assertContentEquals(hex("aa21ac00000000000003410200ff020002000000000000000000000000000031a019"), AcFrames.toggleDisplay(0x31, beep = false))
        assertContentEquals(hex("aa21ac00000000000003414200ff0200020000000000000000000000000000315821"), AcFrames.toggleDisplay(0x31, beep = true))
    }

    @Test
    fun setFrameMatchesMsmart() {
        val state = AcFrames.parseState(hex("aa23ac00000000000303c00145660000003c0010045c6b20000000000000000000020d79"))!!.copy(
            power = true, target = 24.5, mode = AcMode.COOL, fan = AcFan.AUTO, swing = AcSwing.VERTICAL,
            eco = false, turbo = false, sleep = false, fahrenheit = false, purifier = false, followMe = false,
            freezeProtection = false, auxHeat = false, independentAuxHeat = false, targetHumidity = 40,
        )
        assertContentEquals(
            hex("aa24ac00000000000002400358667f7f003c00000000000000000000002800000000219f0b"),
            AcFrames.set(state, 0x21, beep = false),
        )
    }

    @Test
    fun readsStateResponses() {
        // msmart-ng test_message_v3
        val v3 = AcFrames.parseState(hex("aa23ac00000000000303c00145660000003c0010045c6b20000000000000000000020d79"))!!
        assertEquals(21.0, v3.target)
        assertEquals(21.0, v3.indoor)
        assertEquals(28.5, v3.outdoor)
        assertTrue(v3.power)
        // msmart-ng test_message_v2: no outdoor sensor
        val v2 = AcFrames.parseState(hex("aa22ac00000000000303c0014566000000300010045eff00000000000000000069fdb9"))!!
        assertEquals(21.0, v2.target)
        assertEquals(22.0, v2.indoor)
        assertNull(v2.outdoor)
        // msmart-ng test_message_checksum: checksum in place of the CRC, and short
        val short = AcFrames.parseState(hex("aa1eac00000000000003c0004b1e7f7f000000000069630000000000000d33"))!!
        assertEquals(27.0, short.target)
        assertEquals(27.5, short.indoor)
        assertEquals(24.5, short.outdoor)
        assertNull(short.targetHumidity)
    }

    @Test
    fun rejectsADamagedFrame() {
        val frame = hex("aa23ac00000000000303c00145660000003c0010045c6b20000000000000000000020d79")
        frame[12] = 0x12
        assertFailsWith<AcException> { AcFrames.parseState(frame) }
    }

    @Test
    fun timestampIsUtcDigits() {
        // 2026-12-09 10:11:12.34 UTC
        assertContentEquals(byteArrayOf(34, 12, 11, 10, 9, 12, 26, 20), V2.timestamp(1_796_811_072_340))
    }

    @Test
    fun v2PacketMatchesMsmart() {
        val frame = hex("aa23ac00000000000303c00145660000003c0010045c6b20000000000000000000020d79")
        val packet = V2.encode(0x123456785672, frame, 1_796_811_072_340)
        assertContentEquals(hex(V2_PACKET), packet)
        assertContentEquals(frame, V2.decode(packet))
    }

    @Test
    fun v3HandshakeAndEncryptionMatchMsmart() {
        val v3 = V3 { ByteArray(it) }
        assertContentEquals(
            hex("8370004020000000") + ByteArray(64) { it.toByte() },
            v3.handshakeRequest(ByteArray(64) { it.toByte() }),
        )
        v3.finishHandshake(hex(HANDSHAKE_ANSWER), ByteArray(32) { (100 + it).toByte() })
        assertContentEquals(hex(ENCRYPTED_REQUEST), v3.encrypt(hex(V2_PACKET)))
        assertContentEquals(hex(V2_PACKET), v3.decrypt(hex(ENCRYPTED_ANSWER)))
    }

    @Test
    fun wrongKeyIsRejected() {
        val v3 = V3()
        v3.handshakeRequest(ByteArray(64))
        val e = assertFailsWith<AcException> { v3.finishHandshake(hex(HANDSHAKE_ANSWER), ByteArray(32) { 1 }) }
        assertEquals(AcException.Kind.KeyRejected, e.kind)
    }

    @Test
    fun splitsPacketsAcrossReads() {
        val v3 = V3()
        val a = hex(HANDSHAKE_ANSWER)
        val b = hex(ENCRYPTED_ANSWER)
        val stream = byteArrayOf(1, 2) + a + b
        assertEquals(0, v3.feed(stream.copyOf(30)).size)
        val got = v3.feed(stream.copyOfRange(30, 100)) + v3.feed(stream.copyOfRange(100, stream.size))
        assertEquals(2, got.size)
        assertContentEquals(a, got[0])
        assertContentEquals(b, got[1])
    }

    @Test
    fun readsADiscoveryAnswer() {
        val info = assertNotNull(AcDiscovery.parse("192.168.0.109", hex(DISCOVERY_ANSWER)))
        assertEquals(AcInfo("192.168.0.109", 6444, 0x123456785672, 3, 0xAC, "000000P0000000Q1F0A1B2C3D4E5F600", "net_ac_5672"), info)
        assertNull(AcDiscovery.parse("192.168.0.2", byteArrayOf(1, 2, 3)))
        assertEquals(72, AcDiscovery.request.size)
    }

    @Test
    fun readsPastedHex() {
        assertContentEquals(byteArrayOf(0x0A, 0xFF.toByte()), hexToBytes(" 0x0a ff\n"))
        assertNull(hexToBytes("abc"))
        assertNull(hexToBytes("zz"))
    }

    private companion object {
        const val V2_PACKET = "5a5a01116800200000000000220c0b0a090c1a1472567856341200000000000000000000000000003e99f93bb0cf9ffa100cb24dbae78386789496f9d23a2242e9a39c63a0a737747541c7215fb586924d7ac9456b3a444bebfd781576b4290606e82a0c671f4b21"
        const val HANDSHAKE_ANSWER = "83700040200100000c1cba9870237cf6981ff72031d08c488a310e366de85d0a0f59e197335ab584ddaa3357f98f1e5186c4317959832aeb4f616ef44b38bb7279ec89836b2873e5"
        const val ENCRYPTED_REQUEST = "8370008e2066b54c912cbbac6d5ae1ef641f7d8f70d5a874106c4c930205a330ad8b4fd05aec0f89d1fc86eb501f292d54101f3ec58cec174d298ef02ffa2df2cd207a1039af27ddc8df6c5f8158cb5a60f727516b05b9b454e235198f8263f3d05e1cef2f4ac78b1fec4f39d5f2da6d5be64ca1a8e9baebb972beb518b89975f714bf32fafdcb4c12732fd9e53dbb6beff706c6dc47"
        const val ENCRYPTED_ANSWER = "8370008e2063ed74fe78a594c7d2238195196bf29c3e84c0d47cd61f7d64cfe13f0dc41fc35c5bace380dcb62474f14828995836ad4929f4e7d8624261df5badbc8f42b32d96b80f0103db812bc429a153bb09e7b79dc7775c582f6f634af15d96df11ffe5e661b3d27f0094e86c2954f85eb5cddfa4f8bfb1a914a42cb58feb67d9252f39f212aeba548d6f45aaab258520d4565edf"
        const val DISCOVERY_ANSWER = "83700000000000005a5a00000000000000000000000000000000000072567856341200000000000000000000000000006964d74f80a0d29f8308b5bc52f2477d9ea8dbce4566756558c2580d6e9cf3fde411ac9d995a662327d77e2e83ef8cec49092c8bacd3018c7e1e68bcdbc5def70ebd910a22f5c8d6b4fe382cea5b4fe50000000000000000000000000000000000000000000000000000000000000000"
    }
}

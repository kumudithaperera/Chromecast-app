package app.tvremote.atv

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WireTest {

    @Test
    fun keyMessageMatchesProtobufEncoding() {
        // RemoteMessage{remote_key_inject{key_code: 19, direction: SHORT}}
        assertContentEquals(byteArrayOf(0x52, 0x04, 0x08, 0x13, 0x10, 0x03), RemoteMessages.key(Keys.DPAD_UP))
    }

    @Test
    fun negativeInt32AndNestedMessagesDecode() {
        val msg = ProtoMessage.parse(ProtoWriter().int(1, -5).message(2) { string(3, "hi") }.toByteArray())
        assertEquals(-5, msg.int(1))
        assertEquals("hi", msg.message(2)?.string(3))
    }

    @Test
    fun tvStringsAreCut() {
        val msg = ProtoMessage.parse(ProtoWriter().string(1, "x".repeat(5000)).toByteArray())
        assertEquals(ProtoMessage.MAX_STRING, msg.string(1)!!.length)
    }

    @Test
    fun truncatedAndOverlongFieldsAreRejected() {
        assertFailsWith<ProtocolException> { ProtoMessage.parse(byteArrayOf(0x08)) }
        assertFailsWith<ProtocolException> { ProtoMessage.parse(byteArrayOf(0x0A, 0x05, 1)) }
        assertFailsWith<ProtocolException> { ProtoMessage.parse(byteArrayOf(0x08) + ByteArray(11) { 0xFF.toByte() }) }
    }

    /** Feeds [bytes] to a [FrameReader] [chunk] bytes at a time. */
    private fun reader(bytes: ByteArray, chunk: Int) = FrameReader(object : Transport {
        var pos = 0
        override val peerCertificate = ByteArray(0)
        override suspend fun read(): ByteArray? {
            if (pos >= bytes.size) return null
            val end = minOf(bytes.size, pos + chunk)
            return bytes.copyOfRange(pos, end).also { pos = end }
        }
        override fun send(bytes: ByteArray) = Unit
        override fun close() = Unit
    })

    @Test
    fun framingRoundTripAcrossChunks() = runBlocking<Unit> {
        val big = ByteArray(300) { it.toByte() }
        val stream = Framing.frame(byteArrayOf(1, 2, 3)) + Framing.frame(big)
        for (chunk in listOf(1, 2, 7, stream.size)) {
            val r = reader(stream, chunk)
            assertContentEquals(byteArrayOf(1, 2, 3), r.next())
            assertContentEquals(big, r.next())
            assertNull(r.next())
        }
    }

    @Test
    fun framingLimits() = runBlocking<Unit> {
        // A length over 1 MiB is refused before reading the body.
        val huge = Bytes().apply { ProtoWriter.writeRawVarint(this, (Framing.MAX_MESSAGE_BYTES + 1).toLong()) }.toByteArray()
        assertFailsWith<ProtocolException> { reader(huge, huge.size).next() }
        // A length prefix longer than 5 bytes.
        assertFailsWith<ProtocolException> { reader(ByteArray(6) { 0x80.toByte() }, 6).next() }
        // More unread data than the buffer allows.
        assertFailsWith<ProtocolException> { reader(byteArrayOf(0x05) + ByteArray(Framing.MAX_BUFFERED_BYTES), Int.MAX_VALUE).next() }
        // Closed in the middle of a message.
        assertFailsWith<TransportException> { reader(byteArrayOf(0x05, 1, 2), 3).let { it.next() } }
    }

    // ---- pairing secret, checked against Python's androidtvremote2 formula ----

    @Test
    fun pairingSecretMatchesPythonReference() {
        val client = RsaPublicKey.fromPkcs1(testKeyPkcs1(12345))
        val server = RsaPublicKey.fromPkcs1(testKeyPkcs1(999))
        // From python3: hashlib.sha256(...) over the same numbers, nonce ABCD.
        val expected = "840af94ccad149156fac75666702b4bc3937302daa56d3e796fd8cee7bac2389"
        assertEquals(expected, PairingSecret.compute(client, server, "84abcd")!!.toHex())
        assertNull(PairingSecret.compute(client, server, "85ABCD"), "wrong check byte must be caught locally")
    }

    @Test
    fun pkcs1Limits() {
        val e = Der.integer(byteArrayOf(1, 0, 1))
        assertFailsWith<ProtocolException> { RsaPublicKey.fromPkcs1(Der.seq(Der.integer(byteArrayOf(0) + ByteArray(513) { 1 }), e)) }
        assertFailsWith<ProtocolException> { RsaPublicKey.fromPkcs1(Der.seq(Der.integer(byteArrayOf(1)), Der.integer(ByteArray(9) { 1 }))) }
        assertFailsWith<ProtocolException> { RsaPublicKey.fromPkcs1(Der.seq(Der.integer(byteArrayOf(0)), e)) }
        assertFailsWith<ProtocolException> { RsaPublicKey.fromPkcs1(byteArrayOf(0x30, 0x05, 0x02)) }
        assertFailsWith<ProtocolException> { RsaPublicKey.fromPkcs1(testKeyPkcs1(1) + 0) }
        // A leading sign byte is not part of the number.
        assertEquals(256, RsaPublicKey.fromPkcs1(testKeyPkcs1(1)).modulus.size)
    }

    @Test
    fun certificateCarriesTheKeyItWasBuiltFor() {
        val key = RsaPublicKey.fromCertificate(testCertificate(4242))
        val expected = RsaPublicKey.fromPkcs1(testKeyPkcs1(4242))
        assertContentEquals(expected.modulus, key.modulus)
        assertContentEquals(expected.exponent, key.exponent)
    }

    @Test
    fun utcTimeFormat() {
        assertEquals("700101000000Z", ClientCertificate.utcTime(0).copyOfRange(2, 15).decodeToString())
        // 2026-12-08T10:20:30Z
        assertEquals("261208102030Z", ClientCertificate.utcTime(1_796_725_230_000).copyOfRange(2, 15).decodeToString())
        // 2000-02-29T23:59:59Z, a leap day.
        assertEquals("000229235959Z", ClientCertificate.utcTime(951_868_799_000).copyOfRange(2, 15).decodeToString())
    }

    @Test
    fun fingerprintIsLowercaseSha256() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", fingerprint(ByteArray(0)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", fingerprint("abc".encodeToByteArray()))
    }

    @Test
    fun volumeControlFlagFollowsWhatTheTvSends() {
        fun volume(build: ProtoWriter.() -> Unit) = ProtoMessage.parse(ProtoWriter().apply(build).toByteArray())
        // A Chromecast with Google TV, HDMI-CEC volume control off: no level, no maximum, field 4 = 0.
        assertFalse(volumeControlAvailable(volume { int(1, 23); int(2, 9); string(3, "chromecast"); int(4, 0) }))
        // The same Chromecast with it switched on.
        assertTrue(volumeControlAvailable(volume { int(1, 23); int(2, 9); string(3, "chromecast"); int(4, 1) }))
        // A TV that reports its own level and maximum.
        assertTrue(volumeControlAvailable(volume { int(6, 100); int(7, 30); bool(8, false) }))
    }
}

class Ipv4Test {
    @Test
    fun onlyPlainDottedIpv4IsAccepted() {
        assertEquals("192.168.0.176", parseIpv4(" 192.168.0.176 "))
        assertEquals("0.0.0.0", parseIpv4("0.0.0.0"))
        for (bad in listOf("", "192.168.0", "192.168.0.256", "192.168.0.01", "tv.local", "1.2.3.4.5", "1.2.3.-4", "::1", "1.2.3.4 x")) {
            assertNull(parseIpv4(bad), bad)
        }
    }
}

package app.tvremote.lan

import kotlinx.coroutines.channels.Channel
import kotlin.math.floor

/**
 * A pretend V3 Midea AC behind an in-memory connection. It plays the device's side of the protocol
 * independently of [V3] (its own framing and AES calls), so a mistake in the client's encoder shows up as a
 * failed exchange rather than cancelling out.
 */
internal class FakeAc(
    private val token: ByteArray = ByteArray(64) { it.toByte() },
    private val key: ByteArray = ByteArray(32) { (100 + it).toByte() },
    private val deviceId: Long = 0x123456785672,
) : LanConnector {
    var power = false
    var target = 24.0
    var mode = AcMode.COOL
    var fan = AcFan.AUTO
    var swing = AcSwing.OFF
    var indoor = 22.5
    var displayOn = true

    var reachable = true
    /** Ignores commands (but still answers the handshake). */
    var silent = false
    /** Sends each answer in two pieces. */
    var chunked = false
    /** Sends an unrequested non-state message before each answer. */
    var chatter = false

    var connections = 0
        private set
    var commands = 0
        private set
    var lastBeep: Boolean? = null
        private set

    private val secret = ByteArray(32) { (200 + it).toByte() }

    override suspend fun connect(host: String, port: Int): LanSocket {
        if (!reachable) throw AcException(AcException.Kind.Unreachable, "no route")
        connections++
        return Socket()
    }

    private inner class Socket : LanSocket {
        private val toPhone = Channel<ByteArray>(Channel.UNLIMITED)
        private var sessionKey: ByteArray? = null

        override suspend fun read(): ByteArray? = toPhone.receiveCatching().getOrNull()

        override suspend fun write(bytes: ByteArray) {
            check(bytes.u(0) == 0x83 && bytes.u(1) == 0x70 && bytes.u(4) == 0x20) { "not a V3 packet" }
            when (bytes.u(5) and 0xF) {
                0x0 -> handshake(bytes.copyOfRange(8, bytes.size))
                0x6 -> command(bytes)
                else -> error("unexpected type")
            }
        }

        override fun close() {
            toPhone.close()
        }

        private fun handshake(sentToken: ByteArray) {
            if (!sentToken.contentEquals(token)) {
                send(header(0, 0xF) + byteArrayOf(0, 0))
                return
            }
            sessionKey = xor(secret, key)
            send(header(64, 0x1) + byteArrayOf(0, 0) + aes(true, true, key, secret) + sha256(secret))
        }

        private fun command(packet: ByteArray) {
            val k = checkNotNull(sessionKey) { "command before handshake" }
            val header = packet.copyOf(6)
            val plain = aes(false, true, k, packet.copyOfRange(6, packet.size - 32))
            check(sha256(header + plain).contentEquals(packet.copyOfRange(packet.size - 32, packet.size))) { "bad V3 signature" }
            val v2 = plain.copyOfRange(2, plain.size - (packet.u(5) shr 4))
            check(getDeviceId(v2) == deviceId) { "wrong device id" }
            val frame = V2.decode(v2)
            commands++
            if (silent) return
            // msmart-ng's toggle-display request: a query frame whose byte 14 is 0x02 (a state query has 0x03).
            if (frame.u(9) == 0x03 && frame.u(14) == 0x02) {
                displayOn = !displayOn
                lastBeep = frame.u(11) and 0x40 != 0
            }
            if (frame.u(9) == 0x02) {
                power = frame.u(11) and 0x01 != 0
                lastBeep = frame.u(11) and 0x40 != 0
                target = (frame.u(12) and 0xF) + 16.0 + if (frame.u(12) and 0x10 != 0) 0.5 else 0.0
                mode = frame.u(12) shr 5
                fan = frame.u(13)
                swing = frame.u(17) and 0xF
            }
            if (chatter) reply(AcFrames.frame(0x05, ByteArray(20).also { it[0] = 0xA0.toByte() }, 0))
            reply(stateFrame())
        }

        private fun reply(frame: ByteArray) {
            val v2 = V2.encode(deviceId, frame, 0)
            val remainder = (v2.size + 2) % 16
            val pad = if (remainder == 0) 0 else 16 - remainder
            val header = header(v2.size + pad + 32, (pad shl 4) or 0x3)
            val payload = byteArrayOf(0, 9) + v2 + ByteArray(pad)
            send(header + aes(true, true, sessionKey!!, payload) + sha256(header + payload))
        }

        private fun send(packet: ByteArray) {
            if (chunked) {
                toPhone.trySend(packet.copyOf(5))
                toPhone.trySend(packet.copyOfRange(5, packet.size))
            } else {
                toPhone.trySend(packet)
            }
        }

        private fun header(size: Int, type: Int) =
            byteArrayOf(0x83.toByte(), 0x70, (size shr 8).toByte(), size.toByte(), 0x20, type.toByte())
    }

    private fun stateFrame(): ByteArray {
        val whole = floor(target).toInt()
        val p = ByteArray(22)
        p[0] = 0xC0.toByte()
        p[1] = if (power) 1 else 0
        p[2] = (((whole - 16) and 0xF) or (if (target > whole) 0x10 else 0) or (mode shl 5)).toByte()
        p[3] = fan.toByte()
        p[7] = swing.toByte()
        p[11] = (indoor * 2 + 50).toInt().toByte()
        p[12] = 0xFF.toByte()
        p[14] = if (displayOn) 0x00 else 0x70
        p[19] = 40
        return AcFrames.frame(0x03, p, 0)
    }

    private fun getDeviceId(v2: ByteArray): Long {
        var v = 0L
        for (i in 0 until 8) v = v or (v2.u(20 + i).toLong() shl (8 * i))
        return v
    }
}

package app.tvremote.lan

import kotlin.random.Random

/**
 * The Midea LAN wire format, following msmart-ng (MIT). A V2 packet (start 0x5A5A) carries one AC frame,
 * AES-128-ECB encrypted with a key every Midea app shares and signed with MD5. A V3 device (start 0x8370)
 * wraps each V2 packet again in AES-256-CBC under a session key agreed in a handshake that needs the
 * device's token and key from Midea's cloud.
 */
internal object V2 {
    private val signKey = "xhdiwjnchekd4d512chdjx5d8e4c394D2D7S".encodeToByteArray()
    private val encKey by lazy { md5(signKey) }

    fun encode(deviceId: Long, frame: ByteArray, nowMillis: Long): ByteArray {
        val encrypted = aes(encrypt = true, cbc = false, key = encKey, data = pkcs7Pad(frame))
        val header = ByteArray(40)
        header[0] = 0x5A
        header[1] = 0x5A
        header[2] = 0x01
        header[3] = 0x11
        putLe(header, 4, 2, (40 + encrypted.size + 16).toLong())
        header[6] = 0x20
        timestamp(nowMillis).copyInto(header, 12)
        putLe(header, 20, 8, deviceId)
        val packet = header + encrypted
        return packet + md5(packet + signKey)
    }

    /** The AC frame inside [packet]. */
    fun decode(packet: ByteArray): ByteArray {
        if (packet.size < 6 || packet.u(0) != 0x5A || packet.u(1) != 0x5A) throw AcException(AcException.Kind.Protocol, "not a V2 packet")
        val length = packet.u(4) or (packet.u(5) shl 8)
        if (length < 40 + 16 + 16 || packet.size < length) throw AcException(AcException.Kind.Protocol, "short V2 packet")
        val body = packet.copyOf(length - 16)
        if (!md5(body + signKey).contentEquals(packet.copyOfRange(length - 16, length))) {
            throw AcException(AcException.Kind.Protocol, "V2 signature")
        }
        return decrypt(body.copyOfRange(40, body.size))
    }

    fun decrypt(data: ByteArray): ByteArray {
        if (data.isEmpty() || data.size % 16 != 0) throw AcException(AcException.Kind.Protocol, "V2 payload size")
        return pkcs7Unpad(aes(encrypt = false, cbc = false, key = encKey, data = data))
    }

    /** Eight bytes, least significant first: hundredths, second, minute, hour, day, month, year % 100, year / 100 (UTC). */
    internal fun timestamp(nowMillis: Long): ByteArray {
        val days = nowMillis.floorDiv(86_400_000L)
        val ms = nowMillis.mod(86_400_000L)
        // Days since 1970-01-01 to a civil date (Howard Hinnant's algorithm).
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        return byteArrayOf(
            ((ms % 1000) / 10).toByte(),
            ((ms / 1000) % 60).toByte(),
            ((ms / 60_000) % 60).toByte(),
            (ms / 3_600_000).toByte(),
            day.toByte(),
            month.toByte(),
            (year % 100).toByte(),
            (year / 100).toByte(),
        )
    }
}

/** One V3 connection's framing and session key. */
internal class V3(private val padding: (Int) -> ByteArray = { Random.nextBytes(it) }) {
    private var packetId = 0
    private var sessionKey: ByteArray? = null
    private val buffer = ArrayList<Byte>()

    val authenticated get() = sessionKey != null

    fun handshakeRequest(token: ByteArray): ByteArray = header(token.size, TYPE_HANDSHAKE_REQUEST) + nextId() + token

    /** Derives the session key from the device's handshake answer. Throws [AcException.Kind.KeyRejected] when the key doesn't fit. */
    fun finishHandshake(packet: ByteArray, key: ByteArray) {
        when (packet.u(5) and 0xF) {
            TYPE_HANDSHAKE_RESPONSE -> Unit
            TYPE_ERROR -> throw AcException(AcException.Kind.KeyRejected, "the AC refused the token")
            else -> throw AcException(AcException.Kind.Protocol, "expected a handshake answer")
        }
        val data = packet.copyOfRange(8, packet.size)
        if (data.size != 64 || key.size != 32) throw AcException(AcException.Kind.KeyRejected, "handshake size")
        val plain = aes(encrypt = false, cbc = true, key = key, data = data.copyOf(32))
        if (!sha256(plain).contentEquals(data.copyOfRange(32, 64))) throw AcException(AcException.Kind.KeyRejected, "the key does not match this AC")
        sessionKey = xor(plain, key)
    }

    fun encrypt(data: ByteArray): ByteArray {
        val key = sessionKey ?: error("handshake first")
        val remainder = (data.size + 2) % 16
        val pad = if (remainder == 0) 0 else 16 - remainder
        val header = header(data.size + pad + 32, (pad shl 4) or TYPE_ENCRYPTED_REQUEST)
        val payload = nextId() + data + padding(pad)
        return header + aes(encrypt = true, cbc = true, key = key, data = payload) + sha256(header + payload)
    }

    /** The V2 packet inside an encrypted answer. */
    fun decrypt(packet: ByteArray): ByteArray {
        val key = sessionKey ?: error("handshake first")
        when (packet.u(5) and 0xF) {
            TYPE_ENCRYPTED_RESPONSE -> Unit
            TYPE_ERROR -> throw AcException(AcException.Kind.Protocol, "the AC sent an error packet")
            else -> throw AcException(AcException.Kind.Protocol, "unexpected packet type")
        }
        val header = packet.copyOf(6)
        val body = packet.copyOfRange(6, packet.size - 32)
        if (body.isEmpty() || body.size % 16 != 0) throw AcException(AcException.Kind.Protocol, "V3 payload size")
        val plain = aes(encrypt = false, cbc = true, key = key, data = body)
        if (!sha256(header + plain).contentEquals(packet.copyOfRange(packet.size - 32, packet.size))) {
            throw AcException(AcException.Kind.Protocol, "V3 signature")
        }
        val pad = packet.u(5) shr 4
        return plain.copyOfRange(2, plain.size - pad)
    }

    /** Adds bytes read from the socket and returns every whole packet now available. */
    fun feed(bytes: ByteArray): List<ByteArray> {
        buffer.addAll(bytes.asList())
        val out = ArrayList<ByteArray>()
        while (true) {
            var start = 0
            while (start + 1 < buffer.size && !(buffer[start] == 0x83.toByte() && buffer[start + 1] == 0x70.toByte())) start++
            if (start > 0) buffer.subList(0, start).clear()
            if (buffer.size < 6) return out
            val total = (((buffer[2].toInt() and 0xFF) shl 8) or (buffer[3].toInt() and 0xFF)) + 8
            if (buffer.size < total) return out
            out += buffer.subList(0, total).toByteArray()
            buffer.subList(0, total).clear()
        }
    }

    private fun header(size: Int, typeByte: Int) = byteArrayOf(0x83.toByte(), 0x70, (size shr 8).toByte(), size.toByte(), 0x20, typeByte.toByte())

    private fun nextId(): ByteArray {
        val id = packetId
        packetId = (packetId + 1) and 0xFFF
        return byteArrayOf((id shr 8).toByte(), id.toByte())
    }

    private companion object {
        const val TYPE_HANDSHAKE_REQUEST = 0x0
        const val TYPE_HANDSHAKE_RESPONSE = 0x1
        const val TYPE_ENCRYPTED_RESPONSE = 0x3
        const val TYPE_ENCRYPTED_REQUEST = 0x6
        const val TYPE_ERROR = 0xF
    }
}

/** A Midea device that answered a discovery message. */
data class AcInfo(
    val host: String,
    val port: Int,
    /** The device id: msmart-ng prints it, and every packet to the device carries it. */
    val id: Long,
    /** 2 needs no key; 3 needs the token and key. */
    val version: Int,
    /** 0xAC for an air conditioner. */
    val type: Int,
    val serial: String,
    /** Like "net_ac_5672". */
    val name: String,
)

object AcDiscovery {
    /** UDP ports a Midea device listens on for [request]. Send to each, as a broadcast or to one address. */
    val ports = listOf(6445, 20086)

    /** The fixed discovery message every Midea app sends. */
    val request: ByteArray = hexToBytes(
        "5a5a0111480092000000000000000000000000000000000000000000000000000000000000000000" +
            "7f75bd6b3e4f8b762e849c6e578d6590036e9d4342a50f1f569eb8ec918e92e5",
    )!!

    /** Reads a device's answer to [request] that arrived from [fromHost]. Null when it isn't a Midea answer. */
    fun parse(fromHost: String, reply: ByteArray): AcInfo? = runCatching {
        val version = when {
            reply.size > 2 && reply.u(0) == 0x5A && reply.u(1) == 0x5A -> 2
            reply.size > 2 && reply.u(0) == 0x83 && reply.u(1) == 0x70 -> 3
            else -> return null
        }
        val v2 = if (version == 3) reply.copyOfRange(8, reply.size - 16) else reply
        val id = getLe(v2, 20, 6)
        val info = V2.decrypt(v2.copyOfRange(40, v2.size - 16))
        val nameLength = info.u(40)
        val name = info.copyOfRange(41, 41 + nameLength).decodeToString()
        AcInfo(
            // The reported address can be stale; the address the answer came from is the one that works.
            host = fromHost,
            port = info.u(4) or (info.u(5) shl 8),
            id = id,
            version = version,
            type = name.split('_')[1].toInt(16),
            serial = info.copyOfRange(8, 40).decodeToString(),
            name = name,
        )
    }.getOrNull()
}

private fun putLe(b: ByteArray, at: Int, size: Int, value: Long) {
    for (i in 0 until size) b[at + i] = (value ushr (8 * i)).toByte()
}

private fun getLe(b: ByteArray, at: Int, size: Int): Long {
    var v = 0L
    for (i in 0 until size) v = v or (b.u(at + i).toLong() shl (8 * i))
    return v
}

package app.tvremote.atv

/** Something on the wire was not what the protocol allows. */
class ProtocolException(message: String) : Exception(message)

/** A growable byte buffer: the common-code stand-in for ByteArrayOutputStream. */
internal class Bytes(capacity: Int = 32) {
    private var buf = ByteArray(capacity)
    var size = 0
        private set

    fun write(b: Int) {
        ensure(1)
        buf[size++] = b.toByte()
    }

    fun write(bytes: ByteArray, from: Int = 0, to: Int = bytes.size) {
        val n = to - from
        ensure(n)
        bytes.copyInto(buf, size, from, to)
        size += n
    }

    fun toByteArray(): ByteArray = buf.copyOf(size)

    /** Drops the first [n] bytes. */
    fun discard(n: Int) {
        buf.copyInto(buf, 0, n, size)
        size -= n
    }

    operator fun get(i: Int): Byte = buf[i]

    fun slice(from: Int, to: Int): ByteArray = buf.copyOfRange(from, to)

    private fun ensure(extra: Int) {
        if (size + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + extra))
    }
}

/**
 * Minimal protobuf encoder. The TV protocol only uses varints, strings,
 * bytes and nested messages, so a full protobuf runtime isn't needed.
 */
class ProtoWriter {
    private val out = Bytes()

    fun varint(field: Int, value: Long): ProtoWriter {
        tag(field, WIRE_VARINT)
        writeRawVarint(out, value)
        return this
    }

    /** int32 fields: negative values sign-extend to 10 bytes, as protobuf requires. */
    fun int(field: Int, value: Int): ProtoWriter = varint(field, value.toLong())

    fun bool(field: Int, value: Boolean): ProtoWriter = varint(field, if (value) 1 else 0)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        tag(field, WIRE_LEN)
        writeRawVarint(out, value.size.toLong())
        out.write(value)
        return this
    }

    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.encodeToByteArray())

    fun message(field: Int, block: ProtoWriter.() -> Unit): ProtoWriter =
        bytes(field, ProtoWriter().apply(block).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wire: Int) = writeRawVarint(out, ((field shl 3) or wire).toLong())

    companion object {
        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LEN = 2
        const val WIRE_FIXED32 = 5

        internal fun writeRawVarint(out: Bytes, value: Long) {
            var v = value
            while (true) {
                if (v and 0x7FL.inv() == 0L) {
                    out.write(v.toInt())
                    return
                }
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
        }
    }
}

/** Decoded protobuf message: field number to the values seen for it, in order. */
class ProtoMessage private constructor(private val fields: Map<Int, List<Any>>) {

    fun has(field: Int): Boolean = fields.containsKey(field)

    fun long(field: Int, default: Long = 0L): Long = (fields[field]?.lastOrNull() as? Long) ?: default

    fun int(field: Int, default: Int = 0): Int = (fields[field]?.lastOrNull() as? Long)?.toInt() ?: default

    fun bool(field: Int): Boolean = long(field) != 0L

    fun bytes(field: Int): ByteArray? = fields[field]?.lastOrNull() as? ByteArray

    /** Strings come from the TV, so they are cut to [MAX_STRING] characters. */
    fun string(field: Int): String? = bytes(field)?.decodeToString()?.take(MAX_STRING)

    fun message(field: Int): ProtoMessage? = bytes(field)?.let { parse(it) }

    val fieldNumbers: Set<Int> get() = fields.keys

    companion object {
        const val MAX_STRING = 200

        fun parse(data: ByteArray): ProtoMessage {
            val fields = LinkedHashMap<Int, MutableList<Any>>()
            var pos = 0

            fun readVarint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    if (pos >= data.size) throw ProtocolException("Truncated varint")
                    val b = data[pos++].toInt() and 0xFF
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                    if (shift >= 64) throw ProtocolException("Varint too long")
                }
            }

            fun take(n: Long): ByteArray {
                if (n < 0 || n > data.size - pos) throw ProtocolException("Truncated field")
                val slice = data.copyOfRange(pos, pos + n.toInt())
                pos += n.toInt()
                return slice
            }

            while (pos < data.size) {
                val key = readVarint()
                val field = (key ushr 3).toInt()
                val value: Any = when ((key and 0x7).toInt()) {
                    ProtoWriter.WIRE_VARINT -> readVarint()
                    ProtoWriter.WIRE_LEN -> take(readVarint())
                    ProtoWriter.WIRE_FIXED64 -> take(8)
                    ProtoWriter.WIRE_FIXED32 -> take(4)
                    else -> throw ProtocolException("Unsupported wire type in key $key")
                }
                fields.getOrPut(field) { mutableListOf() }.add(value)
            }
            return ProtoMessage(fields)
        }
    }
}

/** Messages on the wire are prefixed with their length as a varint. */
object Framing {
    const val MAX_MESSAGE_BYTES = 1 shl 20

    /** Unread bytes a [FrameReader] may hold before it gives up on the peer. */
    const val MAX_BUFFERED_BYTES = 2 shl 20

    fun frame(message: ByteArray): ByteArray {
        val buf = Bytes(message.size + 5)
        ProtoWriter.writeRawVarint(buf, message.size.toLong())
        buf.write(message)
        return buf.toByteArray()
    }
}

/** Splits the byte stream from a [Transport] into length-prefixed messages. */
class FrameReader(private val transport: Transport) {
    private val buf = Bytes(256)

    /** The next message, or null when the peer closed the connection cleanly between messages. */
    suspend fun next(): ByteArray? {
        while (true) {
            parse()?.let { return it }
            val chunk = transport.read()
            if (chunk == null) {
                if (buf.size == 0) return null
                throw TransportException(TransportException.Kind.Failed, "Connection closed inside a message")
            }
            if (buf.size + chunk.size > Framing.MAX_BUFFERED_BYTES) throw ProtocolException("Too much unread data")
            buf.write(chunk)
        }
    }

    private fun parse(): ByteArray? {
        var length = 0L
        var shift = 0
        var pos = 0
        while (true) {
            if (pos >= buf.size) return null
            val b = buf[pos++].toInt() and 0xFF
            length = length or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift >= 35) throw ProtocolException("Length prefix too long")
        }
        if (length > Framing.MAX_MESSAGE_BYTES) throw ProtocolException("Message too large: $length bytes")
        val end = pos + length.toInt()
        if (end > buf.size) return null
        val message = buf.slice(pos, end)
        buf.discard(end)
        return message
    }
}

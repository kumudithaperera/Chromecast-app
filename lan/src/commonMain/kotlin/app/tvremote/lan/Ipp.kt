package app.tvremote.lan

/** What went wrong talking to a printer. */
class PrinterException(val kind: Kind, message: String? = null) : Exception(message ?: kind.name) {
    enum class Kind {
        /** Nothing answered at that address, or the connection dropped. */
        Unreachable,

        /** Something answered, but not with IPP this app can read. */
        Protocol,

        /** The printer understood and said no (for example, the job had already finished). */
        Refused,
    }
}

/** One attribute of an IPP request, ready to write. */
internal class IppAttr(val tag: Int, val name: String, val values: List<ByteArray>)

internal fun ippKeyword(name: String, vararg values: String) = IppAttr(0x44, name, values.map { it.encodeToByteArray() })

internal fun ippInteger(name: String, value: Int) = IppAttr(0x21, name, listOf(int32(value)))

internal fun ippBoolean(name: String, value: Boolean) = IppAttr(0x22, name, listOf(byteArrayOf(if (value) 1 else 0)))

internal fun ippUri(name: String, value: String) = IppAttr(0x45, name, listOf(value.encodeToByteArray()))

internal fun ippName(name: String, value: String) = IppAttr(0x42, name, listOf(value.encodeToByteArray()))

internal fun ippMime(name: String, value: String) = IppAttr(0x49, name, listOf(value.encodeToByteArray()))

internal fun ippEnum(name: String, value: Int) = IppAttr(0x23, name, listOf(int32(value)))

private fun int32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

/** The attributes of one group in a response. Repeated attributes keep every value. */
internal class IppGroup(val tag: Int, val attributes: Map<String, List<Any>>) {
    fun int(name: String): Int? = attributes[name]?.firstOrNull() as? Int
    fun bool(name: String): Boolean? = attributes[name]?.firstOrNull() as? Boolean
    fun text(name: String): String? = attributes[name]?.firstOrNull() as? String
    fun texts(name: String): List<String> = attributes[name].orEmpty().filterIsInstance<String>()
}

/** [end] is where the message ends in the bytes it was read from; a request's document data follows it. */
internal class IppResponse(val status: Int, val groups: List<IppGroup>, val end: Int = 0) {
    fun groups(tag: Int): List<IppGroup> = groups.filter { it.tag == tag }
}

/** Internet Printing Protocol 1.1 (RFC 8010): just the pieces the printer screens need. */
internal object Ipp {
    const val PRINT_JOB = 0x0002
    const val CREATE_JOB = 0x0005
    const val SEND_DOCUMENT = 0x0006
    const val CANCEL_JOB = 0x0008
    const val GET_JOBS = 0x000A
    const val GET_PRINTER_ATTRIBUTES = 0x000B

    const val OPERATION_GROUP = 0x01
    const val JOB_GROUP = 0x02
    const val PRINTER_GROUP = 0x04

    /** Success, including "ok but some attributes were ignored". */
    fun succeeded(status: Int) = status in 0x0000..0x00FF

    /** [job] are the job's own settings (copies, colour...), [data] is the document that follows the message. */
    fun request(
        operation: Int,
        requestId: Int,
        printerUri: String,
        user: String,
        extra: List<IppAttr>,
        job: List<IppAttr> = emptyList(),
        data: ByteArray = ByteArray(0),
    ): ByteArray {
        val out = ByteWriter()
        out.u8(1)
        out.u8(1)
        out.u16(operation)
        out.u32(requestId)
        out.u8(OPERATION_GROUP)
        write(out, IppAttr(0x47, "attributes-charset", listOf("utf-8".encodeToByteArray())))
        write(out, IppAttr(0x48, "attributes-natural-language", listOf("en".encodeToByteArray())))
        write(out, ippUri("printer-uri", printerUri))
        write(out, ippName("requesting-user-name", user))
        extra.forEach { write(out, it) }
        if (job.isNotEmpty()) {
            out.u8(JOB_GROUP)
            job.forEach { write(out, it) }
        }
        out.u8(0x03)
        out.bytes(data)
        return out.toByteArray()
    }

    /** A response, for the pretend printer in tests. */
    fun response(status: Int, requestId: Int, groups: List<Pair<Int, List<IppAttr>>>): ByteArray {
        val out = ByteWriter()
        out.u8(1)
        out.u8(1)
        out.u16(status)
        out.u32(requestId)
        out.u8(OPERATION_GROUP)
        write(out, IppAttr(0x47, "attributes-charset", listOf("utf-8".encodeToByteArray())))
        write(out, IppAttr(0x48, "attributes-natural-language", listOf("en".encodeToByteArray())))
        groups.forEach { (tag, attrs) ->
            out.u8(tag)
            attrs.forEach { write(out, it) }
        }
        out.u8(0x03)
        return out.toByteArray()
    }

    private fun write(out: ByteWriter, attr: IppAttr) {
        attr.values.forEachIndexed { i, value ->
            out.u8(attr.tag)
            val name = if (i == 0) attr.name.encodeToByteArray() else ByteArray(0)
            out.u16(name.size)
            out.bytes(name)
            out.u16(value.size)
            out.bytes(value)
        }
    }

    /** Reads a response. Values come back as Int, Boolean or String (text, names, keywords, URIs); others as ByteArray. */
    fun parse(data: ByteArray): IppResponse {
        fun bad(why: String): Nothing = throw PrinterException(PrinterException.Kind.Protocol, why)
        if (data.size < 9) bad("short IPP response")
        val status = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        var i = 8
        val groups = mutableListOf<IppGroup>()
        var tag = -1
        var attrs = linkedMapOf<String, MutableList<Any>>()
        var last: MutableList<Any>? = null

        fun u16(at: Int): Int {
            if (at + 2 > data.size) bad("truncated IPP response")
            return ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
        }

        fun flush() {
            if (tag >= 0) groups += IppGroup(tag, attrs)
            attrs = linkedMapOf()
            last = null
        }

        while (true) {
            if (i >= data.size) bad("IPP response has no end")
            val t = data[i].toInt() and 0xFF
            i++
            if (t == 0x03) {
                flush()
                return IppResponse(status, groups, i)
            }
            if (t <= 0x0F) {
                flush()
                tag = t
                continue
            }
            val nameLength = u16(i)
            i += 2
            if (i + nameLength > data.size) bad("truncated IPP response")
            val name = data.decodeToString(i, i + nameLength)
            i += nameLength
            val valueLength = u16(i)
            i += 2
            if (i + valueLength > data.size) bad("truncated IPP response")
            val raw = data.copyOfRange(i, i + valueLength)
            i += valueLength
            val value: Any = when (t) {
                0x21, 0x23 -> if (raw.size == 4) raw.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) } else raw
                0x22 -> raw.firstOrNull()?.let { it.toInt() != 0 } ?: false
                0x41, 0x42, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49 -> raw.decodeToString()
                // Text and names that carry a language ("en-us"): a length-prefixed language, then a length-prefixed text.
                0x35, 0x36 -> withLanguage(raw)
                else -> raw
            }
            if (nameLength == 0) {
                last?.add(value) ?: bad("value with no attribute")
            } else {
                last = attrs.getOrPut(name) { mutableListOf() }
                last!!.add(value)
            }
        }
    }
}

private fun withLanguage(raw: ByteArray): Any {
    if (raw.size < 4) return raw
    val language = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
    val at = 2 + language
    if (at + 2 > raw.size) return raw
    val text = ((raw[at].toInt() and 0xFF) shl 8) or (raw[at + 1].toInt() and 0xFF)
    if (at + 2 + text > raw.size) return raw
    return raw.decodeToString(at + 2, at + 2 + text)
}

/** The language-tagged form of [text], as printers send it. For the pretend printer in tests. */
internal fun ippNameWithLanguage(name: String, text: String) =
    IppAttr(0x36, name, listOf(byteArrayOf(0, 5) + "en-us".encodeToByteArray() + byteArrayOf((text.length ushr 8).toByte(), text.length.toByte()) + text.encodeToByteArray()))

private class ByteWriter {
    private var buffer = ByteArray(256)
    private var size = 0

    private fun room(n: Int) {
        if (size + n > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + n))
    }

    fun u8(v: Int) {
        room(1)
        buffer[size++] = v.toByte()
    }

    fun u16(v: Int) {
        u8(v ushr 8)
        u8(v)
    }

    fun u32(v: Int) {
        u16(v ushr 16)
        u16(v)
    }

    fun bytes(b: ByteArray) {
        room(b.size)
        b.copyInto(buffer, size)
        size += b.size
    }

    fun toByteArray() = buffer.copyOf(size)
}

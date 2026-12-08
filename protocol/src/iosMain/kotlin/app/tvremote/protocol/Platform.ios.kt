package app.tvremote.protocol

import kotlin.math.abs
import kotlin.math.floor

private const val HEX = "0123456789ABCDEF"

/** The same output as java.net.URLEncoder with UTF-8, which the TV expects. */
internal actual fun enc(s: String): String {
    val out = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val pair = c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()
        when {
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.*" -> out.append(c)
            c == ' ' -> out.append('+')
            // Java sends "?" for half a surrogate pair, such as a title cut through an emoji.
            c.isSurrogate() && !pair -> out.append("%3F")
            else -> for (b in s.substring(i, if (pair) i + 2 else i + 1).encodeToByteArray()) {
                val v = b.toInt() and 0xFF
                out.append('%').append(HEX[v shr 4]).append(HEX[v and 0xF])
            }
        }
        i += if (pair) 2 else 1
    }
    return out.toString()
}

internal actual fun dec(s: String): String? {
    val out = StringBuilder(s.length)
    val bytes = ByteArray(s.length / 3)
    var i = 0
    while (i < s.length) {
        if (s[i] != '%') {
            out.append(if (s[i] == '+') ' ' else s[i])
            i++
            continue
        }
        // A run of escapes decodes together: one character can take several bytes.
        var n = 0
        while (i < s.length && s[i] == '%') {
            if (i + 2 >= s.length) return null
            val high = s[i + 1].digitToIntOrNull(16) ?: return null
            val low = s[i + 2].digitToIntOrNull(16) ?: return null
            bytes[n++] = (high * 16 + low).toByte()
            i += 3
        }
        out.append(bytes.decodeToString(0, n))
    }
    return out.toString()
}

internal actual fun fixedDecimals(value: Float, places: Int): String {
    if (!value.isFinite()) return value.toString()
    var scale = 1
    repeat(places) { scale *= 10 }
    // Exact in a Double for one or two places, so a tie such as 0.25 rounds up as it does on the JVM.
    val units = floor(abs(value.toDouble()) * scale + 0.5).toLong()
    val sign = if (value.toRawBits() < 0) "-" else ""
    return "$sign${units / scale}.${(units % scale).toString().padStart(places, '0')}"
}

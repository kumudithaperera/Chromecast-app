package app.tvremote.atv.browser

import app.tvremote.atv.Transport
import app.tvremote.protocol.MAX_LINE

class LineTooLongException : Exception("line longer than $MAX_LINE bytes")

/**
 * Splits what [source] delivers into '\n'-terminated UTF-8 lines, like the JVM LineReader,
 * and refuses any line longer than [MAX_LINE] bytes.
 */
class Lines(private val source: Transport) {
    private var chunk = ByteArray(0)
    private var pos = 0
    private val line = ByteArray(MAX_LINE)
    private var len = 0
    private var ended = false

    /** The next line without its '\n' (and a trailing '\r'); null at end of stream. */
    suspend fun next(): String? {
        len = 0
        while (true) {
            if (pos == chunk.size) {
                val more = if (ended) null else source.read()
                if (more == null) {
                    ended = true
                    return if (len == 0) null else text()
                }
                chunk = more
                pos = 0
                continue
            }
            val b = chunk[pos++]
            if (b == '\n'.code.toByte()) return text()
            if (len >= MAX_LINE) throw LineTooLongException()
            line[len++] = b
        }
    }

    private fun text() = line.decodeToString(0, len).trimEnd('\r')
}

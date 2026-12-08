package app.tvremote.atv.browser

import app.tvremote.atv.Transport
import app.tvremote.protocol.MAX_LINE
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LinesTest {
    private fun source(vararg chunks: String) = object : Transport {
        val queue = ArrayDeque(chunks.map { it.encodeToByteArray() })
        override val peerCertificate = ByteArray(0)
        override suspend fun read(): ByteArray? = queue.removeFirstOrNull()
        override fun send(bytes: ByteArray) = Unit
        override fun close() = Unit
    }

    @Test fun splitsAcrossChunksAndTrimsCarriageReturns() = runBlocking {
        val lines = Lines(source("CHAL ab", "cd\r\nOK x", " y\n\nlast"))
        assertEquals("CHAL abcd", lines.next())
        assertEquals("OK x y", lines.next())
        assertEquals("", lines.next())
        assertEquals("last", lines.next())
        assertNull(lines.next())
        assertNull(lines.next())
    }

    @Test fun keepsMultiByteCharactersSplitBetweenChunks() = runBlocking {
        val bytes = "é€\n".encodeToByteArray()
        val t = object : Transport {
            val queue = ArrayDeque(bytes.map { byteArrayOf(it) })
            override val peerCertificate = ByteArray(0)
            override suspend fun read(): ByteArray? = queue.removeFirstOrNull()
            override fun send(bytes: ByteArray) = Unit
            override fun close() = Unit
        }
        assertEquals("é€", Lines(t).next())
    }

    @Test fun acceptsTheLongestLineAndRefusesOneMore() = runBlocking {
        assertEquals(MAX_LINE, Lines(source("a".repeat(MAX_LINE) + "\n")).next()!!.length)
        assertFailsWith<LineTooLongException> { Lines(source("a".repeat(MAX_LINE + 1) + "\n")).next() }
        Unit
    }
}

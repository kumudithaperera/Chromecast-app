package app.tvremote.atv.browser

import app.tvremote.protocol.Command
import app.tvremote.protocol.KeyName
import app.tvremote.protocol.MAX_LINE
import app.tvremote.protocol.formatCommand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TypingTest {
    private val bs = Command.Key(KeyName.BACKSPACE)

    @Test fun typingAtTheEndSendsOnlyTheNewText() {
        assertEquals(listOf(Command.Text("lo")), typingCommands("hel", "hello"))
        assertEquals(listOf(Command.Text("a")), typingCommands("", "a"))
        assertEquals(emptyList(), typingCommands("same", "same"))
    }

    @Test fun deletingSendsBackspaces() {
        assertEquals(listOf(bs, bs), typingCommands("hello", "hel"))
        assertEquals(listOf(bs), typingCommands("a", ""))
    }

    @Test fun aReplacementRedoesTheTail() {
        // Autocorrect "teh" -> "the ": back to "t", then type "he ".
        assertEquals(listOf(bs, bs, Command.Text("he ")), typingCommands("teh", "the "))
        assertEquals(listOf(bs, bs, bs, Command.Text("xyz")), typingCommands("abc", "xyz"))
    }

    @Test fun longTextGoesInChunksTheTvAccepts() {
        val cmds = typingCommands("", "a".repeat(2_500))
        assertEquals(listOf(1_000, 1_000, 500), cmds.map { (it as Command.Text).text.length })
    }

    @Test fun chunksNeverSplitAnEmoji() {
        val text = "a".repeat(999) + "😀" + "b"
        val parts = chunks(text)
        assertEquals(listOf(999, 3), parts.map { it.length })
        assertEquals(text, parts.joinToString(""))
    }

    @Test fun addressIsTrimmedAndCapped() {
        assertEquals(Command.Go("example.com"), addressCommand("  example.com \n"))
        assertNull(addressCommand("   "))
        assertEquals(MAX_ADDRESS, addressCommand("x".repeat(5_000))!!.input.length)
    }

    @Test fun nonLatinTextFitsTheTvsLineLimit() {
        for (text in listOf("漢".repeat(1_200), "😀".repeat(700), "é".repeat(2_000))) {
            val parts = chunks(text)
            assertEquals(text, parts.joinToString(""))
            parts.forEach { assertTrue(formatCommand(Command.Text(it)).encodeToByteArray().size <= MAX_LINE - 1, "${it.length} chars too long") }
        }
    }

    @Test fun nonLatinAddressFitsTheTvsLineLimit() {
        val go = addressCommand("漢".repeat(1_400))!!
        assertTrue(formatCommand(go).encodeToByteArray().size <= MAX_LINE - 1)
        assertTrue(go.input.isNotEmpty() && go.input.all { it == '漢' })
        val emoji = addressCommand("😀".repeat(800))!!
        assertTrue(formatCommand(emoji).encodeToByteArray().size <= MAX_LINE - 1)
        assertEquals(0, emoji.input.length % 2) // no half emoji
    }
}

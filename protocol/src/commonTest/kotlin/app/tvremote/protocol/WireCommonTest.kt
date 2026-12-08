package app.tvremote.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Run on the JVM and on iOS: both ends of the link must write and read the same bytes. */
class WireCommonTest {
    /** [line] is what java.net.URLEncoder produces for [text]. */
    private fun assertText(text: String, line: String) {
        assertEquals(line, formatCommand(Command.Text(text)))
        assertEquals(Command.Text(text), parseCommand(line))
    }

    @Test fun textIsFormEncoded() {
        assertText("a b  c", "T a+b++c")
        assertText("~", "T %7E")
        assertText("100%", "T 100%25")
        assertText("1+1", "T 1%2B1")
        assertText("AZaz09-_.*", "T AZaz09-_.*")
        assertText("a/b?c=d&e#f\n", "T a%2Fb%3Fc%3Dd%26e%23f%0A")
        assertText("é €", "T %C3%A9+%E2%82%AC")
        assertText("hi 😀", "T hi+%F0%9F%98%80")
    }

    @Test fun halfAnEmojiIsSentAsAQuestionMark() {
        assertEquals("T a%3F", formatCommand(Command.Text("a\uD83D")))
        assertEquals("T %3Fa", formatCommand(Command.Text("\uDE00a")))
    }

    @Test fun escapesDecodeInEitherCase() {
        assertEquals(Command.Text("é~"), parseCommand("T %c3%a9%7e"))
    }

    @Test fun badEscapesAreRejected() {
        for (bad in listOf("%", "a%", "%2", "a%2", "%zz", "%2z", "%%41", "%41%", "%41%4", "%-1")) {
            assertNull(parseCommand("T $bad"), bad)
            assertNull(parseCommand("G $bad"), bad)
            assertNull(parseState("STATE $bad ~ 1 0 1 0 ~"), bad)
        }
    }

    @Test fun lengthLimitsHold() {
        assertEquals(Command.Text("a".repeat(1000)), parseCommand("T " + "a".repeat(1000)))
        assertNull(parseCommand("T " + "a".repeat(1001)))
        assertNull(parseCommand("G " + "a".repeat(1501)))
    }

    @Test fun emptyFieldsTravelAsATilde() {
        val line = formatState(BrowserState())
        assertEquals("STATE ~ ~ 1 0 1 0 ~ 0 100 0 1", line)
        assertEquals(BrowserState(), parseState(line))
        val tilde = BrowserState(title = "~")
        assertEquals(tilde, parseState(formatState(tilde)))
    }

    @Test fun decimalsUseADotAndRoundHalfUp() {
        assertEquals("V RATE 0.25", formatCommand(Command.Video(VideoAction.RATE, 0.25f)))
        assertEquals("V RATE 0.75", formatCommand(Command.Video(VideoAction.RATE, 0.75f)))
        assertEquals("V RATE 0.13", formatCommand(Command.Video(VideoAction.RATE, 0.125f)))
        assertEquals("V VOLUME -0.05", formatCommand(Command.Video(VideoAction.VOLUME, -0.05f)))
        assertEquals("M 0.3 -0.3", formatCommand(Command.Move(0.25f, -0.25f)))
        assertEquals("M 0.8 0.2", formatCommand(Command.Move(0.75f, 0.15f)))
        assertEquals("M 2000.0 -0.0", formatCommand(Command.Move(2000f, -0.01f)))
        assertEquals("S 0.0", formatCommand(Command.Scroll(0.04f)))
        assertEquals("VIDEO 0 -1.0 -1.0 0 1.00 0", formatVideo(VideoState()))
    }

    @Test fun timeAgoBoundaries() {
        val now = 10_000_000_000L
        val minute = 60_000L
        val hour = 60 * minute
        val day = 24 * hour
        fun check(expected: String, ageMs: Long) = assertEquals(expected, timeAgo(now, now - ageMs))
        check("just now", minute - 1)
        check("1 min ago", minute)
        check("59 min ago", hour - 1)
        check("1 h ago", hour)
        check("23 h ago", day - 1)
        check("yesterday", day)
        check("yesterday", 2 * day - 1)
        check("2 days ago", 2 * day)
        check("13 days ago", 14 * day - 1)
        check("2 weeks ago", 14 * day)
        check("8 weeks ago", 60 * day - 1)
        check("2 months ago", 60 * day)
    }

    // The regex engine and number formatting differ between the JVM and iOS.
    @Test fun watchNotesReadTheSame() {
        assertEquals("1:02:05", clockText(3725))
        assertEquals("0:07", clockText(7))
        assertEquals(EpisodeGuess("Severance", "S2 E4"), guessEpisode("Severance Season 2 Episode 4 - Watch Online | Site"))
        assertEquals(EpisodeGuess("Dark", "S1 E7"), guessEpisode("Dark 1x07 | Streaming"))
        assertEquals("S2 E4", normalizeEpisode("s02e04"))
        assertEquals("S2 E5", nextEpisode("S2 E4"))
    }
}

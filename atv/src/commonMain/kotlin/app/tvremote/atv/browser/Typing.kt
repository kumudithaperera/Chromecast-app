package app.tvremote.atv.browser

import app.tvremote.protocol.Command
import app.tvremote.protocol.KeyName
import app.tvremote.protocol.MAX_LINE
import app.tvremote.protocol.formatCommand

/** The TV ignores a typed-text line longer than this, so longer text goes in several. */
const val MAX_TYPED_CHUNK = 1000

/** The longest address or search the TV accepts. */
const val MAX_ADDRESS = 1500

/**
 * What to send when the live keyboard's text changes from [old] to [new]: new characters at the end are
 * typed, characters removed from the end are backspaces, and anything else (autocorrect, a paste over a
 * selection) deletes back to where the two differ and types the rest again.
 */
fun typingCommands(old: String, new: String): List<Command> {
    val common = old.commonPrefixWith(new).length
    val out = ArrayList<Command>()
    repeat(old.length - common) { out += Command.Key(KeyName.BACKSPACE) }
    if (new.length > common) chunks(new.substring(common)).mapTo(out) { Command.Text(it) }
    return out
}

/**
 * [text] in pieces of at most [MAX_TYPED_CHUNK] chars whose encoded line also fits the TV's [MAX_LINE]
 * (non-ASCII is percent-encoded, so one character can take up to 12 bytes). Never splits a surrogate pair.
 */
fun chunks(text: String): List<String> {
    val base = lineBytes(Command.Text(""))
    val out = ArrayList<String>()
    var start = 0
    var i = 0
    var bytes = base
    while (i < text.length) {
        val step = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
        val cost = lineBytes(Command.Text(text.substring(i, i + step))) - base
        if (i > start && (i + step - start > MAX_TYPED_CHUNK || bytes + cost > MAX_LINE - 1)) {
            out += text.substring(start, i)
            start = i
            bytes = base
        }
        bytes += cost
        i += step
    }
    if (start < text.length) out += text.substring(start)
    return out
}

/** Bytes the command takes on the wire, without the newline. */
private fun lineBytes(c: Command): Int = formatCommand(c).encodeToByteArray().size

/** The Go command for what was typed in the address bar, or null when there is nothing to send. */
fun addressCommand(typed: String): Command.Go? {
    val t = typed.trim()
    if (t.isEmpty()) return null
    // Cap by characters, then trim whole characters until the encoded line fits the TV's line limit.
    var input = t.take(MAX_ADDRESS).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
    while (lineBytes(Command.Go(input)) > MAX_LINE - 1) {
        input = input.dropLast(if (input.length >= 2 && input.last().isLowSurrogate() && input[input.length - 2].isHighSurrogate()) 2 else 1)
    }
    return Command.Go(input)
}

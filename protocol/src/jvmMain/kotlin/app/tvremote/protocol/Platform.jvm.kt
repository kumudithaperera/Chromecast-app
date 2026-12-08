package app.tvremote.protocol

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

internal actual fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

internal actual fun dec(s: String): String? = try {
    URLDecoder.decode(s, "UTF-8")
} catch (_: IllegalArgumentException) {
    null
}

internal actual fun fixedDecimals(value: Float, places: Int): String = String.format(Locale.ROOT, "%.${places}f", value)

package app.tvremote.protocol

/** HMAC-SHA256 of [message] under [key]. */
internal expect fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray

/** [n] bytes from the platform's secure random source. */
internal expect fun secureRandomBytes(n: Int): ByteArray

/** A uniform secure random number in 0 until [bound]. */
internal expect fun secureRandomInt(bound: Int): Int

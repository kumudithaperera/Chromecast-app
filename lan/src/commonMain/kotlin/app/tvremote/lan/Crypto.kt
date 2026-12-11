package app.tvremote.lan

/**
 * AES without padding, so [data] must be a non-empty multiple of 16 bytes. The key length picks AES-128 or
 * AES-256. CBC always starts from a zero IV, which is what Midea devices use.
 */
internal expect fun aes(encrypt: Boolean, cbc: Boolean, key: ByteArray, data: ByteArray): ByteArray

internal expect fun md5(data: ByteArray): ByteArray

internal expect fun sha256(data: ByteArray): ByteArray

internal fun pkcs7Pad(data: ByteArray): ByteArray {
    val pad = 16 - data.size % 16
    return data + ByteArray(pad) { pad.toByte() }
}

internal fun pkcs7Unpad(data: ByteArray): ByteArray {
    val pad = data.lastOrNull()?.toInt()?.and(0xFF) ?: throw AcException(AcException.Kind.Protocol, "empty block")
    if (pad !in 1..16 || pad > data.size || (data.size - pad until data.size).any { data[it].toInt() and 0xFF != pad }) {
        throw AcException(AcException.Kind.Protocol, "bad padding")
    }
    return data.copyOf(data.size - pad)
}

internal fun xor(a: ByteArray, b: ByteArray): ByteArray = ByteArray(a.size) { (a[it].toInt() xor b[it].toInt()).toByte() }

/** Reads hex as pasted from msmart-ng; spaces and a leading "0x" are allowed. Null when it isn't hex. */
fun hexToBytes(text: String): ByteArray? {
    val clean = text.trim().removePrefix("0x").removePrefix("0X").filterNot { it.isWhitespace() }
    if (clean.isEmpty() || clean.length % 2 != 0) return null
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
    }
}

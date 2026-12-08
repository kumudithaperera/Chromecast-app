package app.tvremote.atv

expect fun sha256(data: ByteArray): ByteArray

internal fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** Lowercase hex SHA-256 of a certificate's DER, as stored in the pin. */
fun fingerprint(certificateDer: ByteArray): String = sha256(certificateDer).toHex()

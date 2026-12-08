package app.tvremote.atv

/** An RSA public key as unsigned big-endian bytes with no leading zero bytes. */
class RsaPublicKey(val modulus: ByteArray, val exponent: ByteArray) {
    companion object {
        private const val MAX_MODULUS_BYTES = 512
        private const val MAX_EXPONENT_BYTES = 8

        /** Parses PKCS#1 RSAPublicKey ::= SEQUENCE { modulus INTEGER, publicExponent INTEGER }. */
        fun fromPkcs1(der: ByteArray): RsaPublicKey {
            val seq = Der(der).single(Der.SEQUENCE)
            val (n, e) = Der(seq).let { it.next(Der.INTEGER) to it.next(Der.INTEGER) }
            val modulus = n.stripLeadingZeros()
            val exponent = e.stripLeadingZeros()
            if (modulus.isEmpty() || modulus.size > MAX_MODULUS_BYTES) throw ProtocolException("Bad RSA modulus")
            if (exponent.isEmpty() || exponent.size > MAX_EXPONENT_BYTES) throw ProtocolException("Bad RSA exponent")
            return RsaPublicKey(modulus, exponent)
        }

        /** The RSA key inside an X.509 certificate's SubjectPublicKeyInfo. */
        fun fromCertificate(certificateDer: ByteArray): RsaPublicKey {
            val tbs = Der(Der(Der(certificateDer).single(Der.SEQUENCE)).next(Der.SEQUENCE))
            if (tbs.peekTag() == Der.VERSION) tbs.next(Der.VERSION)
            repeat(5) { tbs.skip() } // serial, signature, issuer, validity, subject
            val spki = Der(tbs.next(Der.SEQUENCE))
            val algorithm = Der(spki.next(Der.SEQUENCE)).next(Der.OID)
            if (!algorithm.contentEquals(Der.RSA_ENCRYPTION)) throw ProtocolException("TV certificate is not RSA")
            val bits = spki.next(Der.BIT_STRING)
            if (bits.isEmpty() || bits[0].toInt() != 0) throw ProtocolException("Bad key bit string")
            return fromPkcs1(bits.copyOfRange(1, bits.size))
        }

        private fun ByteArray.stripLeadingZeros(): ByteArray {
            val first = indexOfFirst { it.toInt() != 0 }
            return if (first < 0) ByteArray(0) else copyOfRange(first, size)
        }
    }
}

/**
 * The phone's self-signed certificate, the same shape the Android app makes with Bouncy Castle (Tls.kt)
 * and androidtvremote2 makes in Python, which TVs accept:
 * X.509 v3, CN=[commonName] as issuer and subject, valid from a day ago for 10 years,
 * basicConstraints CA:true pathLen 0 and SAN dNSName [commonName] (both non-critical), sha256WithRSA.
 *
 * The platform owns the private key: it signs [tbs] and passes the signature to [assemble].
 */
object ClientCertificate {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * A name unique to this key. The TV keeps one paired client per certificate name and drops the
     * old one when a new client pairs with the same name, so every install needs its own.
     */
    fun commonName(publicKeyPkcs1: ByteArray): String = "atvremote-" + sha256(publicKeyPkcs1).toHex().take(12)

    /** The to-be-signed part for [publicKeyPkcs1], named [commonName] and dated from [nowMillis]. */
    fun tbs(publicKeyPkcs1: ByteArray, nowMillis: Long, commonName: String = commonName(publicKeyPkcs1)): ByteArray {
        RsaPublicKey.fromPkcs1(publicKeyPkcs1) // reject anything that isn't an RSA key
        require(commonName.isNotEmpty() && commonName.length <= 63 && commonName.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) {
            "commonName must be a DNS label"
        }
        val name = Der.seq(Der.set(Der.seq(Der.oid(Der.COMMON_NAME), Der.tlv(Der.UTF8_STRING, commonName.encodeToByteArray()))))
        return Der.seq(
            Der.tlv(Der.VERSION, Der.integer(byteArrayOf(2))), // v3
            Der.integer(positive(nowMillis)),
            sha256WithRsa(),
            name,
            Der.seq(utcTime(nowMillis - DAY_MS), utcTime(nowMillis + 3650 * DAY_MS)),
            name,
            Der.seq(
                Der.seq(Der.oid(Der.RSA_ENCRYPTION), Der.NULL),
                Der.tlv(Der.BIT_STRING, byteArrayOf(0) + publicKeyPkcs1),
            ),
            Der.tlv(
                Der.EXTENSIONS,
                Der.seq(
                    Der.seq(Der.oid(Der.BASIC_CONSTRAINTS), Der.tlv(Der.OCTET_STRING, Der.seq(Der.TRUE, Der.integer(byteArrayOf(0))))),
                    Der.seq(
                        Der.oid(Der.SUBJECT_ALT_NAME),
                        Der.tlv(Der.OCTET_STRING, Der.seq(Der.tlv(Der.DNS_NAME, commonName.encodeToByteArray()))),
                    ),
                ),
            ),
        )
    }

    /** The finished certificate: [tbs] plus its PKCS#1 v1.5 SHA-256 [signature]. */
    fun assemble(tbs: ByteArray, signature: ByteArray): ByteArray =
        Der.seq(tbs, sha256WithRsa(), Der.tlv(Der.BIT_STRING, byteArrayOf(0) + signature))

    private fun sha256WithRsa() = Der.seq(Der.oid(Der.SHA256_WITH_RSA), Der.NULL)

    /** Big-endian bytes of a non-negative value, with a leading zero if the top bit is set. */
    private fun positive(value: Long): ByteArray {
        require(value >= 0)
        val bytes = ByteArray(8) { i -> (value ushr (56 - 8 * i)).toByte() }
        val first = bytes.indexOfFirst { it.toInt() != 0 }.let { if (it < 0) 7 else it }
        val trimmed = bytes.copyOfRange(first, 8)
        return if (trimmed[0].toInt() and 0x80 != 0) byteArrayOf(0) + trimmed else trimmed
    }

    /** UTCTime YYMMDDHHMMSSZ. Valid for 1950 to 2049, which covers a ten-year certificate made today. */
    internal fun utcTime(millis: Long): ByteArray {
        val seconds = millis.floorDiv(1000)
        val days = seconds.floorDiv(86_400)
        val secOfDay = seconds - days * 86_400
        // Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
        val z = days + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = yoe + era * 400 + if (month <= 2) 1 else 0
        require(year in 1950..2049) { "UTCTime covers 1950 to 2049 only" }
        fun two(v: Long) = v.toString().padStart(2, '0')
        val text = two(year % 100) + two(month) + two(day) +
            two(secOfDay / 3600) + two(secOfDay % 3600 / 60) + two(secOfDay % 60) + "Z"
        return Der.tlv(Der.UTC_TIME, text.encodeToByteArray())
    }
}

/** Just enough DER to build and read the certificates above. */
internal class Der(private val data: ByteArray) {
    private var pos = 0

    fun peekTag(): Int = if (pos < data.size) data[pos].toInt() and 0xFF else -1

    /** The content of the next element, which must have [tag]. */
    fun next(tag: Int): ByteArray {
        val (t, content) = read()
        if (t != tag) throw ProtocolException("Expected DER tag $tag, got $t")
        return content
    }

    fun skip() {
        read()
    }

    /** The content of the only element in this data. */
    fun single(tag: Int): ByteArray = next(tag).also { if (pos != data.size) throw ProtocolException("Trailing DER data") }

    private fun read(): Pair<Int, ByteArray> {
        if (pos + 2 > data.size) throw ProtocolException("Truncated DER")
        val tag = data[pos++].toInt() and 0xFF
        var length = data[pos++].toInt() and 0xFF
        if (length and 0x80 != 0) {
            val n = length and 0x7F
            if (n == 0 || n > 3 || pos + n > data.size) throw ProtocolException("Bad DER length")
            length = 0
            repeat(n) { length = (length shl 8) or (data[pos++].toInt() and 0xFF) }
        }
        if (length > data.size - pos) throw ProtocolException("Truncated DER")
        val content = data.copyOfRange(pos, pos + length)
        pos += length
        return tag to content
    }

    companion object {
        const val INTEGER = 0x02
        const val BIT_STRING = 0x03
        const val OCTET_STRING = 0x04
        const val OID = 0x06
        const val UTF8_STRING = 0x0C
        const val UTC_TIME = 0x17
        const val SEQUENCE = 0x30
        const val SET = 0x31
        const val VERSION = 0xA0 // [0] EXPLICIT
        const val EXTENSIONS = 0xA3 // [3] EXPLICIT
        const val DNS_NAME = 0x82 // [2] IMPLICIT IA5String

        val NULL = byteArrayOf(0x05, 0x00)
        val TRUE = byteArrayOf(0x01, 0x01, 0xFF.toByte())

        // OID contents, already encoded.
        val RSA_ENCRYPTION = bytes(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x01) // 1.2.840.113549.1.1.1
        val SHA256_WITH_RSA = bytes(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B) // 1.2.840.113549.1.1.11
        val COMMON_NAME = bytes(0x55, 0x04, 0x03) // 2.5.4.3
        val BASIC_CONSTRAINTS = bytes(0x55, 0x1D, 0x13) // 2.5.29.19
        val SUBJECT_ALT_NAME = bytes(0x55, 0x1D, 0x11) // 2.5.29.17

        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

        fun tlv(tag: Int, content: ByteArray): ByteArray {
            val len = content.size
            val header = when {
                len < 0x80 -> byteArrayOf(tag.toByte(), len.toByte())
                len < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), len.toByte())
                len < 0x10000 -> byteArrayOf(tag.toByte(), 0x82.toByte(), (len shr 8).toByte(), len.toByte())
                else -> byteArrayOf(tag.toByte(), 0x83.toByte(), (len shr 16).toByte(), (len shr 8).toByte(), len.toByte())
            }
            return header + content
        }

        fun seq(vararg parts: ByteArray) = tlv(SEQUENCE, concat(parts))
        fun set(vararg parts: ByteArray) = tlv(SET, concat(parts))
        fun oid(content: ByteArray) = tlv(OID, content)

        /** [value] must already be a minimal two's-complement encoding. */
        fun integer(value: ByteArray) = tlv(INTEGER, value)

        private fun concat(parts: Array<out ByteArray>): ByteArray {
            val out = Bytes(parts.sumOf { it.size })
            parts.forEach { out.write(it) }
            return out.toByteArray()
        }
    }
}

package app.tvremote.atv

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Pairing ("polo") protocol on TCP 6467. Message layout follows polo.proto
 * from AOSP's google-tv-pairing-protocol, as used by androidtvremote2.
 */
object Polo {
    const val PORT = 6467
    const val PROTOCOL_VERSION = 2L
    const val STATUS_OK = 200L
    const val STATUS_BAD_SECRET = 402L

    // OuterMessage fields
    const val F_VERSION = 1
    const val F_STATUS = 2
    const val F_PAIRING_REQUEST = 10
    const val F_PAIRING_REQUEST_ACK = 11
    const val F_OPTIONS = 20
    const val F_CONFIGURATION = 30
    const val F_CONFIGURATION_ACK = 31
    const val F_SECRET = 40
    const val F_SECRET_ACK = 41

    private const val ENCODING_HEXADECIMAL = 3L
    private const val ROLE_INPUT = 1L
    private const val SYMBOL_LENGTH = 6L

    private fun outer(block: ProtoWriter.() -> Unit): ByteArray = ProtoWriter()
        .varint(F_VERSION, PROTOCOL_VERSION)
        .varint(F_STATUS, STATUS_OK)
        .apply(block)
        .toByteArray()

    fun pairingRequest(clientName: String) = outer {
        message(F_PAIRING_REQUEST) {
            string(1, "atvremote")
            string(2, clientName)
        }
    }

    fun options() = outer {
        message(F_OPTIONS) {
            message(1) { // input_encodings
                varint(1, ENCODING_HEXADECIMAL)
                varint(2, SYMBOL_LENGTH)
            }
            varint(3, ROLE_INPUT) // preferred_role
        }
    }

    fun configuration() = outer {
        message(F_CONFIGURATION) {
            message(1) { // encoding
                varint(1, ENCODING_HEXADECIMAL)
                varint(2, SYMBOL_LENGTH)
            }
            varint(2, ROLE_INPUT) // client_role
        }
    }

    fun secret(secret: ByteArray) = outer {
        message(F_SECRET) { bytes(1, secret) }
    }
}

object PairingSecret {
    /** True if [code] looks like a TV pairing code: 6 hex characters. */
    fun isWellFormed(code: String): Boolean = code.length == 6 && code.all { it.isHexDigit() }

    /**
     * secret = SHA-256(client modulus, client exponent, server modulus,
     * server exponent, last 2 bytes of the code). The first byte of the
     * code must equal the first byte of the hash, which lets us catch a
     * mistyped code before sending it.
     *
     * Returns null when the code doesn't match these certificates.
     */
    fun compute(client: RsaPublicKey, server: RsaPublicKey, rawCode: String): ByteArray? {
        val code = rawCode.trim().uppercase()
        require(isWellFormed(code)) { "Pairing code must be 6 hex characters" }
        val hash = sha256(client.modulus + client.exponent + server.modulus + server.exponent + hexToBytes(code.substring(2)))
        val check = code.substring(0, 2).toInt(16)
        return if ((hash[0].toInt() and 0xFF) == check) hash else null
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun Char.isHexDigit() = this in '0'..'9' || this in 'A'..'F' || this in 'a'..'f'
}

sealed class PairingException(message: String) : Exception(message) {
    /**
     * @param canRetry true when the mistake was caught on the phone, so the
     * TV is still waiting and the user can simply type the code again.
     */
    class WrongCode(val canRetry: Boolean) :
        PairingException("That code doesn't match. Check the code on the TV and try again.")
    class Rejected(status: Long) : PairingException("The TV rejected pairing (status $status).")
    class Unexpected(what: String) : PairingException("Unexpected reply from the TV: $what")

    /** The TV's side of the pairing connection ended before the code was accepted. */
    class Interrupted : PairingException("Pairing was interrupted. Pair again.")
}

/**
 * One pairing attempt. [start] makes the TV show a code; [finish] sends the code back.
 * Each step waits at most [STEP_TIMEOUT_MS]; nothing times out while the code is on screen.
 */
class PairingSession(
    private val connector: Connector,
    private val host: String,
    private val clientCertificate: ByteArray,
    private val clientName: String,
    private val port: Int = Polo.PORT,
) {
    private var transport: Transport? = null
    private var reader: FrameReader? = null
    private var serverKey: RsaPublicKey? = null

    /**
     * Fingerprint of the TV certificate this pairing ran against. The code ties it to the TV's key,
     * so it is the right one to pin; the TV uses the same certificate on the remote port.
     */
    var serverFingerprint: String? = null
        private set

    suspend fun start() {
        val t = connector.connect(host, port)
        transport = t
        reader = FrameReader(t)
        serverFingerprint = fingerprint(t.peerCertificate)
        serverKey = try {
            RsaPublicKey.fromCertificate(t.peerCertificate)
        } catch (e: ProtocolException) {
            throw PairingException.Unexpected(e.message ?: "TV certificate")
        }
        step(Polo.pairingRequest(clientName), Polo.F_PAIRING_REQUEST_ACK)
        step(Polo.options(), Polo.F_OPTIONS)
        step(Polo.configuration(), Polo.F_CONFIGURATION_ACK)
    }

    suspend fun finish(code: String) {
        val secret = PairingSecret.compute(
            RsaPublicKey.fromCertificate(clientCertificate),
            serverKey ?: error("start() first"),
            code,
        ) ?: throw PairingException.WrongCode(canRetry = true)
        step(Polo.secret(secret), Polo.F_SECRET_ACK)
    }

    private suspend fun step(message: ByteArray, expected: Int) {
        val t = transport ?: error("Not connected")
        t.send(Framing.frame(message))
        val raw = try {
            withTimeout(STEP_TIMEOUT_MS) { reader!!.next() }
        } catch (_: TimeoutCancellationException) {
            throw RemoteException.Timeout()
        } ?: throw PairingException.Interrupted()
        val msg = ProtoMessage.parse(raw)
        val status = msg.long(Polo.F_STATUS)
        if (status == Polo.STATUS_BAD_SECRET) throw PairingException.WrongCode(canRetry = false)
        if (status != Polo.STATUS_OK) throw PairingException.Rejected(status)
        if (!msg.has(expected)) throw PairingException.Unexpected("fields ${msg.fieldNumbers}, wanted $expected")
    }

    fun close() {
        transport?.close()
        transport = null
    }

    companion object {
        const val STEP_TIMEOUT_MS = 10_000L
    }
}

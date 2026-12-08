package app.tvremote.atv

/**
 * One TLS connection to the TV, set up by the platform with this phone's client certificate.
 * The platform accepts the TV's self-signed certificate; the caller checks [peerCertificate]
 * against its pin before sending anything.
 */
interface Transport {
    /** DER of the TV's leaf certificate. */
    val peerCertificate: ByteArray

    /** The next bytes from the TV, or null once it closed the connection cleanly. */
    suspend fun read(): ByteArray?

    /** Queues [bytes] for sending. A failure shows up in the next [read]. */
    fun send(bytes: ByteArray)

    fun close()
}

fun interface Connector {
    /** @throws TransportException when the TV can't be reached or TLS fails. */
    suspend fun connect(host: String, port: Int): Transport
}

class TransportException(val kind: Kind, message: String? = null) : Exception(message ?: kind.name) {
    enum class Kind {
        /** Nothing answered: refused, no route, or the connect timed out. */
        Unreachable,

        /** The TV is there but nothing listens on that port (for the browser: the app isn't running). */
        Refused,

        /** The TV answered but the TLS handshake failed. */
        Tls,

        /** iOS blocked the connection because Local Network access is off for this app. */
        LocalNetworkDenied,

        /** The connection broke after it was set up. */
        Failed,
    }
}

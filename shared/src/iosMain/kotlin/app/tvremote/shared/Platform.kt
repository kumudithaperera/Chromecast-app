package app.tvremote.shared

import platform.Foundation.NSData

// Implemented in Swift (iosApp/Sources). Plain callbacks and NSData only: no suspend functions cross over.

/** Opens TLS connections to the TV: with this phone's client certificate for the remote, without one for the browser. */
interface IosTls {
    fun connect(host: String, port: Int, listener: IosTlsListener): IosTlsConnection
}

interface IosTlsConnection {
    fun send(data: NSData)

    /** Asks for the next bytes, delivered by one [IosTlsListener.onData] or [IosTlsListener.onClosed]. */
    fun receive()

    fun close()
}

/** Called on one serial queue. [onClosed] comes exactly once, also when setup fails. */
interface IosTlsListener {
    fun onReady(peerCertificateDer: NSData)
    fun onData(data: NSData)

    /** [kind] is one of [TlsClose]. */
    fun onClosed(kind: Int)
}

object TlsClose {
    const val CLEAN = 0
    const val UNREACHABLE = 1
    const val TLS = 2
    const val LOCAL_NETWORK_DENIED = 3
    const val FAILED = 4

    /** Nothing listens on that port: for the browser, the app isn't running on the TV. */
    const val REFUSED = 5
}

/**
 * Small secrets in the Keychain (generic password, this device only), one per key.
 * Holds the TV browser pairing credential; never in UserDefaults.
 */
interface IosSecrets {
    fun get(key: String): String?
    fun set(key: String, value: String): Boolean
    fun delete(key: String)
}

/** The RSA key and certificate in the iOS Keychain. The private key never crosses into Kotlin. */
interface IosKeychain {
    /** PKCS#1 public key, creating the key if there is none; null if the Keychain refused. */
    fun publicKey(): NSData?

    /** PKCS#1 v1.5 SHA-256 signature, or null. */
    fun sign(data: NSData): NSData?
    fun certificate(): NSData?
    fun storeCertificate(der: NSData): Boolean

    /** True when the Keychain holds a usable identity (key plus our certificate). */
    fun hasIdentity(): Boolean
    fun reset()
}

/** Browses Bonjour for `_androidtvremote2._tcp`. Callbacks come on the main queue. */
/** Opens PDFs and pictures for printing, in Swift (PDFKit and UIKit draw them). */
interface IosDocuments {
    /** The file at [path], or null if it isn't a PDF or picture iOS can read. The file may be deleted once this returns. */
    fun open(path: String): IosDocument?
}

interface IosDocument {
    val name: String
    val pageCount: Int

    /** Page [index] drawn on a white [widthPx] by [heightPx] sheet as a JPEG, or null if it can't be drawn. */
    fun renderPage(index: Int, widthPx: Int, heightPx: Int): NSData?

    fun close()
}

interface IosBonjour {
    fun start(listener: IosBonjourListener)
    fun stop()
}

interface IosBonjourListener {
    /** [host] is the TV's IPv4 address. */
    fun onFound(name: String, host: String)
    fun onLost(name: String)

    /** iOS refused the search: Local Network access is off for this app. */
    fun onDenied()
}

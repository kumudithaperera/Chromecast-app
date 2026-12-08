package app.tvremote.shared

import app.tvremote.atv.ClientCertificate
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/**
 * The phone's certificate (DER), made once: Swift creates the key in the Keychain, Kotlin builds the
 * certificate, Swift signs and stores it. A half-finished earlier attempt is wiped and redone.
 */
internal fun clientCertificate(keychain: IosKeychain): ByteArray {
    keychain.certificate()?.takeIf { keychain.hasIdentity() }?.let { return it.toByteArray() }
    keychain.reset()
    val publicKey = keychain.publicKey() ?: error("Keychain did not create a key")
    val now = (NSDate().timeIntervalSince1970 * 1000).toLong()
    val tbs = ClientCertificate.tbs(publicKey.toByteArray(), now)
    val signature = keychain.sign(tbs.toNSData()) ?: error("Keychain did not sign")
    val der = ClientCertificate.assemble(tbs, signature.toByteArray())
    check(keychain.storeCertificate(der.toNSData()) && keychain.hasIdentity()) { "Keychain did not store the certificate" }
    return der
}

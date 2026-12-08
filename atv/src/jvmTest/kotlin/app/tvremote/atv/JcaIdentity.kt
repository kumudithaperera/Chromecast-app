package app.tvremote.atv

import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

/** A test identity: a JCA RSA key with a certificate from [ClientCertificate], signed the way iOS will sign it. */
internal class JcaIdentity(val privateKey: PrivateKey, val certificate: X509Certificate) {
    fun save(file: File) {
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(ALIAS, privateKey, PASSWORD, arrayOf(certificate))
        file.outputStream().use { ks.store(it, PASSWORD) }
    }

    companion object {
        const val ALIAS = "client"
        val PASSWORD = "test".toCharArray()

        fun pkcs1(key: RSAPublicKey): ByteArray =
            Der.seq(Der.integer(key.modulus.toByteArray()), Der.integer(key.publicExponent.toByteArray()))

        fun create(nowMillis: Long = System.currentTimeMillis()): JcaIdentity {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val pair = kpg.generateKeyPair()
            val tbs = ClientCertificate.tbs(pkcs1(pair.public as RSAPublicKey), nowMillis)
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(pair.private)
                update(tbs)
                sign()
            }
            val der = ClientCertificate.assemble(tbs, signature)
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
            return JcaIdentity(pair.private, cert)
        }

        fun loadOrCreate(file: File): JcaIdentity {
            if (file.exists()) {
                val ks = KeyStore.getInstance("PKCS12")
                file.inputStream().use { ks.load(it, PASSWORD) }
                return JcaIdentity(ks.getKey(ALIAS, PASSWORD) as PrivateKey, ks.getCertificate(ALIAS) as X509Certificate)
            }
            return create().also { it.save(file) }
        }

    }
}

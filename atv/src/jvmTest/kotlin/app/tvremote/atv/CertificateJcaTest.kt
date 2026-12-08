package app.tvremote.atv

import java.security.interfaces.RSAPublicKey
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The hand-written DER certificate, checked by the JDK's own X.509 parser. */
class CertificateJcaTest {

    @Test
    fun certificateParsesVerifiesAndHasTheExpectedFields() {
        val now = System.currentTimeMillis()
        val id = JcaIdentity.create(now)
        val cert = id.certificate

        cert.verify(cert.publicKey) // self-signed with the matching key
        assertEquals(3, cert.version)
        assertEquals("SHA256withRSA", cert.sigAlgName)
        val name = ClientCertificate.commonName(JcaIdentity.pkcs1(cert.publicKey as RSAPublicKey))
        assertTrue(Regex("atvremote-[0-9a-f]{12}").matches(name))
        assertEquals("CN=$name", cert.subjectX500Principal.name)
        assertEquals("CN=$name", cert.issuerX500Principal.name)
        assertEquals(now, cert.serialNumber.toLong())
        // UTCTime has whole seconds.
        val day = 24L * 60 * 60 * 1000
        assertEquals((now - day) / 1000, cert.notBefore.time / 1000)
        assertEquals((now + 3650 * day) / 1000, cert.notAfter.time / 1000)
        cert.checkValidity()

        assertEquals(0, cert.basicConstraints) // CA:true, pathLen 0
        assertTrue(cert.criticalExtensionOIDs.isNullOrEmpty())
        assertEquals(setOf("2.5.29.19", "2.5.29.17"), cert.nonCriticalExtensionOIDs)
        assertEquals(listOf(listOf<Any>(2, name)), cert.subjectAlternativeNames.map { it.toList() })

        // The CN is a UTF8String (tag 0x0C), as Bouncy Castle writes it.
        val cn = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03, 0x0C, name.length.toByte()) + name.encodeToByteArray()
        assertTrue(cert.encoded.toList().windowed(cn.size).any { it == cn.toList() })

        // Our parser reads the same key the JDK sees.
        val jdk = cert.publicKey as RSAPublicKey
        val ours = RsaPublicKey.fromCertificate(cert.encoded)
        assertContentEquals(JcaIdentity.pkcs1(jdk).let { RsaPublicKey.fromPkcs1(it).modulus }, ours.modulus)
        assertEquals(jdk.publicExponent.toLong(), ours.exponent.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) })
        assertEquals(fingerprint(cert.encoded), java.security.MessageDigest.getInstance("SHA-256").digest(cert.encoded).toHex())
    }

    @Test
    fun differentKeysGetDifferentNamesAndOneKeyKeepsItsName() {
        val a = JcaIdentity.pkcs1(JcaIdentity.create().certificate.publicKey as RSAPublicKey)
        val b = JcaIdentity.pkcs1(JcaIdentity.create().certificate.publicKey as RSAPublicKey)
        assertEquals(ClientCertificate.commonName(a), ClientCertificate.commonName(a))
        assertTrue(ClientCertificate.commonName(a) != ClientCertificate.commonName(b))
    }

    @Test
    fun serialStaysPositiveWhenTheTopBitIsSet() {
        val cert = JcaIdentity.create(nowMillis = 0x80_00_00_00_00L).certificate
        assertEquals(0x80_00_00_00_00L, cert.serialNumber.toLong())
    }
}

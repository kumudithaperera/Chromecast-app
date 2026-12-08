package app.tvremote.atv.browser

import app.tvremote.protocol.certFingerprint
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** A throwaway TV identity (EC P-256, like the TV app's Keystore key), made with the JDK's keytool. */
internal class ServerIdentity(val ssl: SSLContext, val fingerprint: String)

internal object TestServerTls {
    private const val PASSWORD = "changeit"

    val a: ServerIdentity by lazy { create("a") }
    val b: ServerIdentity by lazy { create("b") }

    private fun create(name: String): ServerIdentity {
        val dir = File(System.getProperty("java.io.tmpdir"), "tvremote-browser-test-${System.nanoTime()}-$name").apply { mkdirs() }
        val file = File(dir, "id.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val proc = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "tv", "-keyalg", "EC", "-groupname", "secp256r1",
            "-sigalg", "SHA256withECDSA", "-dname", "CN=Test TV $name", "-validity", "3650",
            "-storetype", "PKCS12", "-storepass", PASSWORD, "-keypass", PASSWORD, "-keystore", file.path,
        ).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "keytool failed: $out" }
        val ks = KeyStore.getInstance("PKCS12")
        file.inputStream().use { ks.load(it, PASSWORD.toCharArray()) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, PASSWORD.toCharArray())
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(kmf.keyManagers, null, SecureRandom())
        val fp = (ks.getCertificate("tv") as X509Certificate).certFingerprint()
        dir.deleteRecursively()
        return ServerIdentity(ctx, fp)
    }

    /** A TLS client socket that trusts any certificate, for the relay test's TV side. */
    fun rawClient(port: Int): SSLSocket {
        val trustAll = object : X509TrustManager {
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(trustAll), SecureRandom())
        return (ctx.socketFactory.createSocket("127.0.0.1", port) as SSLSocket).also { it.startHandshake() }
    }
}

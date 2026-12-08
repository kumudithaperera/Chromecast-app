package app.tvremote.atv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** Test-only TLS for running the common protocol code from this Mac against the real TV. */
internal class JsseConnector(private val identity: JcaIdentity) : Connector {
    override suspend fun connect(host: String, port: Int): Transport = withContext(Dispatchers.IO) {
        val ks = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(JcaIdentity.ALIAS, identity.privateKey, JcaIdentity.PASSWORD, arrayOf(identity.certificate))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, JcaIdentity.PASSWORD) }
        var leaf: X509Certificate? = null
        // Accepts the TV's self-signed certificate; the common code checks the pin.
        val trust = object : X509TrustManager {
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) { leaf = chain?.firstOrNull() }
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw UnsupportedOperationException()
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, arrayOf(trust), SecureRandom()) }
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), 5_000)
        } catch (e: IOException) {
            raw.close()
            throw TransportException(TransportException.Kind.Unreachable, e.toString())
        }
        val ssl = try {
            (ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket).also { it.startHandshake() }
        } catch (e: IOException) {
            raw.close()
            throw TransportException(TransportException.Kind.Tls, e.toString())
        }
        object : Transport {
            override val peerCertificate: ByteArray = leaf!!.encoded

            override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
                val buf = ByteArray(16 * 1024)
                val n = try {
                    ssl.inputStream.read(buf)
                } catch (e: IOException) {
                    throw TransportException(TransportException.Kind.Failed, e.toString())
                }
                if (n < 0) null else buf.copyOf(n)
            }

            override fun send(bytes: ByteArray) {
                runCatching { ssl.outputStream.write(bytes); ssl.outputStream.flush() }.onFailure { ssl.close() }
            }

            override fun close() = ssl.close()
        }
    }
}

package app.tvremote.atv

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Pairs this Mac with a real TV using the common pairing code and a certificate from [ClientCertificate],
 * then presses Down and Back. Skipped unless ATV_HOST is set. Not for CI.
 *
 * ATV_STATE_DIR keeps the key and the TV's pin between runs (pairing happens only when no pin is saved).
 * During pairing the test waits up to 3 minutes for the code to appear in ATV_CODE_FILE, then deletes it.
 */
class LiveTvCheck {
    @Test
    fun pairAndPressDownThenBack() = runBlocking {
        val host = System.getenv("ATV_HOST")
        assumeTrue(host != null)
        val dir = File(System.getenv("ATV_STATE_DIR") ?: error("ATV_STATE_DIR")).apply { mkdirs() }
        val identity = JcaIdentity.loadOrCreate(File(dir, "client.p12"))
        val connector = JsseConnector(identity)
        val pinFile = File(dir, "pin")

        if (!pinFile.exists()) {
            val codeFile = File(System.getenv("ATV_CODE_FILE") ?: error("ATV_CODE_FILE"))
            codeFile.delete()
            val pairing = PairingSession(connector, host, identity.certificate.encoded, "Mac test")
            pairing.start()
            println("LIVE: pairing started, waiting for the code file")
            val code = withTimeout(180_000) {
                while (!codeFile.exists() || codeFile.readText().trim().length != 6) delay(250)
                codeFile.readText().trim()
            }
            codeFile.delete()
            pairing.finish(code)
            pairing.close()
            println("LIVE: pairing accepted")
        }

        val ready = CompletableDeferred<Unit>()
        var fp: String? = null
        val session = RemoteSession(connector, host, pinFile.takeIf { it.exists() }?.readText(), object : RemoteSession.Listener {
            override fun onConnected(fingerprint: String) { fp = fingerprint }
            override fun onConfigured(model: String?, vendor: String?) = println("LIVE: configured by $vendor $model")
            override fun onReady() { ready.complete(Unit) }
            override fun onVolumeControl(available: Boolean) = println("LIVE: volume control $available")
        })
        val run = async { runCatching { session.run() } }
        withTimeout(15_000) { ready.await() }
        if (!pinFile.exists()) pinFile.writeText(fp!!)
        println("LIVE: ready")
        session.sendKey(Keys.DPAD_DOWN)
        delay(1_500)
        session.sendKey(Keys.BACK)
        delay(1_500)
        session.close()
        run.await().exceptionOrNull()?.let { throw it }
        println("LIVE: sent Down and Back")
    }
}

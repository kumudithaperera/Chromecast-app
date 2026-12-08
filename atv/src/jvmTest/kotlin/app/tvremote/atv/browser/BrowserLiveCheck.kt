package app.tvremote.atv.browser

import app.tvremote.atv.JsseConnector
import app.tvremote.protocol.Command
import app.tvremote.protocol.Credential
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/**
 * Pairs this Mac with the real TV browser using the common [BrowserClient], reconnects with the key,
 * and moves the pointer in a square. Skipped unless BROWSER_HOST is set. Not for CI.
 *
 * BROWSER_STATE_DIR keeps the credential between runs (pairing happens only when none is saved).
 * During pairing the test waits up to 3 minutes for the code in BROWSER_CODE_FILE, then deletes it.
 * Prints no code, key or line content.
 */
class BrowserLiveCheck {
    @Test
    fun pairReconnectAndMoveThePointer() = runBlocking {
        val host = System.getenv("BROWSER_HOST")
        assumeTrue(host != null)
        val dir = File(System.getenv("BROWSER_STATE_DIR") ?: error("BROWSER_STATE_DIR")).apply { mkdirs() }
        val credFile = File(dir, "browser-credential")
        val executor = Executors.newSingleThreadExecutor()
        val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
        try {
            if (Credential.decode(credFile.takeIf { it.exists() }?.readText()) == null) {
                val codeFile = File(System.getenv("BROWSER_CODE_FILE") ?: error("BROWSER_CODE_FILE"))
                codeFile.delete()
                val listener = Events()
                val c = withContext(scope.coroutineContext) { client(host, null, listener, scope) }
                withTimeout(15_000) { listener.code.await() }
                println("LIVE: the TV shows a code, waiting for the code file")
                val code = withTimeout(180_000) {
                    while (!codeFile.exists() || codeFile.readText().trim().length != 6) delay(250)
                    codeFile.readText().trim()
                }
                codeFile.delete()
                withContext(scope.coroutineContext) { c.submitCode(code) }
                val cred = withTimeout(15_000) { listener.paired.await() }
                credFile.writeText(cred.encode())
                println("LIVE: paired with ${withTimeout(5_000) { listener.ready.await() }}")
                withContext(scope.coroutineContext) { c.close() }
            }

            val cred = Credential.decode(credFile.readText())!!
            val listener = Events()
            val c = withContext(scope.coroutineContext) { client(host, cred, listener, scope) }
            println("LIVE: reconnected with the key to ${withTimeout(15_000) { listener.ready.await() }}")
            for ((dx, dy) in listOf(30f to 0f, 0f to 30f, -30f to 0f, 0f to -30f).flatMap { m -> List(10) { m } }) {
                withContext(scope.coroutineContext) { c.send(Command.Move(dx, dy)) }
                delay(30)
            }
            delay(1_000)
            check(!listener.failure.isCompleted) { "link failed: ${listener.failure.getCompleted()}" }
            println("LIVE: moved the pointer in a square")
            withContext(scope.coroutineContext) { c.close() }
        } finally {
            scope.cancel()
            executor.shutdownNow()
        }
    }

    private fun client(host: String, cred: Credential?, l: Events, scope: CoroutineScope) =
        BrowserClient(JsseConnector(null), host, cred, l, scope).also { it.start() }

    private class Events : BrowserClient.Listener {
        val code = CompletableDeferred<Unit>()
        val paired = CompletableDeferred<Credential>()
        val ready = CompletableDeferred<String>()
        val failure = CompletableDeferred<BrowserFailure>()
        override fun onCodeRequested() { code.complete(Unit) }
        override fun onPaired(credential: Credential) { paired.complete(credential) }
        override fun onReady(tvName: String) { ready.complete(tvName) }
        override fun onFailure(failure: BrowserFailure) {
            println("LIVE: failure $failure")
            this.failure.complete(failure)
            code.completeExceptionally(IllegalStateException("failed: $failure"))
            paired.completeExceptionally(IllegalStateException("failed: $failure"))
            ready.completeExceptionally(IllegalStateException("failed: $failure"))
        }
    }
}

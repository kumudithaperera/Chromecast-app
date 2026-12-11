package app.tvremote.lan

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Checks against the real printer. Skipped unless the environment names it; only reads, never cancels:
 *
 *   PRINTER_HOST=192.168.0.113 ./gradlew :lan:jvmTest --tests '*PrinterLiveCheck*' -i
 */
class PrinterLiveCheck {
    private val host = System.getenv("PRINTER_HOST")

    @Test
    fun readsStatusAndQueue() = runBlocking {
        assumeTrue("PRINTER_HOST not set", host != null)
        val link = PrinterLink(JvmLanConnector(), host)
        val status = link.status()
        println("printer: $status")
        println("problems: ${PrinterChoices.problems(status)}")
        println("jobs: ${link.jobs()}")
    }

    @Test
    fun sweepFindsThePrinter() = runBlocking {
        assumeTrue("PRINTER_HOST not set", host != null)
        val controller = PrinterController(object : PrinterStore {
            override fun load(): PrinterSetup? = null
            override fun save(setup: PrinterSetup) {}
            override fun clear() {}
        }, JvmLanConnector(), JvmLanConnector(800), JvmLanUdp(), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
        val found = controller.scan()
        println("sweep found: $found")
        assertTrue(found.any { it.host == host })
    }
}

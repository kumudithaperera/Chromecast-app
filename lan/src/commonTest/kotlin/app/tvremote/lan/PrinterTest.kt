package app.tvremote.lan

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A pretend IPP printer: HTTP in, IPP out, with a queue the tests can change. */
private class FakePrinter(val host: String = "10.0.0.5") : LanConnector {
    var reachable = true
    var state = 3
    var reasons = listOf("none")
    var jobs = mutableListOf(Triple(7, "Boarding pass", 5), Triple(6, "Tax form", 3))
    /** Who started each job; the printer lets only that user cancel it. */
    val owner = "mac-user"

    /** True when a cancel is accepted but the job keeps printing until the test lets it stop, like a real printer. */
    var cancelLingers = false
    var chunked = false
    var httpStatus = 200
    var connections = 0

    override suspend fun connect(host: String, port: Int): LanSocket {
        if (!reachable || host != this.host) throw AcException(AcException.Kind.Unreachable, "refused")
        connections++
        return Socket()
    }

    private inner class Socket : LanSocket {
        private var request = ByteArray(0)
        private val replies = ArrayDeque<ByteArray>()

        override suspend fun read(): ByteArray? = replies.removeFirstOrNull()

        override suspend fun write(bytes: ByteArray) {
            request += bytes
            val text = request.decodeToString()
            val end = text.indexOf("\r\n\r\n")
            if (end < 0) return
            val length = Regex("Content-Length: (\\d+)").find(text)!!.groupValues[1].toInt()
            if (request.size < end + 4 + length) return
            val ipp = Ipp.parse(request.copyOfRange(end + 4, end + 4 + length))
            replies += http(answer(ipp))
        }

        override fun close() {}
    }

    private fun answer(request: IppResponse): ByteArray {
        val operation = request.groups(Ipp.OPERATION_GROUP).first()
        return when (request.status) {
            Ipp.GET_PRINTER_ATTRIBUTES -> Ipp.response(
                0, 1,
                listOf(
                    Ipp.PRINTER_GROUP to listOf(
                        IppAttr(0x42, "printer-name", listOf("HPB3747F".encodeToByteArray())),
                        IppAttr(0x41, "printer-make-and-model", listOf("HP Ink Tank Wireless 410 series".encodeToByteArray())),
                        ippEnum("printer-state", state),
                        ippKeyword("printer-state-reasons", *reasons.toTypedArray()),
                        IppAttr(0x41, "printer-state-message", listOf(ByteArray(0))),
                        ippBoolean("printer-is-accepting-jobs", true),
                        ippInteger("queued-job-count", jobs.size),
                    ),
                ),
            )
            Ipp.GET_JOBS -> Ipp.response(
                0, 1,
                jobs.map { (id, name, jobState) ->
                    Ipp.JOB_GROUP to listOf(
                        ippInteger("job-id", id), ippNameWithLanguage("job-name", name), ippEnum("job-state", jobState),
                        ippNameWithLanguage("job-originating-user-name", owner),
                    )
                },
            )
            Ipp.CANCEL_JOB -> {
                val id = operation.int("job-id")
                when {
                    operation.text("requesting-user-name") != owner -> Ipp.response(0x0403, 1, emptyList())
                    cancelLingers -> Ipp.response(0, 1, emptyList())
                    jobs.removeAll { it.first == id } -> Ipp.response(0, 1, emptyList())
                    else -> Ipp.response(0x0406, 1, emptyList())
                }
            }
            else -> Ipp.response(0x0501, 1, emptyList())
        }
    }

    private fun http(body: ByteArray): ByteArray {
        if (httpStatus != 200) return "HTTP/1.1 $httpStatus Oops\r\nContent-Length: 0\r\n\r\n".encodeToByteArray()
        return if (chunked) {
            val head = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n".encodeToByteArray()
            val half = body.size / 2
            head + "${half.toString(16)}\r\n".encodeToByteArray() + body.copyOfRange(0, half) + "\r\n".encodeToByteArray() +
                "${(body.size - half).toString(16)}\r\n".encodeToByteArray() + body.copyOfRange(half, body.size) + "\r\n0\r\n\r\n".encodeToByteArray()
        } else {
            "HTTP/1.1 200 OK\r\nContent-Type: application/ipp\r\nContent-Length: ${body.size}\r\n\r\n".encodeToByteArray() + body
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrinterTest {
    private val printer = FakePrinter()
    private val link = PrinterLink(printer, printer.host)

    private class MemoryStore(var saved: PrinterSetup? = null) : PrinterStore {
        override fun load() = saved
        override fun save(setup: PrinterSetup) { saved = setup }
        override fun clear() { saved = null }
    }

    private class FakeUdp(val addresses: List<String>) : LanUdp {
        override suspend fun ask(host: String?, ports: List<Int>, request: ByteArray, listen: kotlin.time.Duration) = emptyList<Pair<String, ByteArray>>()
        override suspend fun hosts() = addresses
    }

    private fun TestScope.controller(store: PrinterStore, hosts: List<String> = listOf("10.0.0.1", "10.0.0.5")) =
        PrinterController(store, printer, printer, FakeUdp(hosts), backgroundScope, clock = testTimeSource)

    private val saved get() = PrinterSetup(printer.host, "HPB3747F")

    @Test
    fun readsTheStatus() = runTest {
        val s = link.status()
        assertEquals("HPB3747F", s.name)
        assertEquals("HP Ink Tank Wireless 410 series", s.model)
        assertEquals(PrinterState.Idle, s.state)
        assertEquals(emptyList(), s.reasons)
        assertNull(s.message)
        assertTrue(s.accepting)
        assertEquals(2, s.queued)
    }

    @Test
    fun readsAChunkedAnswer() = runTest {
        printer.chunked = true
        assertEquals("HPB3747F", link.status().name)
        assertEquals(2, link.jobs().size)
    }

    @Test
    fun listsTheQueueOldestFirst() = runTest {
        val jobs = link.jobs()
        assertEquals(listOf(6, 7), jobs.map { it.id })
        assertEquals(listOf("Tax form", "Boarding pass"), jobs.map { it.name })
        assertEquals(listOf(JobState.Waiting, JobState.Printing), jobs.map { it.state })
    }

    @Test
    fun cancelsAJobAndRefusesAnUnknownOne() = runTest {
        link.cancel(6, "mac-user")
        assertEquals(listOf(7), link.jobs().map { it.id })
        assertEquals(PrinterException.Kind.Refused, assertFailsWith<PrinterException> { link.cancel(99, "mac-user") }.kind)
    }

    @Test
    fun readsNamesThatCarryALanguage() = runTest {
        assertEquals(listOf("Tax form", "Boarding pass"), link.jobs().map { it.name })
        assertEquals(listOf("mac-user", "mac-user"), link.jobs().map { it.user })
    }

    @Test
    fun onlyTheJobsOwnerCanCancelIt() = runTest {
        // The printer refuses a cancel from any user but the job's own.
        assertEquals(PrinterException.Kind.Refused, assertFailsWith<PrinterException> { link.cancel(6) }.kind)
    }

    @Test
    fun anUnreachablePrinterSaysSo() = runTest {
        printer.reachable = false
        assertEquals(PrinterException.Kind.Unreachable, assertFailsWith<PrinterException> { link.status() }.kind)
    }

    @Test
    fun somethingThatIsNotAPrinterIsAProtocolError() = runTest {
        printer.httpStatus = 404
        assertEquals(PrinterException.Kind.Protocol, assertFailsWith<PrinterException> { link.status() }.kind)
    }

    @Test
    fun describesProblemsInPlainWords() {
        fun problems(vararg reasons: String) =
            PrinterChoices.problems(PrinterStatus("p", null, PrinterState.Stopped, reasons.toList(), null, true, 0))
        assertEquals(listOf("Out of paper"), problems("media-empty-error"))
        assertEquals(listOf("Ink is low"), problems("marker-supply-low-warning"))
        assertEquals(listOf("Paper jam", "Cover open"), problems("media-jam-error", "cover-open-error"))
        assertEquals(listOf("Spooler full"), problems("spooler-full-warning"))
        assertEquals(emptyList(), problems("something-routine-report"))
    }

    @Test
    fun showsTheQueueWhileTheScreenShows() = runTest {
        val c = controller(MemoryStore(saved))
        runCurrent()
        assertEquals(PrinterConn.Idle, c.ui.value.conn)
        assertEquals(0, printer.connections)

        c.setVisible(true)
        runCurrent()
        assertEquals(PrinterConn.Online, c.ui.value.conn)
        assertEquals(2, c.ui.value.jobs.size)
        assertEquals("Ready · 2 waiting", PrinterChoices.status(c.ui.value))

        c.onBackground()
        runCurrent()
        assertEquals(PrinterConn.Idle, c.ui.value.conn)
    }

    @Test
    fun keepsPollingAndRecoversWhenThePrinterWakes() = runTest {
        val c = controller(MemoryStore(saved))
        c.setVisible(true)
        runCurrent()
        printer.reachable = false
        advanceTimeBy(4_100)
        runCurrent()
        assertEquals(PrinterConn.Unreachable, c.ui.value.conn)
        assertEquals("Not connected", PrinterChoices.status(c.ui.value))
        printer.reachable = true
        advanceTimeBy(4_100)
        runCurrent()
        assertEquals(PrinterConn.Online, c.ui.value.conn)
    }

    @Test
    fun cancellingShowsTheShorterQueueAtOnce() = runTest {
        val c = controller(MemoryStore(saved))
        c.setVisible(true)
        runCurrent()
        // The controller cancels as the job's own user, and a job that is gone counts as cancelled.
        assertTrue(c.cancel(6))
        assertEquals(listOf(7), c.ui.value.jobs.map { it.id })
        assertTrue(c.cancel(6))
    }

    @Test
    fun keepsSayingCancellingUntilTheJobHasLeftTheQueue() = runTest {
        printer.cancelLingers = true
        val c = controller(MemoryStore(saved))
        c.setVisible(true)
        runCurrent()
        assertTrue(c.cancel(7))
        // The printer accepted it but is still winding the job down: the row must not go back to "Printing".
        assertEquals(setOf(7), c.ui.value.cancelling)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(setOf(7), c.ui.value.cancelling)
        assertTrue(c.ui.value.jobs.any { it.id == 7 })

        printer.jobs.removeAll { it.first == 7 }
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(emptySet(), c.ui.value.cancelling)
        assertEquals(listOf(6), c.ui.value.jobs.map { it.id })
    }

    @Test
    fun stopsSayingCancellingIfThePrinterNeverLetsGo() = runTest {
        printer.cancelLingers = true
        val c = controller(MemoryStore(saved))
        c.setVisible(true)
        runCurrent()
        c.cancel(7)
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(emptySet(), c.ui.value.cancelling)
    }

    @Test
    fun aStoppedPrinterShowsItsProblem() = runTest {
        printer.state = 5
        printer.reasons = listOf("media-empty-error")
        val c = controller(MemoryStore(saved))
        c.setVisible(true)
        runCurrent()
        assertEquals("Out of paper", PrinterChoices.status(c.ui.value))
    }

    @Test
    fun findsThePrinterAmongOtherAddresses() = runTest {
        val found = controller(MemoryStore()).scan()
        assertEquals(listOf(PrinterInfo(printer.host, "HPB3747F", "HP Ink Tank Wireless 410 series")), found)
        assertEquals(found, controller(MemoryStore()).scan(printer.host))
        assertEquals(emptyList(), controller(MemoryStore()).scan("10.0.0.99"))
    }

    @Test
    fun savesAPrinterOnlyWhenItAnswers() = runTest {
        val store = MemoryStore()
        val c = controller(store)
        assertFalse(c.connect(PrinterInfo("10.0.0.99", "Other", null)))
        assertNull(store.saved)
        assertTrue(c.connect(PrinterInfo(printer.host, "HPB3747F", null)))
        assertEquals(saved, store.saved)
        assertEquals(printer.host, c.ui.value.host)
    }

    @Test
    fun findsThePrinterAgainAtANewAddress() = runTest {
        val store = MemoryStore(PrinterSetup("10.0.0.77", "HPB3747F"))
        val c = controller(store)
        assertTrue(c.findAgain())
        assertEquals(printer.host, store.saved?.host)
    }

    @Test
    fun forgettingClearsEverything() = runTest {
        val store = MemoryStore(saved)
        val c = controller(store)
        c.setVisible(true)
        runCurrent()
        c.forget()
        assertNull(store.saved)
        assertEquals(PrinterUi(), c.ui.value)
    }
}

package app.tvremote.lan

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

/** The printer the user picked. Not secret: just where it is and what it's called. */
data class PrinterSetup(val host: String, val name: String)

interface PrinterStore {
    fun load(): PrinterSetup?
    fun save(setup: PrinterSetup)
    fun clear()
}

/** A printer found on the Wi-Fi. */
data class PrinterInfo(val host: String, val name: String, val model: String?)

/** What happened to a document sent to the printer. */
enum class PrintResult { Sent, Unreachable, Refused, BadDocument }

enum class PrinterConn { Idle, Connecting, Online, Unreachable }

data class PrinterUi(
    val host: String? = null,
    val name: String? = null,
    val conn: PrinterConn = PrinterConn.Idle,
    val printer: PrinterStatus? = null,
    val jobs: List<PrintJob> = emptyList(),
    /** Jobs the user cancelled that the printer is still winding down; shown as "Cancelling…" until they leave the queue. */
    val cancelling: Set<Int> = emptySet(),
)

/**
 * The printer for the screens: while its screen shows and the app is in the foreground it reads the printer's
 * status and queue every [poll], and keeps trying after a failure, since printers go to sleep and wake up.
 */
class PrinterController(
    private val store: PrinterStore,
    private val connector: LanConnector,
    /** For the sweep: gives up on a silent address quickly. */
    private val probe: LanConnector,
    private val udp: LanUdp,
    private val scope: CoroutineScope,
    private val poll: Duration = 4.seconds,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    private var setup: PrinterSetup? = store.load()
    private val _ui = MutableStateFlow(PrinterUi(host = setup?.host, name = setup?.name))
    val ui: StateFlow<PrinterUi> = _ui.asStateFlow()

    private var visible = false
    private var foreground = true
    private var session: Job? = null
    private val cancelAsked = mutableMapOf<Int, ComparableTimeMark>()

    fun setVisible(visible: Boolean) {
        this.visible = visible
        update()
    }

    fun onForeground() {
        foreground = true
        update()
    }

    fun onBackground() {
        foreground = false
        update()
    }

    /** Ask the saved printer again now. */
    fun retry() {
        stop()
        update()
    }

    /** Printers answering on the Wi-Fi, or at [host] only. */
    suspend fun scan(host: String? = null): List<PrinterInfo> {
        val hosts = host?.let { listOf(it) } ?: udp.hosts()
        return hosts.chunked(SWEEP_WIDTH).flatMap { batch ->
            coroutineScope {
                batch.map { h ->
                    async {
                        try {
                            val s = PrinterLink(probe, h, answerTimeout = PROBE_TIMEOUT).status()
                            PrinterInfo(h, s.name, s.model)
                        } catch (_: PrinterException) {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }

    /** Saves [info] as the printer to use, once it answers. False when it doesn't. */
    suspend fun connect(info: PrinterInfo): Boolean {
        try {
            PrinterLink(connector, info.host).status()
        } catch (_: PrinterException) {
            return false
        }
        replace(PrinterSetup(info.host, info.name))
        return true
    }

    /** Looks for the saved printer on the Wi-Fi by name and, if it has a new address, switches to it. True when found. */
    suspend fun findAgain(): Boolean {
        val saved = setup ?: return false
        val found = scan().firstOrNull { it.name == saved.name } ?: return false
        if (found.host != saved.host) replace(PrinterSetup(found.host, found.name)) else retry()
        return true
    }

    /** Cancels one job, then reads the queue again. True when the printer accepted the cancel. */
    suspend fun cancel(jobId: Int): Boolean {
        val s = setup ?: return false
        val link = PrinterLink(connector, s.host)
        val owner = _ui.value.jobs.firstOrNull { it.id == jobId }?.user
        // Show "Cancelling…" at once, and keep showing it until the job is really gone: printers take a while to stop.
        cancelAsked[jobId] = clock.markNow()
        _ui.update { it.copy(cancelling = cancelAsked.keys.toSet()) }
        val ok = try {
            link.cancel(jobId, owner)
            true
        } catch (_: PrinterException) {
            false
        }
        refresh(link)
        // A refusal for a job that is gone anyway (it just finished) is as good as a cancel.
        val gone = _ui.value.jobs.none { it.id == jobId }
        if (!ok && !gone) {
            cancelAsked.remove(jobId)
            _ui.update { it.copy(cancelling = cancelAsked.keys.toSet()) }
        }
        return ok || gone
    }

    /**
     * Sends [document] to the printer as one job, drawing its pages as it goes. [onProgress] gets the number of pages
     * sent so far. The queue is read again afterwards so the job shows at once.
     */
    suspend fun print(document: PrintDocument, options: PrintOptions, onProgress: (sent: Int) -> Unit = {}): PrintResult {
        val s = setup ?: return PrintResult.Unreachable
        val link = PrinterLink(connector, s.host)
        val result = try {
            link.print(document.name, document.pageCount, options, onProgress) { i ->
                document.renderPage(i, options.paper.widthPx, options.paper.heightPx)
            }
            PrintResult.Sent
        } catch (e: PrinterException) {
            if (e.kind == PrinterException.Kind.Refused) PrintResult.Refused else PrintResult.Unreachable
        } catch (_: DocumentException) {
            PrintResult.BadDocument
        }
        if (result == PrintResult.Sent) refresh(link)
        return result
    }

    fun forget() {
        stop()
        store.clear()
        setup = null
        cancelAsked.clear()
        _ui.value = PrinterUi()
    }

    private fun replace(next: PrinterSetup) {
        stop()
        store.save(next)
        setup = next
        _ui.value = PrinterUi(host = next.host, name = next.name)
        update()
    }

    private fun update() {
        val s = setup
        if (s == null || !visible || !foreground) {
            stop()
            return
        }
        if (session?.isActive == true) return
        val link = PrinterLink(connector, s.host)
        session = scope.launch {
            _ui.update { it.copy(conn = if (it.conn == PrinterConn.Online) PrinterConn.Online else PrinterConn.Connecting) }
            while (true) {
                refresh(link)
                // Look again sooner while a cancel is winding down.
                delay(if (cancelAsked.isEmpty()) poll else CANCEL_POLL)
            }
        }
    }

    private suspend fun refresh(link: PrinterLink) {
        try {
            val status = link.status()
            val jobs = link.jobs()
            // A cancel is over once the job has left the queue, or after the printer has had long enough.
            val ids = jobs.map { it.id }.toSet()
            cancelAsked.entries.removeAll { (id, asked) -> id !in ids || asked.elapsedNow() > CANCEL_PATIENCE }
            _ui.update { it.copy(conn = PrinterConn.Online, printer = status, jobs = jobs, cancelling = cancelAsked.keys.toSet()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: PrinterException) {
            _ui.update { it.copy(conn = PrinterConn.Unreachable) }
        }
    }

    private fun stop() {
        session?.cancel()
        session = null
        _ui.update { if (it.conn == PrinterConn.Online || it.conn == PrinterConn.Connecting) it.copy(conn = PrinterConn.Idle) else it }
    }

    private companion object {
        const val SWEEP_WIDTH = 32
        val PROBE_TIMEOUT = 2.seconds
        val CANCEL_POLL = 1.5.seconds
        val CANCEL_PATIENCE = 30.seconds
    }
}

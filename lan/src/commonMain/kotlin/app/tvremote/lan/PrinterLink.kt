package app.tvremote.lan

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

enum class PrinterState { Idle, Printing, Stopped, Unknown }

enum class JobState { Waiting, OnHold, Printing, Stopped, Canceled, Aborted, Completed, Unknown }

data class PrinterStatus(
    val name: String,
    val model: String?,
    val state: PrinterState,
    /** The printer's own keywords, such as "media-empty-error"; "none" is dropped. */
    val reasons: List<String>,
    val message: String?,
    val accepting: Boolean,
    val queued: Int,
)

data class PrintJob(val id: Int, val name: String, val state: JobState, val user: String?)

/**
 * Talks to one printer over IPP (the printing protocol most network printers speak) on port 631. Each call is one
 * short HTTP request on its own connection, so a sleeping printer fails one call and the next call tries again.
 */
class PrinterLink(
    private val connector: LanConnector,
    private val host: String,
    private val port: Int = 631,
    private val path: String = "/ipp/print",
    private val answerTimeout: Duration = 5.seconds,
) {
    private var requestId = 0

    suspend fun status(): PrinterStatus {
        val response = call(
            Ipp.GET_PRINTER_ATTRIBUTES,
            listOf(
                ippKeyword(
                    "requested-attributes",
                    "printer-name", "printer-make-and-model", "printer-state", "printer-state-reasons",
                    "printer-state-message", "printer-is-accepting-jobs", "queued-job-count",
                ),
            ),
        )
        val g = response.groups(Ipp.PRINTER_GROUP).firstOrNull() ?: throw PrinterException(PrinterException.Kind.Protocol, "no printer attributes")
        return PrinterStatus(
            name = g.text("printer-name") ?: host,
            model = g.text("printer-make-and-model"),
            state = when (g.int("printer-state")) {
                3 -> PrinterState.Idle
                4 -> PrinterState.Printing
                5 -> PrinterState.Stopped
                else -> PrinterState.Unknown
            },
            reasons = g.texts("printer-state-reasons").filter { it != "none" },
            message = g.text("printer-state-message")?.takeIf { it.isNotBlank() },
            accepting = g.bool("printer-is-accepting-jobs") ?: true,
            queued = g.int("queued-job-count") ?: 0,
        )
    }

    /** Jobs that haven't finished, oldest first. */
    suspend fun jobs(): List<PrintJob> {
        val response = call(
            Ipp.GET_JOBS,
            listOf(
                ippKeyword("which-jobs", "not-completed"),
                ippKeyword("requested-attributes", "job-id", "job-name", "job-state", "job-originating-user-name"),
            ),
        )
        return response.groups(Ipp.JOB_GROUP).mapNotNull { g ->
            val id = g.int("job-id") ?: return@mapNotNull null
            PrintJob(
                id = id,
                name = g.text("job-name")?.takeIf { it.isNotBlank() } ?: "Document",
                state = when (g.int("job-state")) {
                    3 -> JobState.Waiting
                    4 -> JobState.OnHold
                    5 -> JobState.Printing
                    6 -> JobState.Stopped
                    7 -> JobState.Canceled
                    8 -> JobState.Aborted
                    9 -> JobState.Completed
                    else -> JobState.Unknown
                },
                user = g.text("job-originating-user-name"),
            )
        }.sortedBy { it.id }
    }

    /**
     * Cancels one job. Printers only let a job's own user cancel it, so [owner] is the job's originating user
     * (this phone's own jobs and ones sent from a computer alike). Throws [PrinterException.Kind.Refused] when
     * the printer says no (already finished, say).
     */
    suspend fun cancel(jobId: Int, owner: String? = null) {
        call(Ipp.CANCEL_JOB, listOf(ippInteger("job-id", jobId)), owner ?: USER)
    }

    /**
     * Prints [pageCount] pages as one job. [page] gives page `i` as a JPEG. The job is made first and the pages sent
     * into it one by one (so the queue shows one document); a printer that won't take that gets one job per page.
     * Returns the job's id. Throws [PrinterException]; a job that was started but not finished is cancelled.
     */
    suspend fun print(
        name: String,
        pageCount: Int,
        options: PrintOptions,
        onProgress: (sent: Int) -> Unit = {},
        page: suspend (Int) -> ByteArray,
    ): Int {
        require(pageCount > 0) { "no pages" }
        val settings = jobSettings(options)
        val jobId = try {
            call(Ipp.CREATE_JOB, listOf(ippName("job-name", name)), job = settings).groups(Ipp.JOB_GROUP).firstOrNull()?.int("job-id")
        } catch (e: PrinterException) {
            if (e.kind == PrinterException.Kind.Refused) null else throw e
        }
        if (jobId != null) {
            try {
                for (i in 0 until pageCount) {
                    call(
                        Ipp.SEND_DOCUMENT,
                        listOf(ippInteger("job-id", jobId), ippMime("document-format", JPEG), ippBoolean("last-document", i == pageCount - 1)),
                        data = page(i),
                        timeout = UPLOAD_TIMEOUT,
                    )
                    onProgress(i + 1)
                }
            } catch (e: Throwable) {
                runCatching { cancel(jobId, USER) }
                throw e
            }
            return jobId
        }
        var first = 0
        for (i in 0 until pageCount) {
            val title = if (pageCount == 1) name else "$name (${i + 1} of $pageCount)"
            val id = call(
                Ipp.PRINT_JOB,
                listOf(ippName("job-name", title), ippMime("document-format", JPEG)),
                job = settings,
                data = page(i),
                timeout = UPLOAD_TIMEOUT,
            ).groups(Ipp.JOB_GROUP).firstOrNull()?.int("job-id") ?: 0
            if (i == 0) first = id
            onProgress(i + 1)
        }
        return first
    }

    private fun jobSettings(o: PrintOptions): List<IppAttr> = listOf(
        ippInteger("copies", o.copies),
        ippKeyword("print-color-mode", if (o.color) "color" else "monochrome"),
        ippEnum("print-quality", o.quality.ipp),
        ippKeyword("media", o.paper.ipp),
        ippKeyword("print-scaling", "fit"),
    )

    private suspend fun call(
        operation: Int,
        extra: List<IppAttr>,
        user: String = USER,
        job: List<IppAttr> = emptyList(),
        data: ByteArray = ByteArray(0),
        timeout: Duration = answerTimeout,
    ): IppResponse {
        val id = ++requestId
        val body = Ipp.request(operation, id, "ipp://$host:$port$path", user, extra, job, data)
        val response = Ipp.parse(post(body, timeout))
        if (!Ipp.succeeded(response.status)) {
            throw PrinterException(PrinterException.Kind.Refused, "IPP status 0x${response.status.toString(16)}")
        }
        return response
    }

    private suspend fun post(body: ByteArray, timeout: Duration): ByteArray {
        val socket = try {
            connector.connect(host, port)
        } catch (e: AcException) {
            throw PrinterException(PrinterException.Kind.Unreachable, e.message)
        }
        try {
            val head = "POST $path HTTP/1.1\r\nHost: $host:$port\r\nContent-Type: application/ipp\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            return withTimeout(timeout) {
                socket.write(head.encodeToByteArray() + body)
                readResponse(socket)
            }
        } catch (e: AcException) {
            throw PrinterException(PrinterException.Kind.Unreachable, e.message)
        } catch (_: TimeoutCancellationException) {
            throw PrinterException(PrinterException.Kind.Unreachable, "no answer")
        } finally {
            socket.close()
        }
    }

    /** Reads one HTTP response (Content-Length, chunked, or until the printer closes) and returns its body. */
    private suspend fun readResponse(socket: LanSocket): ByteArray {
        var data = ByteArray(0)
        var headerEnd = -1
        var length = -1
        var chunked = false
        while (true) {
            if (headerEnd < 0) {
                headerEnd = indexOfBlankLine(data)
                if (headerEnd >= 0) {
                    val lines = data.decodeToString(0, headerEnd).split("\r\n")
                    val code = lines.first().split(' ').getOrNull(1)?.toIntOrNull()
                        ?: throw PrinterException(PrinterException.Kind.Protocol, "not an HTTP response")
                    if (code != 200) throw PrinterException(PrinterException.Kind.Protocol, "HTTP $code")
                    for (line in lines.drop(1)) {
                        val name = line.substringBefore(':').trim().lowercase()
                        val value = line.substringAfter(':', "").trim()
                        if (name == "content-length") length = value.toIntOrNull() ?: -1
                        if (name == "transfer-encoding" && value.lowercase().contains("chunked")) chunked = true
                    }
                }
            }
            if (headerEnd >= 0) {
                val start = headerEnd + 4
                if (chunked) {
                    decodeChunks(data, start)?.let { return it }
                } else if (length >= 0 && data.size - start >= length) {
                    return data.copyOfRange(start, start + length)
                }
            }
            val more = socket.read()
            if (more == null) {
                // The printer closed: that ends a body with no stated length.
                if (headerEnd >= 0 && !chunked && length < 0) return data.copyOfRange(headerEnd + 4, data.size)
                throw PrinterException(PrinterException.Kind.Unreachable, "connection closed early")
            }
            data += more
        }
    }

    private fun indexOfBlankLine(data: ByteArray): Int {
        for (i in 0..data.size - 4) {
            if (data[i] == '\r'.code.toByte() && data[i + 1] == '\n'.code.toByte() &&
                data[i + 2] == '\r'.code.toByte() && data[i + 3] == '\n'.code.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    /** The joined chunks from [start], or null while the last chunk hasn't arrived. */
    private fun decodeChunks(data: ByteArray, start: Int): ByteArray? {
        var i = start
        var out = ByteArray(0)
        while (true) {
            var eol = -1
            for (j in i until data.size - 1) {
                if (data[j] == '\r'.code.toByte() && data[j + 1] == '\n'.code.toByte()) {
                    eol = j
                    break
                }
            }
            if (eol < 0) return null
            val size = data.decodeToString(i, eol).substringBefore(';').trim().toIntOrNull(16)
                ?: throw PrinterException(PrinterException.Kind.Protocol, "bad chunk size")
            i = eol + 2
            if (size == 0) return out
            if (data.size < i + size + 2) return null
            out += data.copyOfRange(i, i + size)
            i += size + 2
        }
    }

    private companion object {
        /** Whom requests come from, when no job's owner applies. */
        const val USER = "phone"
        const val JPEG = "image/jpeg"

        /** A page is a megabyte or two over Wi-Fi, and the printer answers only once it has it all. */
        val UPLOAD_TIMEOUT = 60.seconds
    }
}

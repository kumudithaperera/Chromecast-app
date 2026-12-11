package app.tvremote.lan

/** The words the printer screens use for the printer's own states and codes. Both apps use these. */
object PrinterChoices {
    private val known = mapOf(
        "media-empty" to "Out of paper",
        "media-needed" to "Needs paper",
        "media-jam" to "Paper jam",
        "input-tray-missing" to "Paper tray missing",
        "cover-open" to "Cover open",
        "door-open" to "Cover open",
        "marker-supply-empty" to "Out of ink",
        "toner-empty" to "Out of ink",
        "marker-supply-low" to "Ink is low",
        "toner-low" to "Ink is low",
        "marker-waste-full" to "Ink waste pad is full",
        "marker-waste-almost-full" to "Ink waste pad is almost full",
        "offline" to "Printer is offline",
        "shutdown" to "Printer is switching off",
        "paused" to "Printing is paused",
        "connecting-to-device" to "Connecting",
    )

    /** What is wrong, in plain words. Empty when nothing is. Routine reports the printer makes are left out. */
    fun problems(printer: PrinterStatus): List<String> =
        printer.reasons.mapNotNull { reason ->
            val base = reason.removeSuffix("-error").removeSuffix("-warning").removeSuffix("-report")
            known[base] ?: if (reason.endsWith("-error") || reason.endsWith("-warning")) humanize(base) else null
        }.distinct()

    private fun humanize(keyword: String): String = keyword.replace('-', ' ').replaceFirstChar { it.uppercase() }

    /** The header's status line. */
    fun status(ui: PrinterUi): String = when (ui.conn) {
        PrinterConn.Idle -> ui.name ?: ui.host ?: "Not set up"
        PrinterConn.Connecting -> "Connecting…"
        PrinterConn.Unreachable -> "Not connected"
        PrinterConn.Online -> ui.printer?.let { p ->
            problems(p).firstOrNull() ?: when (p.state) {
                PrinterState.Idle -> if (ui.jobs.isEmpty()) "Ready" else "Ready · ${ui.jobs.size} waiting"
                PrinterState.Printing -> "Printing"
                PrinterState.Stopped -> "Stopped"
                PrinterState.Unknown -> "Connected"
            }
        } ?: "Connected"
    }

    fun jobState(state: JobState): String = when (state) {
        JobState.Waiting -> "Waiting"
        JobState.OnHold -> "On hold"
        JobState.Printing -> "Printing"
        JobState.Stopped -> "Stopped"
        JobState.Canceled -> "Cancelled"
        JobState.Aborted -> "Failed"
        JobState.Completed -> "Done"
        JobState.Unknown -> "Queued"
    }

    /** Jobs still in the queue can be cancelled; the printer decides if it is too late. */
    fun canCancel(job: PrintJob): Boolean =
        job.state != JobState.Canceled && job.state != JobState.Aborted && job.state != JobState.Completed
}

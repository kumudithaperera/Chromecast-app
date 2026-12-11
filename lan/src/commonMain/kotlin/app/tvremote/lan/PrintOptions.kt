package app.tvremote.lan

enum class PrintQuality(val label: String, internal val ipp: Int) {
    Draft("Draft", 3),
    Normal("Normal", 4),
    High("High", 5),
}

/** A sheet the printer takes. [widthPx] and [heightPx] are the page at 300 dpi, which is what this printer prints at. */
enum class Paper(val label: String, internal val ipp: String, val widthPx: Int, val heightPx: Int) {
    A4("A4", "iso_a4_210x297mm", 2480, 3508),
    Letter("Letter", "na_letter_8.5x11in", 2550, 3300),
    Photo("4×6 photo", "na_index-4x6_4x6in", 1200, 1800),
}

data class PrintOptions(
    val copies: Int = 1,
    /** False prints in black and white only. */
    val color: Boolean = true,
    val quality: PrintQuality = PrintQuality.Normal,
    val paper: Paper = Paper.A4,
) {
    init {
        require(copies in MIN_COPIES..MAX_COPIES) { "copies" }
    }

    companion object {
        const val MIN_COPIES = 1
        const val MAX_COPIES = 99
    }
}

/** A page couldn't be drawn (damaged file, out of memory). */
class DocumentException(message: String) : Exception(message)

/**
 * Something to print: a PDF or a picture, opened by the phone. Printers like this one don't read PDF, so each page
 * is drawn to a picture the phone makes; the printer is sent those.
 */
interface PrintDocument {
    /** The file's name, for the print queue. */
    val name: String
    val pageCount: Int

    /**
     * Page [index] (from 0) as a JPEG [widthPx] by [heightPx], white all round: the whole page, centred and as large
     * as fits, turned a quarter if that makes it larger. Slow; call from a background thread.
     */
    suspend fun renderPage(index: Int, widthPx: Int, heightPx: Int): ByteArray

    /** Page [index] as a JPEG no more than [maxPx] on a side, for the screen. */
    suspend fun preview(index: Int, maxPx: Int): ByteArray

    fun close()
}

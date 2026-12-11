package app.tvremote.shared

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.tvremote.lan.DocumentException
import app.tvremote.lan.PrintDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

/** A file opened by Swift, as the printer code sees it. Drawing runs off the main thread. */
internal class IosPrintDocument(private val document: IosDocument) : PrintDocument {
    override val name: String = document.name
    override val pageCount: Int = document.pageCount

    override suspend fun renderPage(index: Int, widthPx: Int, heightPx: Int): ByteArray = withContext(Dispatchers.Default) {
        document.renderPage(index, widthPx, heightPx)?.toByteArray() ?: throw DocumentException("page ${index + 1} can't be drawn")
    }

    override suspend fun preview(index: Int, maxPx: Int): ByteArray = withContext(Dispatchers.Default) {
        // A sheet in A4's shape, so the preview shows the page as it will sit on the paper.
        val height = maxPx
        val width = (maxPx * 2480.0 / 3508.0).toInt()
        document.renderPage(index, width, height)?.toByteArray() ?: throw DocumentException("page ${index + 1} can't be drawn")
    }

    override fun close() = document.close()
}

/** A JPEG from [IosPrintDocument.preview] as something Compose can draw, or null if it won't decode. */
internal fun decodePreview(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

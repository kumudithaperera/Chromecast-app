package app.tvremote.phone.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.tvremote.lan.DocumentException
import app.tvremote.lan.PrintDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Opens a PDF or a picture handed to the app, as something the printer code can draw pages from. */
object PrintFiles {
    /** The file's display name, or null if the provider doesn't give one. */
    fun nameOf(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment

    /** Null when [uri] isn't a PDF or a picture this phone can read. Copies the file first; call off the main thread. */
    fun open(context: Context, uri: Uri): PrintDocument? {
        val name = nameOf(context, uri) ?: "Document"
        val folder = File(context.cacheDir, "print-${UUID.randomUUID()}").apply { mkdirs() }
        val copy = File(folder, "file")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } } ?: return null
        } catch (_: Exception) {
            folder.deleteRecursively()
            return null
        }
        val document = runCatching { pdf(name, copy, folder) }.getOrNull() ?: runCatching { picture(name, copy, folder) }.getOrNull()
        if (document == null) folder.deleteRecursively()
        return document
    }

    private fun pdf(name: String, file: File, folder: File): PrintDocument? {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (e: Exception) {
            descriptor.close()
            return null
        }
        if (renderer.pageCount == 0) {
            renderer.close()
            return null
        }
        return PdfSheets(name, renderer, folder)
    }

    private fun picture(name: String, file: File, folder: File): PrintDocument? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return PictureSheet(name, file, folder, bounds.outWidth, bounds.outHeight)
    }
}

/** Where a page of [content] size goes on a [sheetW] by [sheetH] sheet: as large as fits, centred, turned a quarter if that fits larger. */
private class Fit(sheetW: Int, sheetH: Int, contentW: Double, contentH: Double) {
    val turn = (contentW > contentH) != (sheetW > sheetH)
    private val roomW = if (turn) sheetH else sheetW
    private val roomH = if (turn) sheetW else sheetH
    private val scale = minOf(roomW / contentW, roomH / contentH)
    val width = maxOf(1, (contentW * scale).toInt())
    val height = maxOf(1, (contentH * scale).toInt())
    val left = (roomW - width) / 2
    val top = (roomH - height) / 2
    val sheetWidth = sheetW

    /** Draws [content] onto a new white sheet, then returns it as JPEG. */
    fun sheet(sheetW: Int, sheetH: Int, content: Bitmap): ByteArray {
        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)
            if (turn) {
                canvas.translate(sheetWidth.toFloat(), 0f)
                canvas.rotate(90f)
            }
            canvas.drawBitmap(content, null, Rect(left, top, left + width, top + height), null)
            return ByteArrayOutputStream().also { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        } finally {
            sheet.recycle()
        }
    }
}

private fun previewSize(maxPx: Int) = (maxPx * 2480.0 / 3508.0).toInt() to maxPx

private class PdfSheets(override val name: String, private val renderer: PdfRenderer, private val folder: File) : PrintDocument {
    override val pageCount: Int = renderer.pageCount

    // PdfRenderer allows one open page at a time.
    private val lock = Mutex()

    override suspend fun renderPage(index: Int, widthPx: Int, heightPx: Int): ByteArray = withContext(Dispatchers.Default) {
        lock.withLock {
            try {
                renderer.openPage(index).use { page ->
                    val fit = Fit(widthPx, heightPx, page.width.toDouble(), page.height.toDouble())
                    val content = Bitmap.createBitmap(fit.width, fit.height, Bitmap.Config.ARGB_8888)
                    try {
                        content.eraseColor(Color.WHITE)
                        val matrix = Matrix().apply { setScale(fit.width / page.width.toFloat(), fit.height / page.height.toFloat()) }
                        page.render(content, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        fit.sheet(widthPx, heightPx, content)
                    } finally {
                        content.recycle()
                    }
                }
            } catch (e: Exception) {
                throw DocumentException("page ${index + 1} can't be drawn")
            } catch (e: OutOfMemoryError) {
                throw DocumentException("page ${index + 1} is too large to draw")
            }
        }
    }

    override suspend fun preview(index: Int, maxPx: Int): ByteArray {
        val (w, h) = previewSize(maxPx)
        return renderPage(index, w, h)
    }

    override fun close() {
        runCatching { renderer.close() }
        folder.deleteRecursively()
    }
}

private class PictureSheet(
    override val name: String,
    private val file: File,
    private val folder: File,
    private val width: Int,
    private val height: Int,
) : PrintDocument {
    override val pageCount: Int = 1

    /** The photo's orientation tag, as a quarter-turn count and whether it's mirrored. */
    private val matrix: Matrix = Matrix().also { m ->
        val tag = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        when (tag) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
    }
    private val quarterTurn = FloatArray(9).let { v ->
        matrix.getValues(v)
        // A quarter or three-quarter turn swaps width and height.
        v[Matrix.MSKEW_X] != 0f
    }

    override suspend fun renderPage(index: Int, widthPx: Int, heightPx: Int): ByteArray = withContext(Dispatchers.Default) {
        val contentW = (if (quarterTurn) height else width).toDouble()
        val contentH = (if (quarterTurn) width else height).toDouble()
        val fit = Fit(widthPx, heightPx, contentW, contentH)
        // Read the picture no bigger than needed: a 48-megapixel photo isn't loaded to print on a 9-megapixel sheet.
        val longest = maxOf(fit.width, fit.height)
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= longest) sample *= 2
        val decoded = try {
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: OutOfMemoryError) {
            null
        } ?: throw DocumentException("this picture can't be read")
        val turned = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (turned !== decoded) decoded.recycle()
        try {
            fit.sheet(widthPx, heightPx, turned)
        } finally {
            turned.recycle()
        }
    }

    override suspend fun preview(index: Int, maxPx: Int): ByteArray {
        val (w, h) = previewSize(maxPx)
        return renderPage(index, w, h)
    }

    override fun close() {
        folder.deleteRecursively()
    }
}

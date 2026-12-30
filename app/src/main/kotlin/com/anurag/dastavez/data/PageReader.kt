package com.anurag.dastavez.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.anurag.dastavez.core.files.OfficeText
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Turns PDFs and images into page pictures, and reads their text on the phone. */
class PageReader {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun pageCount(file: File): Int = withContext(Dispatchers.IO) {
        if (!file.isPdf()) 1 else openPdf(file) { it.pageCount }
    }

    suspend fun page(file: File, index: Int, width: Int = 1600): Bitmap = withContext(Dispatchers.IO) {
        if (file.isPdf()) openPdf(file) { render(it, index, width) } else decodeImage(file, width)
    }

    suspend fun readText(file: File, maxPages: Int = 5): String = readText(file, maxPages) { false }

    /** Stops as soon as [enough] says the text so far is sufficient, which saves most of the work. */
    suspend fun readText(file: File, maxPages: Int, enough: suspend (String) -> Boolean): String {
        val extension = file.extension.lowercase()
        if (!FileTypes.hasPages(extension)) {
            return withContext(Dispatchers.IO) { file.inputStream().use { OfficeText.read(it, extension) } }.take(MAX_TEXT)
        }
        val pages = minOf(pageCount(file), maxPages)
        val text = StringBuilder()
        for (index in 0 until pages) {
            text.appendLine(ownText(file, index) ?: recognize(file, index))
            if (index < pages - 1 && enough(text.toString())) break
        }
        return text.toString().trim().take(MAX_TEXT)
    }

    /** Digital PDFs already contain their text. Android can hand it over from version 15. */
    private suspend fun ownText(file: File, index: Int): String? {
        if (Build.VERSION.SDK_INT < 35 || !file.isPdf()) return null
        return withContext(Dispatchers.IO) {
            openPdf(file) { pdf -> pdf.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } } }
        }.takeIf { text -> text.count { it.isLetterOrDigit() } > 80 } // Less than this is usually a scan with a stamp.
    }

    private suspend fun recognize(file: File, index: Int): String {
        val bitmap = page(file, index)
        // One difficult page must not hold up a whole scan. After a timeout the reader may still use the picture, so it is not recycled.
        val text = withTimeoutOrNull(MAX_PAGE_TIME) { recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text } ?: return ""
        bitmap.recycle()
        return text
    }

    private fun <T> openPdf(file: File, block: (PdfRenderer) -> T): T {
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                return PdfRenderer(descriptor).use(block)
            }
        } catch (e: SecurityException) {
            throw IOException("This PDF is password protected, so the app cannot read or show it.", e)
        }
    }

    private fun render(pdf: PdfRenderer, index: Int, width: Int): Bitmap = pdf.openPage(index).use { page ->
        val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(1, width * 4)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    // ImageDecoder also applies the photo's rotation.
    private fun decodeImage(file: File, width: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(maxOf(1, info.size.width / width))
        }

    private fun File.isPdf() = extension.equals("pdf", ignoreCase = true)

    private companion object {
        const val MAX_TEXT = 50_000
        const val MAX_PAGE_TIME = 30_000L
    }
}

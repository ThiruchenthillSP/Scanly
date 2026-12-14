package com.scanly.app.scan

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.scanly.app.data.Doc
import com.scanly.app.data.Page
import com.scanly.app.data.Repo
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object Exporter {

    private fun shareDir(c: Context) = File(c.cacheDir, "shared").also { it.mkdirs() }
    private fun safe(n: String) = n.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "Scan" }

    /** size: 0 A4, 1 Letter, 2 fit image.  quality: 0 low, 1 medium, 2 high. */
    fun pdf(c: Context, doc: Doc, pages: List<Page> = doc.pages, size: Int, quality: Int): File {
        val maxSide = intArrayOf(1240, 1800, 2600)[quality]
        val jq = intArrayOf(65, 80, 92)[quality]
        val pdf = PdfDocument()
        pages.forEachIndexed { i, pg ->
            val src = BitmapFactory.decodeFile(Repo.out(doc.id, pg.id).path) ?: return@forEachIndexed
            val bmp = Imaging.scaled(src, maxSide)
            val land = bmp.width > bmp.height
            var pw: Int; var ph: Int
            when (size) {
                0 -> { pw = 595; ph = 842 }
                1 -> { pw = 612; ph = 792 }
                else -> { val k = 842f / maxOf(bmp.width, bmp.height); pw = (bmp.width * k).toInt(); ph = (bmp.height * k).toInt() }
            }
            if (size != 2 && land) { val t = pw; pw = ph; ph = t }
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
            val cv = page.canvas
            cv.drawColor(Color.WHITE)
            val s = minOf(pw / bmp.width.toFloat(), ph / bmp.height.toFloat())
            val dw = bmp.width * s; val dh = bmp.height * s
            // re-encode so the PDF embeds a JPEG at the requested quality
            val jpg = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, jq, it) }.toByteArray()
            val b2 = BitmapFactory.decodeByteArray(jpg, 0, jpg.size)
            cv.drawBitmap(b2, null, RectF((pw - dw) / 2, (ph - dh) / 2, (pw + dw) / 2, (ph + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            pdf.finishPage(page)
            src.recycle()
        }
        val f = File(shareDir(c), safe(doc.name) + ".pdf")
        FileOutputStream(f).use { pdf.writeTo(it) }
        pdf.close()
        return f
    }

    fun images(c: Context, doc: Doc, pages: List<Page> = doc.pages): List<File> = pages.mapIndexed { i, p ->
        val f = File(shareDir(c), "${safe(doc.name)}_${i + 1}.jpg")
        Repo.out(doc.id, p.id).copyTo(f, true); f
    }

    fun text(c: Context, doc: Doc): File {
        val f = File(shareDir(c), safe(doc.name) + ".txt")
        f.writeText(doc.pages.mapIndexed { i, p -> "--- Page ${i + 1} ---\n${p.ocr}" }.joinToString("\n\n"))
        return f
    }

    fun share(c: Context, files: List<File>, mime: String) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(c, c.packageName + ".fileprovider", it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = mime
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        c.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Saves a file into Downloads/Scanly (scoped storage, no permission needed on API 29+). */
    fun saveToDownloads(c: Context, f: File, mime: String): Boolean = runCatching {
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, f.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Scanly")
        }
        val uri: Uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
        c.contentResolver.openOutputStream(uri)!!.use { o -> FileInputStream(f).use { it.copyTo(o) } }
        true
    }.getOrDefault(false)

    fun saveImagesToGallery(c: Context, files: List<File>): Boolean = runCatching {
        files.forEach { f ->
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Scanly")
            }
            val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
            c.contentResolver.openOutputStream(uri)!!.use { o -> FileInputStream(f).use { it.copyTo(o) } }
        }
        true
    }.getOrDefault(false)

    fun print(c: Context, f: File) {
        val pm = c.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(f.name, object : PrintDocumentAdapter() {
            override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, cs: CancellationSignal?, cb: LayoutResultCallback, e: Bundle?) {
                if (cs?.isCanceled == true) cb.onLayoutCancelled()
                else cb.onLayoutFinished(PrintDocumentInfo.Builder(f.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(p: Array<out PageRange>?, d: ParcelFileDescriptor, cs: CancellationSignal?, cb: WriteResultCallback) {
                FileInputStream(f).use { i -> FileOutputStream(d.fileDescriptor).use { i.copyTo(it) } }
                cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            }
        }, null)
    }

    // ---------- OCR ----------

    /** script: 0 Latin, 1 Devanagari, 2 Chinese, 3 Japanese, 4 Korean. Runs fully on-device. */
    suspend fun ocr(file: File, script: Int = 0): String {
        val bmp = Imaging.decode(file, 2600) ?: return ""
        val rec = when (script) {
            1 -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            2 -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            3 -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
            4 -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
            else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        return try { rec.process(InputImage.fromBitmap(bmp, 0)).await().text } finally { rec.close(); bmp.recycle() }
    }

    // ---------- import ----------

    fun importImage(c: Context, uri: Uri, dest: File): Boolean = runCatching {
        c.contentResolver.openInputStream(uri)!!.use { i -> FileOutputStream(dest).use { i.copyTo(it) } }; true
    }.getOrDefault(false)

    /** Renders every page of a PDF into JPEG files; returns the file list. */
    fun importPdf(c: Context, uri: Uri, destFor: (Int) -> File): Int {
        val pfd = c.contentResolver.openFileDescriptor(uri, "r") ?: return 0
        pfd.use {
            PdfRenderer(it).use { r ->
                for (i in 0 until r.pageCount) r.openPage(i).use { pg ->
                    val w = 1654; val h = (w * pg.height / pg.width.toFloat()).toInt()
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(b).drawColor(Color.WHITE)
                    pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    FileOutputStream(destFor(i)).use { o -> b.compress(Bitmap.CompressFormat.JPEG, 92, o) }
                    b.recycle()
                }
                return r.pageCount
            }
        }
    }
}

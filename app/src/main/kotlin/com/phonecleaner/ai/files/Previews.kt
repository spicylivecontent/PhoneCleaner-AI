package com.phonecleaner.ai.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ThumbnailUtils
import android.os.ParcelFileDescriptor
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

/** Makes small versions of files: for comparing pictures, and for Claude when the user has asked. */
object Previews {
    private fun small(path: String, side: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= side) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Null when the picture cannot be read or is almost one colour. */
    fun fingerprint(path: String): Long? = runCatching {
        val b = small(path, 64) ?: return null
        val s = Bitmap.createScaledBitmap(b, 9, 8, true)
        val grey = IntArray(72) { i ->
            val c = s.getPixel(i % 9, i / 9)
            (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        }
        if (Similar.flat(grey)) null else Similar.fingerprint(grey)
    }.getOrNull()

    private fun jpeg(b: Bitmap, side: Int): ByteArray {
        val scale = minOf(1.0, side.toDouble() / maxOf(b.width, b.height))
        val s = if (scale < 1) Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true) else b
        return ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
    }

    private fun pdf(f: File): ByteArray? = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            if (r.pageCount == 0) return null
            r.openPage(0).use { page ->
                val scale = 768.0 / maxOf(page.width, page.height)
                val b = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                jpeg(b, 768)
            }
        }
    }

    /** The beginning of the text in a modern Office or OpenDocument file. */
    private fun office(f: File, entry: String): String? = ZipFile(f).use { z ->
        val e = z.getEntry(entry) ?: return null
        val raw = z.getInputStream(e).use { s ->
            val buf = ByteArray(60_000)
            var n = 0
            while (n < buf.size) {
                val r = s.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            String(buf, 0, n, Charsets.UTF_8)
        }
        raw.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(TEXT)
    }

    fun of(i: FileItem): Preview = runCatching {
        val f = File(i.path)
        when (i.kind) {
            FileKind.IMAGE -> Preview(i, small(i.path, 512)?.let { jpeg(it, 512) })
            FileKind.VIDEO -> Preview(i, jpeg(ThumbnailUtils.createVideoThumbnail(f, Size(512, 512), null), 512))
            else -> when (i.name.substringAfterLast('.').lowercase()) {
                "pdf" -> Preview(i, pdf(f))
                "docx" -> Preview(i, text = office(f, "word/document.xml"))
                "xlsx" -> Preview(i, text = office(f, "xl/sharedStrings.xml"))
                "pptx" -> Preview(i, text = office(f, "ppt/slides/slide1.xml"))
                "odt", "ods", "odp" -> Preview(i, text = office(f, "content.xml"))
                "txt", "md", "csv", "rtf" -> Preview(i, text = f.inputStream().use { s ->
                    val b = ByteArray(TEXT * 2)
                    val n = s.read(b)
                    if (n <= 0) "" else String(b, 0, n, Charsets.UTF_8).take(TEXT)
                })
                else -> Preview(i)
            }
        }
        // Damaged files must not stop the rest: then Claude only gets the name.
    }.getOrDefault(Preview(i))

    private const val TEXT = 1500
}

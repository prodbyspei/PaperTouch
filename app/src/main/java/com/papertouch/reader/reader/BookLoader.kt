package com.papertouch.reader.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

sealed class LoadedBook {
    abstract val title: String

    data class TextBook(
        override val title: String,
        val chapters: List<BookChapter>
    ) : LoadedBook()

    data class PdfBook(
        override val title: String,
        val uri: Uri,
        val pageCount: Int
    ) : LoadedBook()
}

data class BookChapter(
    val title: String,
    val content: String
)

object BookLoader {

    fun createDemoBook(): LoadedBook.TextBook {
        return LoadedBook.TextBook(
            title = "PaperTouch Demo • Yolculuk",
            chapters = listOf(
                BookChapter(
                    title = "BÖLÜM 1: YOLCULUK",
                    content = """Güneşin altında, rüzgarın fısıltısıyla başlayan bu hikaye, sessiz adımlarla devam ediyordu. Her sayfa, yeni bir dünyanın kapısını aralıyordu. Zaman, sayfaların arasında yavaşlıyor, kelimeler canlanıyordu.

Dijital ekranların göz yoran keskinliği yerini sakin, dokulu ve dingin bir yüzeye bıraktığında okumak yeniden gerçek bir zevke dönüşür. Şu an ekranında çalışan PaperTouch Mat Motoru, her pikselin dinamik aralığını sıkıştırıyor, saf beyazın parlaklığını kırıyor ve mürekkebi kağıda emilmiş gibi yumuşatıyor.

Yukarıdaki veya aşağıdaki tek bir dokunuşla "PARLAK" ve "MAT" modlar arasındaki farkı canlı olarak görebilirsin. Özellikle ortam ışığı sensörü açıkken, odanın ışığı değiştikçe kağıdın sıcaklığı da gerçek bir kitap sayfası gibi tepki verir.

Kendi kitabını test etmek için alt menüdeki "Kitap Aç" butonuna dokunup telefonundaki herhangi bir PDF, EPUB veya TXT dosyasını seçebilirsin."""
                ),
                BookChapter(
                    title = "BÖLÜM 2: KAĞIDIN FİZİĞİ",
                    content = """Gerçek bir kitap kendi ışığını üretmez; yalnızca üzerine düşen ışığı yansıtır. Telefon ekranları ise doğrudan gözüne ışık gönderen küçük birer fener gibidir.

Göz yorgunluğunun en büyük sebebi yalnızca mavi ışık değil, saf siyah (#000000) ile saf beyaz (#FFFFFF) arasındaki yapay ve aşırı kontrasttır. Gerçek mat kağıtta siyah mürekkep hiçbir zaman tam karanlık değildir; hafif bir kömür grisi tonundadır. Kağıt lifleri ise mikroskobik dokusuyla ışığı yumuşatır.

PaperTouch, GPU üzerinde çalışan özel AGSL shader katmanı sayesinde tam olarak bu kağıt fiziğini gerçek zamanlı olarak taklit eder. Renkli bir görsele veya grafiğe geldiğinde tek tıkla Parlak Mod'a geçip tüm canlılığı geri alabilir, okumaya döndüğünde tekrar Mat Mod'a geçebilirsin."""
                )
            )
        )
    }

    suspend fun loadFromUri(context: Context, uri: Uri): Result<LoadedBook> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = getFileName(context, uri) ?: "Adsız Kitap"
            val lower = fileName.lowercase()
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()

            when {
                lower.endsWith(".pdf") || mime.contains("pdf") -> loadPdf(context, uri, fileName)
                lower.endsWith(".epub") || mime.contains("epub") -> loadEpub(context, uri, fileName)
                else -> loadTxt(context, uri, fileName)
            }
        }
    }

    private fun loadPdf(context: Context, uri: Uri, title: String): LoadedBook.PdfBook {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: error("PDF dosyası açılamadı.")
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                return LoadedBook.PdfBook(
                    title = title.removeSuffix(".pdf"),
                    uri = uri,
                    pageCount = renderer.pageCount
                )
            }
        }
    }

    suspend fun renderPdfPage(
        context: Context,
        uri: Uri,
        pageIndex: Int,
        targetWidth: Int
    ): Bitmap? = withContext(Dispatchers.IO) {
        val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext null
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (pageIndex !in 0 until renderer.pageCount) return@withContext null
                renderer.openPage(pageIndex).use { page ->
                    val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(targetWidth, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    }

    private fun loadEpub(context: Context, uri: Uri, title: String): LoadedBook.TextBook {
        val chapters = mutableListOf<Pair<String, String>>()
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: error("EPUB dosyası okunamadı.")

        inputStream.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm"))) {
                        val rawHtml = zis.bufferedReader(Charsets.UTF_8).readText()
                        val plainText = HtmlCompat.fromHtml(
                            rawHtml,
                            HtmlCompat.FROM_HTML_MODE_LEGACY
                        ).toString().replace(Regex("\\n{3,}"), "\n\n").trim()


                        if (plainText.length > 40) {
                            chapters.add(entry.name to plainText)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val sortedChapters = chapters
            .sortedBy { it.first }
            .mapIndexed { index, (_, text) ->
                BookChapter(
                    title = "Bölüm ${index + 1}",
                    content = text
                )
            }

        if (sortedChapters.isEmpty()) {
            error("Bu EPUB dosyasında okunabilir metin bölümü bulunamadı.")
        }

        return LoadedBook.TextBook(
            title = title.removeSuffix(".epub"),
            chapters = sortedChapters
        )
    }

    private fun loadTxt(context: Context, uri: Uri, title: String): LoadedBook.TextBook {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: error("Metin dosyası okunamadı.")

        val fullText = inputStream.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
        }.trim()

        // Uzun metinleri rahat okumak için ~4000 karakterlik sayfalara böl
        val chunks = fullText.chunked(4000).mapIndexed { idx, chunk ->
            BookChapter(
                title = "Sayfa ${idx + 1}",
                content = chunk
            )
        }

        return LoadedBook.TextBook(
            title = title.removeSuffix(".txt"),
            chapters = chunks.ifEmpty { listOf(BookChapter("Boş Dosya", "Bu dosya boş görünüyor.")) }
        )
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                return cursor.getString(nameIndex)
            }
        }
        return uri.lastPathSegment
    }
}

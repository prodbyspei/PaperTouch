package com.papertouch.reader.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.papertouch.reader.notes.AnnotationStore
import com.papertouch.reader.notes.BookAnnotation
import com.papertouch.reader.notes.HighlightColor
import kotlin.random.Random

enum class QuoteTheme(
    val title: String,
    val bgColor: Int,
    val textColor: Int,
    val accentColor: Int,
    val subtleColor: Int
) {
    PAPER_CREAM(
        title = "Kağıt",
        bgColor = 0xFFF3ECE0.toInt(),
        textColor = 0xFF26231F.toInt(),
        accentColor = 0xFF8C6D46.toInt(),
        subtleColor = 0xFF7D7468.toInt()
    ),
    MIDNIGHT_INK(
        title = "Gece",
        bgColor = 0xFF191816.toInt(),
        textColor = 0xFFECE6DA.toInt(),
        accentColor = 0xFFC5A368.toInt(),
        subtleColor = 0xFF9C9488.toInt()
    ),
    BOTANICAL_SAGE(
        title = "Adaçayı",
        bgColor = 0xFFDCE2D8.toInt(),
        textColor = 0xFF1E2A22.toInt(),
        accentColor = 0xFF4F6B57.toInt(),
        subtleColor = 0xFF5D6D62.toInt()
    ),
    GALLERY_WHITE(
        title = "Minimal",
        bgColor = 0xFFF8F7F4.toInt(),
        textColor = 0xFF1A1A1A.toInt(),
        accentColor = 0xFF555555.toInt(),
        subtleColor = 0xFF888888.toInt()
    )
}

private data class LiveSelection(
    val paragraphIndex: Int,
    val startChar: Int,
    val endChar: Int,
    val existing: BookAnnotation? = null
)

private fun findWordBounds(text: String, offset: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    val safe = offset.coerceIn(0, text.lastIndex)
    var start = safe
    var end = safe
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    while (end < text.length && !text[end].isWhitespace()) end++
    if (start == end && end < text.length) end++
    return start to end
}

private fun expandStartLeft(text: String, currentStart: Int): Int {
    var i = (currentStart - 1).coerceAtLeast(0)
    while (i > 0 && text[i].isWhitespace()) i--
    while (i > 0 && !text[i - 1].isWhitespace()) i--
    return i
}

private fun shrinkStartRight(text: String, currentStart: Int, currentEnd: Int): Int {
    var i = currentStart
    while (i < currentEnd && !text[i].isWhitespace()) i++
    while (i < currentEnd && text[i].isWhitespace()) i++
    return if (i < currentEnd) i else currentStart
}

private fun shrinkEndLeft(text: String, currentStart: Int, currentEnd: Int): Int {
    var i = (currentEnd - 1).coerceAtLeast(currentStart)
    while (i > currentStart && !text[i].isWhitespace()) i--
    while (i > currentStart && text[i].isWhitespace()) i--
    val candidate = i + 1
    return if (candidate > currentStart) candidate else currentEnd
}

private fun expandEndRight(text: String, currentEnd: Int): Int {
    var i = currentEnd.coerceAtMost(text.length)
    while (i < text.length && text[i].isWhitespace()) i++
    while (i < text.length && !text[i].isWhitespace()) i++
    return i
}

private fun findSentenceBounds(text: String, start: Int, end: Int): Pair<Int, Int> {
    if (text.isEmpty()) return 0 to 0
    var s = start.coerceIn(0, text.lastIndex)
    while (s > 0 && text[s - 1] !in charArrayOf('.', '!', '?', '\n')) s--
    while (s < text.length && text[s].isWhitespace()) s++

    var e = end.coerceIn(s, text.length)
    while (e < text.length && text[e] !in charArrayOf('.', '!', '?', '\n')) e++
    if (e < text.length && text[e] in charArrayOf('.', '!', '?')) e++
    return s to e
}

fun renderQuoteCardBitmap(
    quote: String,
    bookTitle: String,
    pageLabel: String,
    theme: QuoteTheme
): Bitmap {
    val width = 1080
    val height = 1920
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    canvas.drawColor(theme.bgColor)

    val grainPaint = Paint()
    val rng = Random(42)
    for (i in 0 until 7500) {
        val x = rng.nextFloat() * width
        val y = rng.nextFloat() * height
        grainPaint.color = if (rng.nextBoolean()) 0x0A000000 else 0x0AFFFFFF
        canvas.drawCircle(x, y, rng.nextFloat() * 2.2f + 0.6f, grainPaint)
    }

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = theme.accentColor
        alpha = 70
    }
    canvas.drawRoundRect(RectF(68f, 110f, width - 68f, height - 110f), 28f, 28f, borderPaint)

    val topLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.subtleColor
        textSize = 26f
        letterSpacing = 0.28f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText("KİTAP ALINTISI", width / 2f, 225f, topLabelPaint)

    val cleanQuote = quote.trim()
    val quoteFontSize = when {
        cleanQuote.length < 110 -> 58f
        cleanQuote.length < 240 -> 48f
        cleanQuote.length < 400 -> 40f
        else -> 34f
    }

    val quoteTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.textColor
        textSize = quoteFontSize
        typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    }

    val textMaxWidth = width - 240
    val staticLayout = StaticLayout.Builder
        .obtain(cleanQuote, 0, cleanQuote.length, quoteTextPaint, textMaxWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(14f, 1.25f)
        .setIncludePad(false)
        .build()

    val blockHeight = staticLayout.height
    val startY = ((height - blockHeight) / 2f - 40f).coerceIn(360f, 760f)

    val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.accentColor
        alpha = 110
        textSize = 180f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    canvas.drawText("“", 112f, startY - 12f, quoteMarkPaint)

    canvas.save()
    canvas.translate(120f, startY)
    staticLayout.draw(canvas)
    canvas.restore()

    val footerY = (startY + blockHeight + 95f).coerceAtMost(height - 340f)
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.accentColor
        alpha = 130
        strokeWidth = 3f
    }
    canvas.drawLine(120f, footerY, 240f, footerY, linePaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.textColor
        textSize = 38f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    val safeTitle = if (bookTitle.length > 38) bookTitle.take(35) + "..." else bookTitle
    canvas.drawText(safeTitle, 120f, footerY + 68f, titlePaint)

    val pagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.subtleColor
        textSize = 28f
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    }
    canvas.drawText(pageLabel, 120f, footerY + 114f, pagePaint)

    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = theme.subtleColor
        alpha = 150
        textSize = 24f
        letterSpacing = 0.22f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    canvas.drawText("PAPERTOUCH • MAT OKUMA", width / 2f, height - 165f, brandPaint)

    return bitmap
}

fun saveQuoteBitmapToGallery(context: Context, bitmap: Bitmap): Uri? {
    val fileName = "PaperTouch_Alinti_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PaperTouch")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    resolver.openOutputStream(uri)?.use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return uri
}

fun shareToInstagramStory(context: Context, bitmap: Bitmap) {
    val uri = saveQuoteBitmapToGallery(context, bitmap)
    if (uri == null) {
        Toast.makeText(context, "Görsel kaydedilemedi.", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val intent = Intent("com.instagram.share.ADD_TO_STORY").apply {
            setDataAndType(uri, "image/png")
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            setPackage("com.instagram.android")
        }
        context.grantUriPermission(
            "com.instagram.android",
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        context.startActivity(intent)
    } catch (_: Exception) {
        shareGeneralImage(context, uri)
    }
}

fun shareGeneralImage(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
    }
    context.startActivity(Intent.createChooser(intent, "Alıntı Kartını Paylaş"))
}

@Composable
fun AnnotatablePageContent(
    bookTitle: String,
    pageIndex: Int,
    totalPages: Int,
    pageText: String,
    textColor: Color,
    fontSizeSp: Float = 19f,
    onTap: () -> Unit = {}
) {
    val context = LocalContext.current
    var annotations by remember(bookTitle) {
        mutableStateOf(AnnotationStore.loadForBook(context, bookTitle))
    }
    var liveSelection by remember(pageIndex, bookTitle) { mutableStateOf<LiveSelection?>(null) }
    var noteEditorSelection by remember { mutableStateOf<Pair<LiveSelection, String>?>(null) }
    var quoteStudioText by remember { mutableStateOf<String?>(null) }
    var showNotesList by remember { mutableStateOf(false) }

    val paragraphs = remember(pageText) {
        pageText.split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        paragraphs.forEachIndexed { index, paragraph ->
            val paraAnnotations = annotations.filter {
                it.pageIndex == pageIndex && it.paragraphIndex == index
            }

            var layoutResult by remember(paragraph) { mutableStateOf<TextLayoutResult?>(null) }
            var dragSelStart by remember(paragraph) { mutableIntStateOf(-1) }
            var dragSelEnd by remember(paragraph) { mutableIntStateOf(-1) }

            val activeInThisPara = liveSelection?.takeIf { it.paragraphIndex == index }

            val styledText = remember(paragraph, paraAnnotations, dragSelStart, dragSelEnd, activeInThisPara) {
                buildAnnotatedString {
                    append(paragraph)
                    paraAnnotations.forEach { ann ->
                        if (ann.highlightColor != HighlightColor.NONE) {
                            val s = ann.startChar.coerceIn(0, paragraph.length)
                            val e = (if (ann.endChar <= 0) paragraph.length else ann.endChar)
                                .coerceIn(s, paragraph.length)
                            if (e > s) {
                                addStyle(
                                    style = SpanStyle(background = Color(ann.highlightColor.argb)),
                                    start = s,
                                    end = e
                                )
                            }
                        }
                    }

                    // Canlı seçili alan (sürüklerken veya ince ayar yaparken)
                    val selStart = if (dragSelStart >= 0) dragSelStart else activeInThisPara?.startChar ?: -1
                    val selEnd = if (dragSelEnd > 0) dragSelEnd else activeInThisPara?.endChar ?: -1
                    if (selStart >= 0 && selEnd > selStart) {
                        addStyle(
                            style = SpanStyle(background = Color(0x553B82F6)),
                            start = selStart.coerceIn(0, paragraph.length),
                            end = selEnd.coerceIn(0, paragraph.length)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp)
            ) {
                Text(
                    text = styledText,
                    color = textColor,
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.62f).sp,
                    fontFamily = FontFamily.Serif,
                    onTextLayout = { layoutResult = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(paragraph, paraAnnotations, liveSelection) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    if (liveSelection != null) {
                                        liveSelection = null
                                        return@detectTapGestures
                                    }
                                    val layout = layoutResult
                                    if (layout != null) {
                                        val charPos = layout.getOffsetForPosition(tapOffset)
                                        val hit = paraAnnotations.firstOrNull { ann ->
                                            val s = ann.startChar.coerceIn(0, paragraph.length)
                                            val e = if (ann.endChar <= 0) paragraph.length else ann.endChar
                                            charPos in s..e
                                        }
                                        if (hit != null) {
                                            liveSelection = LiveSelection(
                                                paragraphIndex = index,
                                                startChar = hit.startChar.coerceIn(0, paragraph.length),
                                                endChar = (if (hit.endChar <= 0) paragraph.length else hit.endChar)
                                                    .coerceIn(0, paragraph.length),
                                                existing = hit
                                            )
                                            return@detectTapGestures
                                        }
                                    }
                                    onTap()
                                }
                            )
                        }
                        .pointerInput(paragraph) {
                            var anchorStart = 0
                            var anchorEnd = 0
                            var currentPos = Offset.Zero

                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    val layout = layoutResult ?: return@detectDragGesturesAfterLongPress
                                    currentPos = startOffset
                                    val charOffset = layout.getOffsetForPosition(startOffset)
                                    val (wStart, wEnd) = findWordBounds(paragraph, charOffset)
                                    anchorStart = wStart
                                    anchorEnd = wEnd
                                    dragSelStart = wStart
                                    dragSelEnd = wEnd
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val layout = layoutResult ?: return@detectDragGesturesAfterLongPress
                                    currentPos += dragAmount
                                    val charOffset = layout.getOffsetForPosition(currentPos)
                                    val (wStart, wEnd) = findWordBounds(paragraph, charOffset)
                                    dragSelStart = minOf(anchorStart, wStart)
                                    dragSelEnd = maxOf(anchorEnd, wEnd)
                                },
                                onDragEnd = {
                                    val s = dragSelStart.coerceIn(0, paragraph.length)
                                    val e = dragSelEnd.coerceIn(s, paragraph.length)
                                    if (e > s) {
                                        liveSelection = LiveSelection(
                                            paragraphIndex = index,
                                            startChar = s,
                                            endChar = e,
                                            existing = null
                                        )
                                    }
                                    dragSelStart = -1
                                    dragSelEnd = -1
                                },
                                onDragCancel = {
                                    dragSelStart = -1
                                    dragSelEnd = -1
                                }
                            )
                        }
                )

                // Profesyonel Kindle Tarzı Yüzen Seçim & Düzeltme Çubuğu
                if (activeInThisPara != null) {
                    val chosenText = paragraph
                        .substring(
                            activeInThisPara.startChar.coerceIn(0, paragraph.length),
                            activeInThisPara.endChar.coerceIn(0, paragraph.length)
                        )
                        .trim()

                    Spacer(modifier = Modifier.height(10.dp))
                    SelectionFloatingBar(
                        hasExisting = activeInThisPara.existing != null,
                        onExpandLeft = {
                            val newStart = expandStartLeft(paragraph, activeInThisPara.startChar)
                            liveSelection = activeInThisPara.copy(startChar = newStart)
                        },
                        onShrinkLeft = {
                            val newStart = shrinkStartRight(paragraph, activeInThisPara.startChar, activeInThisPara.endChar)
                            liveSelection = activeInThisPara.copy(startChar = newStart)
                        },
                        onShrinkRight = {
                            val newEnd = shrinkEndLeft(paragraph, activeInThisPara.startChar, activeInThisPara.endChar)
                            liveSelection = activeInThisPara.copy(endChar = newEnd)
                        },
                        onExpandRight = {
                            val newEnd = expandEndRight(paragraph, activeInThisPara.endChar)
                            liveSelection = activeInThisPara.copy(endChar = newEnd)
                        },
                        onSelectSentence = {
                            val (s, e) = findSentenceBounds(paragraph, activeInThisPara.startChar, activeInThisPara.endChar)
                            liveSelection = activeInThisPara.copy(startChar = s, endChar = e)
                        },
                        onPickColor = { color ->
                            if (chosenText.isNotEmpty()) {
                                AnnotationStore.upsert(
                                    context,
                                    BookAnnotation(
                                        id = activeInThisPara.existing?.id
                                            ?: "${bookTitle}_${pageIndex}_${index}_${activeInThisPara.startChar}_${System.currentTimeMillis()}",
                                        bookTitle = bookTitle,
                                        pageIndex = pageIndex,
                                        paragraphIndex = index,
                                        startChar = activeInThisPara.startChar,
                                        endChar = activeInThisPara.endChar,
                                        quoteText = chosenText,
                                        highlightColor = color,
                                        note = activeInThisPara.existing?.note ?: ""
                                    )
                                )
                                annotations = AnnotationStore.loadForBook(context, bookTitle)
                            }
                            liveSelection = null
                        },
                        onAddNote = {
                            if (chosenText.isNotEmpty()) {
                                noteEditorSelection = activeInThisPara to chosenText
                            }
                        },
                        onShareStory = {
                            if (chosenText.isNotEmpty()) {
                                liveSelection = null
                                quoteStudioText = chosenText
                            }
                        },
                        onDismiss = { liveSelection = null }
                    )
                }

                // Kayıtlı notlar
                paraAnnotations.filter { it.note.isNotBlank() }.forEach { ann ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = Color(0x14000000),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val sel = LiveSelection(
                                    paragraphIndex = index,
                                    startChar = ann.startChar,
                                    endChar = ann.endChar,
                                    existing = ann
                                )
                                noteEditorSelection = sel to ann.quoteText
                            }
                    ) {
                        Text(
                            text = "Not: ${ann.note}",
                            color = textColor.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            fontStyle = FontStyle.Italic,
                            fontFamily = FontFamily.Serif,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (annotations.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { showNotesList = true },
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, textColor.copy(alpha = 0.25f)),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = "Altı Çizilenler & Notlar (${annotations.size})",
                    color = textColor.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )
            }
        }
    }

    // Sadece "Not" butonuna basınca açılan sade not penceresi
    noteEditorSelection?.let { (sel, chosenText) ->
        NoteEditorDialog(
            quoteText = chosenText,
            initialNote = sel.existing?.note ?: "",
            onDismiss = { noteEditorSelection = null },
            onSave = { noteText ->
                AnnotationStore.upsert(
                    context,
                    BookAnnotation(
                        id = sel.existing?.id
                            ?: "${bookTitle}_${pageIndex}_${sel.paragraphIndex}_${sel.startChar}_${System.currentTimeMillis()}",
                        bookTitle = bookTitle,
                        pageIndex = pageIndex,
                        paragraphIndex = sel.paragraphIndex,
                        startChar = sel.startChar,
                        endChar = sel.endChar,
                        quoteText = chosenText,
                        highlightColor = sel.existing?.highlightColor ?: HighlightColor.YELLOW,
                        note = noteText.trim()
                    )
                )
                annotations = AnnotationStore.loadForBook(context, bookTitle)
                noteEditorSelection = null
                liveSelection = null
            }
        )
    }

    // Sadece "Hikaye" butonuna basınca açılan Instagram Alıntı Stüdyosu
    quoteStudioText?.let { textToShare ->
        QuoteStudioDialog(
            initialQuote = textToShare,
            bookTitle = bookTitle,
            pageLabel = "Bölüm / Sayfa ${pageIndex + 1} • $totalPages",
            onDismiss = { quoteStudioText = null }
        )
    }

    if (showNotesList) {
        AnnotationsListDialog(
            annotations = annotations,
            onDismiss = { showNotesList = false },
            onShareQuote = { quote ->
                showNotesList = false
                quoteStudioText = quote
            }
        )
    }
}

@Composable
private fun SelectionFloatingBar(
    hasExisting: Boolean,
    onExpandLeft: () -> Unit,
    onShrinkLeft: () -> Unit,
    onShrinkRight: () -> Unit,
    onExpandRight: () -> Unit,
    onSelectSentence: () -> Unit,
    onPickColor: (HighlightColor) -> Unit,
    onAddNote: () -> Unit,
    onShareStory: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF1F1D1A),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            // 1. Satır: Hassas Kelime Sınırı Düzeltme + Tüm Cümle + Kapat
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MiniChip("◀ Baş", onExpandLeft)
                    MiniChip("Baş ▶", onShrinkLeft)
                    MiniChip("◀ Son", onShrinkRight)
                    MiniChip("Son ▶", onExpandRight)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MiniChip("Cümle", onSelectSentence, highlight = true)
                    MiniChip("✕", onDismiss)
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = Color(0x22FFFFFF)
            )

            // 2. Satır: Tek Dokunuşla Renkler + Not + Hikaye Kartı
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        HighlightColor.YELLOW,
                        HighlightColor.SAGE,
                        HighlightColor.ROSE,
                        HighlightColor.SKY
                    ).forEach { colorOption ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(colorOption.argb).copy(alpha = 0.95f))
                                .border(1.dp, Color(0x55FFFFFF), CircleShape)
                                .clickable { onPickColor(colorOption) }
                        )
                    }
                    if (hasExisting) {
                        MiniChip("Sil", { onPickColor(HighlightColor.NONE) })
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniChip("Not", onAddNote)
                    MiniChip("Hikaye", onShareStory, highlight = true)
                }
            }
        }
    }
}

@Composable
private fun MiniChip(
    text: String,
    onClick: () -> Unit,
    highlight: Boolean = false
) {
    Surface(
        color = if (highlight) Color(0xFFC5A368) else Color(0xFF312E29),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            color = if (highlight) Color(0xFF191816) else Color(0xFFF3ECE0),
            fontSize = 11.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun NoteEditorDialog(
    quoteText: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var noteText by remember { mutableStateOf(initialNote) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFFF6F1E7)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Alıntıya Not Ekle",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF23201C)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "“${if (quoteText.length > 120) quoteText.take(120) + "..." else quoteText}”",
                    fontSize = 13.sp,
                    fontStyle = FontStyle.Italic,
                    fontFamily = FontFamily.Serif,
                    color = Color(0xFF5A5248)
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Notunuz") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Vazgeç", color = Color(0xFF6B6258))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onSave(noteText) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6E573B))
                    ) {
                        Text("Kaydet", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuoteStudioDialog(
    initialQuote: String,
    bookTitle: String,
    pageLabel: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var editableQuote by remember { mutableStateOf(initialQuote) }
    var selectedTheme by remember { mutableStateOf(QuoteTheme.PAPER_CREAM) }

    val previewBitmap = remember(editableQuote, bookTitle, pageLabel, selectedTheme) {
        renderQuoteCardBitmap(editableQuote, bookTitle, pageLabel, selectedTheme)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF1D1B19)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Alıntı Kartı Stüdyosu",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF3ECE0)
                )
                Spacer(modifier = Modifier.height(12.dp))

                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Alıntı Kartı Önizleme",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    QuoteTheme.entries.forEach { theme ->
                        val active = selectedTheme == theme
                        Surface(
                            color = if (active) Color(0xFFC5A368) else Color(0xFF2D2A26),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTheme = theme }
                        ) {
                            Text(
                                text = theme.title,
                                color = if (active) Color(0xFF191816) else Color(0xFFE0D8CC),
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = editableQuote,
                    onValueChange = { editableQuote = it },
                    label = { Text("Alıntı metnini düzenle / kısalt", color = Color(0xFFB5ACA0)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                    textStyle = TextStyle(
                        color = Color(0xFFF3ECE0),
                        fontSize = 13.sp
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { shareToInstagramStory(context, previewBitmap) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC5A368))
                ) {
                    Text(
                        text = "Instagram Hikayeye At",
                        color = Color(0xFF191816),
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val uri = saveQuoteBitmapToGallery(context, previewBitmap)
                            if (uri != null) {
                                shareGeneralImage(context, uri)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0x55F3ECE0))
                    ) {
                        Text("Diğer / Paylaş", color = Color(0xFFF3ECE0), fontSize = 13.sp)
                    }

                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.6f)
                    ) {
                        Text("Kapat", color = Color(0xFFB5ACA0))
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnotationsListDialog(
    annotations: List<BookAnnotation>,
    onDismiss: () -> Unit,
    onShareQuote: (String) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFFF6F1E7)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Altı Çizilenler & Notlar",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF23201C)
                )
                Spacer(modifier = Modifier.height(12.dp))

                annotations.forEachIndexed { idx, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (item.highlightColor != HighlightColor.NONE)
                                    Color(item.highlightColor.argb).copy(alpha = 0.35f)
                                else Color(0x12000000)
                            )
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Sayfa ${item.pageIndex + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF6B6258)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "“${item.quoteText}”",
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Serif,
                            color = Color(0xFF23201C)
                        )
                        if (item.note.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Not: ${item.note}",
                                fontSize = 13.sp,
                                fontStyle = FontStyle.Italic,
                                color = Color(0xFF4F473E)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = { onShareQuote(item.quoteText) },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Hikaye Kartı Yap →", color = Color(0xFF6E573B), fontSize = 13.sp)
                        }
                    }
                    if (idx < annotations.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color(0x22000000))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Kapat", color = Color(0xFF23201C))
                }
            }
        }
    }
}

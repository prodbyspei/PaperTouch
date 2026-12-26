package com.papertouch.reader

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NavigateBefore
import androidx.compose.material.icons.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.papertouch.reader.reader.BookLoader
import com.papertouch.reader.reader.LoadedBook
import com.papertouch.reader.sensor.computeAdaptiveBrightness
import com.papertouch.reader.sensor.computeAdaptiveWarmth
import com.papertouch.reader.sensor.rememberAmbientLux
import com.papertouch.reader.shader.MatteEngineState
import com.papertouch.reader.shader.mattePaperEffect
import com.papertouch.reader.share.AnnotatablePageContent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                PaperTouchApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperTouchApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var engineState by remember { mutableStateOf(MatteEngineState()) }
    var currentBook by remember { mutableStateOf<LoadedBook>(BookLoader.createDemoBook()) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var fontSizeSp by remember { mutableFloatStateOf(19f) }
    var showHud by remember { mutableStateOf(true) }
    var showTuningSheet by remember { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var eInkFlashAlpha by remember { mutableFloatStateOf(0f) }
    val textScrollState = rememberScrollState()

    // PDF sayfa bitmap'i ve yakınlaştırma durumu
    var pdfBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isPdfLoading by remember { mutableStateOf(false) }
    var pdfZoom by remember { mutableFloatStateOf(1f) }
    var pdfOffset by remember { mutableStateOf(Offset.Zero) }

    // Ortam ışığı sensörü
    val ambientLux by rememberAmbientLux(enabled = engineState.ambientSyncEnabled)
    val effectiveWarmth = if (engineState.ambientSyncEnabled) {
        computeAdaptiveWarmth(ambientLux, engineState.paperWarmth)
    } else {
        engineState.paperWarmth
    }

    // Mat <-> Parlak yumuşak animasyonlu geçiş
    val animatedMatteIntensity by animateFloatAsState(
        targetValue = if (engineState.isMatteMode) 1f else 0f,
        animationSpec = tween(durationMillis = 400),
        label = "matte_intensity"
    )
    val animatedWarmth by animateFloatAsState(
        targetValue = effectiveWarmth,
        animationSpec = tween(durationMillis = 500),
        label = "paper_warmth"
    )

    // Ortam ışığına göre 1.2 saniyelik yumuşak, göz yormayan parlaklık geçişi
    val targetBrightness = if (engineState.ambientSyncEnabled && engineState.isMatteMode && ambientLux >= 0f) {
        computeAdaptiveBrightness(ambientLux)
    } else {
        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }

    val animatedBrightness by animateFloatAsState(
        targetValue = if (targetBrightness >= 0f) targetBrightness else 0.5f,
        animationSpec = tween(durationMillis = 1200),
        label = "adaptive_brightness"
    )

    val activity = context as? Activity
    LaunchedEffect(targetBrightness, animatedBrightness) {
        val window = activity?.window ?: return@LaunchedEffect
        val params = window.attributes
        params.screenBrightness = if (targetBrightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            animatedBrightness.coerceIn(0.08f, 0.95f)
        }
        window.attributes = params
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            val params = window.attributes
            params.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = params
        }
    }

    // Dosya seçici (PDF, EPUB, TXT)
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val result = BookLoader.loadFromUri(context, uri)
                result.onSuccess { book ->
                    currentBook = book
                    currentPageIndex = 0
                    pdfZoom = 1f
                    pdfOffset = Offset.Zero
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("Dosya açılamadı: ${err.localizedMessage ?: "Bilinmeyen hata"}")
                }
            }
        }
    }

    // PDF sayfasını render et (yüksek çözünürlükte net yakınlaştırma için)
    LaunchedEffect(currentBook, currentPageIndex, viewportSize.width) {
        val book = currentBook
        pdfOffset = Offset.Zero
        if (book is LoadedBook.PdfBook && viewportSize.width > 0) {
            isPdfLoading = true
            pdfBitmap = BookLoader.renderPdfPage(
                context = context,
                uri = book.uri,
                pageIndex = currentPageIndex,
                targetWidth = (viewportSize.width * 2).coerceIn(1080, 2400)
            )
            isPdfLoading = false
        } else {
            pdfBitmap = null
        }
    }

    fun triggerPageChange(newIndex: Int) {
        val totalPages = when (val b = currentBook) {
            is LoadedBook.TextBook -> b.chapters.size
            is LoadedBook.PdfBook -> b.pageCount
        }
        val clamped = newIndex.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (clamped == currentPageIndex) return

        currentPageIndex = clamped
        if (engineState.isMatteMode && engineState.eInkRefreshEnabled) {
            scope.launch {
                eInkFlashAlpha = 0.22f
                delay(75)
                eInkFlashAlpha = 0f
            }
        }
    }

    val totalPages = when (val b = currentBook) {
        is LoadedBook.TextBook -> b.chapters.size
        is LoadedBook.PdfBook -> b.pageCount
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
    ) {
        // ==================== 1. ANA OKUMA YÜZEYİ (MAT SHADER BURAYA UYGULANIR) ====================
        Box(
            modifier = Modifier
                .fillMaxSize()
                .mattePaperEffect(
                    intensity = animatedMatteIntensity,
                    paperWarmth = animatedWarmth,
                    grainStrength = engineState.grainStrength,
                    inkSoftness = engineState.inkSoftness,
                    widthPx = viewportSize.width.toFloat(),
                    heightPx = viewportSize.height.toFloat(),
                    scrollOffset = if (engineState.realisticPaperScroll && currentBook is LoadedBook.TextBook) {
                        textScrollState.value.toFloat()
                    } else {
                        0f
                    },
                    zoom = if (engineState.realisticPaperScroll && currentBook is LoadedBook.PdfBook) pdfZoom else 1f,
                    panX = if (engineState.realisticPaperScroll && currentBook is LoadedBook.PdfBook) pdfOffset.x else 0f,
                    panY = if (engineState.realisticPaperScroll && currentBook is LoadedBook.PdfBook) pdfOffset.y else 0f
                )
                .background(Color.White)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    showHud = !showHud
                }
        ) {
            when (val book = currentBook) {
                is LoadedBook.TextBook -> {
                    val chapter = book.chapters.getOrNull(currentPageIndex)
                    LaunchedEffect(currentPageIndex, currentBook) {
                        textScrollState.scrollTo(0)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .verticalScroll(textScrollState)
                            .padding(horizontal = 26.dp, vertical = 72.dp)
                    ) {
                        Text(
                            text = if (engineState.isMatteMode) "PAPERTOUCH • MAT OKUMA MODU" else "PAPERTOUCH • PARLAK MOD",
                            fontSize = 11.sp,
                            letterSpacing = 1.4.sp,
                            color = Color(0xFF555555),
                            fontFamily = FontFamily.SansSerif
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = Color(0xFFD0D0D0))
                        Spacer(modifier = Modifier.height(24.dp))

                        if (chapter != null) {
                            Text(
                                text = chapter.title,
                                fontSize = (fontSizeSp + 6f).sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Serif,
                                color = Color.Black,
                                lineHeight = (fontSizeSp + 12f).sp
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            AnnotatablePageContent(
                                bookTitle = book.title,
                                pageIndex = currentPageIndex,
                                totalPages = book.chapters.size,
                                pageText = chapter.content,
                                textColor = Color.Black,
                                fontSizeSp = fontSizeSp,
                                onTap = { showHud = !showHud }
                            )
                        }

                        Spacer(modifier = Modifier.height(48.dp))
                        HorizontalDivider(color = Color(0xFFD0D0D0))
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Bölüm ${currentPageIndex + 1} / $totalPages",
                                fontSize = 12.sp,
                                color = Color(0xFF444444)
                            )
                            val pct = if (totalPages > 0) ((currentPageIndex + 1) * 100 / totalPages) else 100
                            Text(
                                text = "%$pct Okundu",
                                fontSize = 12.sp,
                                color = Color(0xFF444444)
                            )
                        }
                        Spacer(modifier = Modifier.height(80.dp))
                    }
                }

                is LoadedBook.PdfBook -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .pointerInput(viewportSize) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newZoom = (pdfZoom * zoom).coerceIn(1f, 3f)
                                    pdfZoom = newZoom
                                    if (newZoom <= 1.01f) {
                                        pdfOffset = Offset.Zero
                                    } else {
                                        val maxX = (viewportSize.width * (newZoom - 1f)) / 2f
                                        val maxY = (viewportSize.height * (newZoom - 1f)) / 2f
                                        pdfOffset = Offset(
                                            x = (pdfOffset.x + pan.x).coerceIn(-maxX, maxX),
                                            y = (pdfOffset.y + pan.y).coerceIn(-maxY, maxY)
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPdfLoading) {
                            CircularProgressIndicator(color = Color.DarkGray)
                        } else if (pdfBitmap != null) {
                            Image(
                                bitmap = pdfBitmap!!.asImageBitmap(),
                                contentDescription = "PDF Sayfası ${currentPageIndex + 1}",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 56.dp)
                                    .graphicsLayer(
                                        scaleX = pdfZoom,
                                        scaleY = pdfZoom,
                                        translationX = pdfOffset.x,
                                        translationY = pdfOffset.y
                                    ),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }
                }
            }

            // E-Ink sayfa yenileme simülasyonu
            if (eInkFlashAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = eInkFlashAlpha))
                )
            }
        }

        // ==================== 2. ÜST BİLGİ ÇUBUĞU (HUD) ====================
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xEE1C1C1E),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentBook.title,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val engineBadge = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "GPU AGSL Motoru"
                        } else {
                            "Uyumluluk Modu"
                        }
                        val luxInfo = if (engineState.ambientSyncEnabled && ambientLux >= 0f) {
                            " • ${ambientLux.toInt()} lux"
                        } else ""
                        Text(
                            text = "$engineBadge$luxInfo",
                            color = Color(0xFFB5B5BA),
                            fontSize = 11.sp
                        )
                    }

                    // Hızlı Mat / Parlak Geçiş Butonu
                    FilledTonalButton(
                        onClick = {
                            engineState = engineState.copy(isMatteMode = !engineState.isMatteMode)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = if (engineState.isMatteMode) Icons.Rounded.AutoAwesome else Icons.Rounded.LightMode,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (engineState.isMatteMode) "MAT" else "PARLAK",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // ==================== 3. ALT KONTROL ÇUBUĞU (HUD) ====================
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xEE1C1C1E),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Kitap Aç (PDF / EPUB / TXT)
                    IconButton(
                        onClick = {
                            filePicker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/epub+zip",
                                    "text/plain",
                                    "*/*"
                                )
                            )
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = "Kitap Aç",
                            tint = Color.White
                        )
                    }

                    // Sayfa Gezinme
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { triggerPageChange(currentPageIndex - 1) },
                            enabled = currentPageIndex > 0
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NavigateBefore,
                                contentDescription = "Önceki",
                                tint = if (currentPageIndex > 0) Color.White else Color.Gray
                            )
                        }
                        Text(
                            text = "${currentPageIndex + 1} / $totalPages",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        IconButton(
                            onClick = { triggerPageChange(currentPageIndex + 1) },
                            enabled = currentPageIndex < totalPages - 1
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NavigateNext,
                                contentDescription = "Sonraki",
                                tint = if (currentPageIndex < totalPages - 1) Color.White else Color.Gray
                            )
                        }
                    }

                    // Mat Motor Ayarları
                    IconButton(onClick = { showTuningSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Mat Ayarları",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp)
        )
    }

    // ==================== 4. DETAYLI MAT MOTOR AYAR PANELİ ====================
    if (showTuningSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTuningSheet = false },
            containerColor = Color(0xFF1C1C1E),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "PaperTouch Mat Motoru",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(16.dp))

                SettingSwitchRow(
                    title = "Mat Kağıt Modu",
                    subtitle = "Parlak ekranı dokulu kağıt yüzeyine dönüştür",
                    checked = engineState.isMatteMode,
                    onCheckedChange = { engineState = engineState.copy(isMatteMode = it) }
                )

                SettingSwitchRow(
                    title = "Realistik Kağıt Kaydırma",
                    subtitle = "Kağıt dokusu ve lifleri yazıyla birlikte kayar",
                    checked = engineState.realisticPaperScroll,
                    onCheckedChange = { engineState = engineState.copy(realisticPaperScroll = it) }
                )

                SettingSwitchRow(
                    title = "Ortam Işığı Senkronizasyonu",
                    subtitle = if (ambientLux >= 0f) "Canlı okuma: ${ambientLux.toInt()} lux" else "Işık sensörü bekleniyor",
                    checked = engineState.ambientSyncEnabled,
                    onCheckedChange = { engineState = engineState.copy(ambientSyncEnabled = it) }
                )

                SettingSwitchRow(
                    title = "E-Ink Sayfa Yenileme Efekti",
                    subtitle = "Sayfa geçişlerinde hafif mürekkep tazelemesi",
                    checked = engineState.eInkRefreshEnabled,
                    onCheckedChange = { engineState = engineState.copy(eInkRefreshEnabled = it) }
                )

                Spacer(modifier = Modifier.height(12.dp))

                SettingSlider(
                    label = "Kağıt Sıcaklığı",
                    value = engineState.paperWarmth,
                    onValueChange = { engineState = engineState.copy(paperWarmth = it) }
                )

                SettingSlider(
                    label = "Mikro Kağıt Dokusu (Grain)",
                    value = engineState.grainStrength,
                    onValueChange = { engineState = engineState.copy(grainStrength = it) }
                )

                SettingSlider(
                    label = "Mürekkep Yumuşaklığı (Kontrast Kırma)",
                    value = engineState.inkSoftness,
                    onValueChange = { engineState = engineState.copy(inkSoftness = it) }
                )

                if (currentBook is LoadedBook.TextBook) {
                    SettingSlider(
                        label = "Yazı Boyutu (${fontSizeSp.toInt()} sp)",
                        value = (fontSizeSp - 14f) / 14f,
                        onValueChange = { fontSizeSp = 14f + (it * 14f) }
                    )
                } else {
                    SettingSlider(
                        label = "PDF Yakınlaştırma (%${(pdfZoom * 100).toInt()})",
                        value = (pdfZoom - 1f) / 2f,
                        onValueChange = {
                            pdfZoom = 1f + (it * 2f)
                            if (pdfZoom <= 1.01f) pdfOffset = Offset.Zero
                        }
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(text = subtitle, color = Color(0xFFA0A0A6), fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, color = Color(0xFFE0E0E5), fontSize = 13.sp)
            Text(text = "%${(value * 100).toInt()}", color = Color(0xFFA0A0A6), fontSize = 12.sp)
        }
        Slider(value = value.coerceIn(0f, 1f), onValueChange = onValueChange)
    }
}

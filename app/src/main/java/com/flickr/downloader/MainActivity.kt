package com.flickr.downloader

import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.compose.runtime.livedata.observeAsState

import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.asImageBitmap
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ElectricBlue = Color(0xFF4385FF)
private val DeepNavy = Color(0xFF080F20)
private val NavyCard = Color(0xF217243B)
private val NavySurface = Color(0xB31D3150)
private val GlassHighlight = Color(0x33FFFFFF)
private val GlassBlueBorder = Color(0x554B91FF)

private fun tr(english: Boolean, en: String, fa: String): String =
    if (english) en else fa

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            FlickrStudioApp()
        }
    }
}

@Composable
fun FlickrStudioApp() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("flickr_studio_settings", 0)
    }

    var darkMode by remember {
        mutableStateOf(prefs.getBoolean("dark_mode", true))
    }

    var english by remember {
        mutableStateOf(prefs.getBoolean("english", false))
    }

    val scheme = if (darkMode) {
        darkColorScheme(
            primary = ElectricBlue,
            onPrimary = Color.White,
            secondary = Color(0xFF91B7FF),
            background = DeepNavy,
            surface = NavyCard,
            surfaceVariant = NavySurface,
            onBackground = Color(0xFFF2F5FC),
            onSurface = Color(0xFFF2F5FC),
            onSurfaceVariant = Color(0xFFB0BCD0),
            outline = Color(0xFF34435D)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF2869DB),
            onPrimary = Color.White,
            secondary = Color(0xFF507DC6),
            background = Color(0xFFF3F6FC),
            surface = Color.White,
            surfaceVariant = Color(0xFFE9EFF8),
            onBackground = Color(0xFF17243A),
            onSurface = Color(0xFF17243A),
            onSurfaceVariant = Color(0xFF65738A),
            outline = Color(0xFFD8E0EC)
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides
            if (english) LayoutDirection.Ltr else LayoutDirection.Rtl
    ) {
        MaterialTheme(colorScheme = scheme) {
            StudioScreen(
                english = english,
                darkMode = darkMode,
                onLanguageChange = {
                    english = it
                    prefs.edit().putBoolean("english", it).apply()
                },
                onThemeChange = {
                    darkMode = it
                    prefs.edit().putBoolean("dark_mode", it).apply()
                }
            )
        }
    }
}

@Composable
fun StudioScreen(
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onThemeChange: (Boolean) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var albumUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var selectedQuality by remember { mutableStateOf("Auto") }
    var isAnalyzing by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf<List<FlickrPhoto>>(emptyList()) }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (darkMode) listOf(
                            Color(0xFF060C19),
                            Color(0xFF101D35),
                            Color(0xFF0B1428)
                        ) else listOf(
                            Color(0xFFF5F8FF),
                            Color(0xFFEAF1FC),
                            Color(0xFFF5F8FF)
                        )
                    )
                )
                .drawBehind {
                    val glowBlue = if (darkMode) 0.15f else 0.09f
                    val glowViolet = if (darkMode) 0.10f else 0.06f

                    drawCircle(
                        color = Color(0xFF267BFF).copy(alpha = glowBlue),
                        radius = size.minDimension * 0.78f,
                        center = Offset(size.width * 0.92f, size.height * 0.12f)
                    )

                    drawCircle(
                        color = Color(0xFF6255FF).copy(alpha = glowViolet),
                        radius = size.minDimension * 0.62f,
                        center = Offset(size.width * 0.02f, size.height * 0.58f)
                    )
                }
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 19.dp)
                .padding(top = 17.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(21.dp)
        ) {
            StudioHeader(
                english = english,
                darkMode = darkMode,
                onLanguageChange = onLanguageChange,
                onThemeChange = onThemeChange
            )

            FloatingNavigationBar(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it },
                english = english
            )

            when (selectedTab) {
                0 -> HomePage(
                    english = english,
                    albumUrl = albumUrl,
                    onUrlChange = {
                        albumUrl = it
                        message = ""
                        photos = emptyList()
                    },
                    selectedQuality = selectedQuality,
                    onQualityChange = { selectedQuality = it },
                    message = message,
                    photos = photos,
                    isLoadingPhotos = isAnalyzing,
                    onAnalyze = {
                        when {
                            isAnalyzing -> Unit

                            albumUrl.isBlank() -> {
                                message = tr(
                                    english,
                                    "Please enter an album URL.",
                                    "لطفاً لینک آلبوم را وارد کن."
                                )
                            }

                            else -> {
                                isAnalyzing = true
                                photos = emptyList()
                                message = tr(
                                    english,
                                    "Connecting to Flickr...",
                                    "در حال اتصال به Flickr..."
                                )

                                val requestedUrl = albumUrl.trim()
                                val handler = Handler(Looper.getMainLooper())

                                Thread {
                                    try {
                                        val album = FlickrApi.analyzeAlbum(requestedUrl)
                                        val albumPhotos = FlickrApi.fetchAlbumPhotos(album)

                                        handler.post {
                                            photos = albumPhotos
                                            isAnalyzing = false
                                            message = tr(
                                                english,
                                                "Album: ${album.title}\nPhotos: ${album.photoCount}\nLoaded: ${albumPhotos.size}",
                                                "نام آلبوم: ${album.title}\nتعداد عکس‌ها: ${album.photoCount}\nعکس‌های دریافت‌شده: ${albumPhotos.size}"
                                            )
                                        }
                                    } catch (error: Exception) {
                                        handler.post {
                                            isAnalyzing = false
                                            message = tr(
                                                english,
                                                "Analysis failed: ${error.message ?: "Unknown error"}",
                                                "بررسی ناموفق بود: ${error.message ?: "خطای ناشناخته"}"
                                            )
                                        }
                                    }
                                }.start()
                            }
                        }
                    }
                )

                1 -> DownloadsPage(english)

                else -> SettingsPage(
                    english = english,
                    darkMode = darkMode,
                    onLanguageChange = onLanguageChange,
                    onThemeChange = onThemeChange
                )
            }

            Text(
                text = "FLICKR STUDIO  •  PHOTO EXPERIENCE",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                fontSize = 9.sp,
                letterSpacing = 1.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
fun StudioHeader(
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onThemeChange: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(21.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    if (darkMode) listOf(
                        Color(0xF21B2D4B),
                        Color(0xEE111E34),
                        Color(0xF21C3457)
                    ) else listOf(
                        Color(0xF7FFFFFF),
                        Color(0xF0EDF3FF),
                        Color(0xF7FFFFFF)
                    )
                )
            )
            .border(1.dp, GlassBlueBorder, shape)
            .padding(horizontal = 15.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF398BFF), Color(0xFF5654F5))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "F",
                    color = Color.White,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Black
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    "FLICKR STUDIO",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    maxLines = 1
                )
                Text(
                    tr(english, "PREMIUM PHOTO DOWNLOADER", "دانلودر حرفه‌ای عکس"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp,
                    maxLines = 1
                )
            }

            Surface(
                shape = RoundedCornerShape(30.dp),
                color = ElectricBlue.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, GlassBlueBorder)
            ) {
                Text(
                    "PRO",
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        tr(english, "LANGUAGE", "زبان"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (english) "English" else "فارسی",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Switch(
                    checked = english,
                    onCheckedChange = onLanguageChange,
                    modifier = Modifier.height(27.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Text(
                        tr(english, "APPEARANCE", "پوسته"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (darkMode) tr(english, "Dark mode", "تیره")
                        else tr(english, "Light mode", "روشن"),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Switch(
                    checked = darkMode,
                    onCheckedChange = onThemeChange,
                    modifier = Modifier.height(27.dp)
                )
            }
        }
    }
}

@Composable
private fun FlickrPhotoTile(
    photo: FlickrPhoto,
    english: Boolean,
    selectedQuality: String
) {
    var bitmap by remember(photo.thumbnailUrl) {
        mutableStateOf<Bitmap?>(null)
    }
    var failed by remember(photo.thumbnailUrl) {
        mutableStateOf(false)
    }
    val context = LocalContext.current
    val uniqueWorkName = "${FlickrDownloadManager.TAG_PHOTO_PREFIX}${photo.id}"
    val workInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkLiveData(uniqueWorkName)
        .observeAsState(initial = emptyList())

    val currentWork = workInfos.firstOrNull()
    val isDownloading = currentWork?.state == WorkInfo.State.ENQUEUED ||
        currentWork?.state == WorkInfo.State.RUNNING ||
        currentWork?.state == WorkInfo.State.BLOCKED

    val downloadStatus = when (currentWork?.state) {
        WorkInfo.State.SUCCEEDED -> tr(english, "Saved successfully", "با موفقیت ذخیره شد")
        WorkInfo.State.FAILED -> tr(
            english,
            "Failed: ${currentWork.outputData.getString(DownloadWorker.KEY_ERROR) ?: "Unknown error"}",
            "خطا: ${currentWork.outputData.getString(DownloadWorker.KEY_ERROR) ?: "نامشخص"}"
        )
        WorkInfo.State.CANCELLED -> tr(english, "Cancelled", "لغو شد")
        WorkInfo.State.RUNNING -> {
            val progress = currentWork.progress.getInt(DownloadWorker.KEY_PROGRESS, -1)
            if (progress >= 0) "$progress%" else tr(english, "Downloading...", "در حال دانلود...")
        }
        WorkInfo.State.ENQUEUED -> tr(english, "Waiting in queue...", "در صف دانلود...")
        else -> ""
    }

    LaunchedEffect(photo.thumbnailUrl) {
        val imageUrl = photo.thumbnailUrl ?: return@LaunchedEffect

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(imageUrl).openConnection()
                    as HttpURLConnection
                connection.connectTimeout = 12000
                connection.readTimeout = 15000
                connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )

                try {
                    connection.inputStream.use {
                        BitmapFactory.decodeStream(it)
                    }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }

        bitmap = result
        failed = result == null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(GlassHighlight, GlassBlueBorder, GlassHighlight)
                ),
                RoundedCornerShape(19.dp)
            ),
        shape = RoundedCornerShape(19.dp),
        colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                when {
                    bitmap != null -> {
                        Image(
                            bitmap = bitmap!!.asImageBitmap(),
                            contentDescription = photo.title,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    failed -> {
                        Text(
                            tr(english, "Image unavailable", "تصویر در دسترس نیست"),
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                    else -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }

            Text(
                text = photo.title.ifBlank { "Photo ${photo.id}" },
                modifier = Modifier.padding(
                    horizontal = 10.dp,
                    vertical = 9.dp
                ),
                fontSize = 11.sp,
                maxLines = 2,
                fontWeight = FontWeight.Medium
            )

            Button(
                onClick = {
                    if (!isDownloading) {
                        FlickrDownloadManager.enqueue(
                            context = context,
                            photoId = photo.id,
                            title = photo.title,
                            quality = selectedQuality
                        )
                    }
                },
                enabled = !isDownloading,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .height(39.dp),
                shape = RoundedCornerShape(11.dp),
                contentPadding = PaddingValues(horizontal = 5.dp)
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        tr(
                            english,
                            "DOWNLOAD $selectedQuality",
                            "دانلود $selectedQuality"
                        ),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (currentWork?.state == WorkInfo.State.RUNNING) {
                val progress = currentWork.progress.getInt(
                    DownloadWorker.KEY_PROGRESS,
                    -1
                )
                if (progress >= 0) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    )
                }
            }

            if (downloadStatus.isNotEmpty()) {
                Text(
                    downloadStatus,
                    modifier = Modifier.padding(
                        horizontal = 8.dp,
                        vertical = 6.dp
                    ),
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
fun HomePage(
    english: Boolean,
    albumUrl: String,
    onUrlChange: (String) -> Unit,
    selectedQuality: String,
    onQualityChange: (String) -> Unit,
    message: String,
    photos: List<FlickrPhoto>,
    isLoadingPhotos: Boolean,
    onAnalyze: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {

        // Compact hero
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(23.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF102449),
                            Color(0xFF1762B8),
                            Color(0xFF343D9B)
                        )
                    )
                )
                .border(
                    1.dp,
                    Color.White.copy(alpha = 0.22f),
                    RoundedCornerShape(23.dp)
                )
                .padding(horizontal = 20.dp, vertical = 17.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        tr(english, "YOUR FLICKR LIBRARY", "گالری فلیکر تو"),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.3.sp
                    )
                    Text(
                        tr(english, "Every photo. Full quality.", "تمام عکس‌ها؛ با کیفیت کامل."),
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        tr(
                            english,
                            "Download your albums in the resolution you choose.",
                            "آلبوم‌هایت را با وضوح دلخواه ذخیره کن."
                        ),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 10.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.13f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.22f),
                            RoundedCornerShape(18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✦", color = Color.White, fontSize = 30.sp)
                }
            }
        }

        // Single unified album setup card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(23.dp),
            border = BorderStroke(1.dp, GlassBlueBorder),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconBadge("↗")
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            tr(english, "Album downloader", "دانلود آلبوم"),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            tr(
                                english,
                                "Paste a Flickr album URL to get started",
                                "برای شروع، لینک آلبوم Flickr را وارد کن"
                            ),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "FLICKR",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }

                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {
                    OutlinedTextField(
                        value = albumUrl,
                        onValueChange = onUrlChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                "https://www.flickr.com/photos/...",
                                fontSize = 11.sp
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(13.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr(english, "DOWNLOAD QUALITY", "کیفیت دانلود"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        selectedQuality,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                val qualities = listOf(
                    "Auto", "Original", "4K",
                    "4096", "5K", "6K",
                    "2048", "1600", "1024"
                )

                qualities.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        row.forEach { quality ->
                            val selected = selectedQuality == quality
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clickable { onQualityChange(quality) },
                                shape = RoundedCornerShape(11.dp),
                                color = if (selected) ElectricBlue
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                                border = if (selected) null
                                else BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                                )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        quality,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) Color.White
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        repeat(3 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                Text(
                    tr(
                        english,
                        "Auto selects the highest available size.",
                        "حالت خودکار، بالاترین اندازه موجود را انتخاب می‌کند."
                    ),
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onAnalyze,
                    enabled = !isLoadingPhotos,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(49.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = Color.White
                    )
                ) {
                    if (isLoadingPhotos) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(
                        tr(english, "ANALYZE ALBUM", "بررسی آلبوم"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.7.sp
                    )
                }

                if (message.isNotEmpty()) {
                    Text(
                        message,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Loading state
        if (isLoadingPhotos && photos.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, GlassBlueBorder),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(17.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        tr(
                            english,
                            "Fetching photos from Flickr...",
                            "در حال دریافت عکس‌ها از Flickr..."
                        ),
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Album gallery
        if (photos.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                SectionHeading(
                    tr(english, "Album photos", "عکس‌های آلبوم"),
                    tr(
                        english,
                        "${photos.size} photos available",
                        "${photos.size} عکس دریافت شده"
                    )
                )

                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(520.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(photos, key = { it.id }) { photo ->
                        FlickrPhotoTile(
                            photo = photo,
                            english = english,
                            selectedQuality = selectedQuality
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FeatureCard(
                modifier = Modifier.weight(1f),
                symbol = "◇",
                title = tr(english, "Original quality", "کیفیت اصلی"),
                detail = tr(english, "Maximum resolution", "بالاترین وضوح")
            )
            FeatureCard(
                modifier = Modifier.weight(1f),
                symbol = "⇩",
                title = tr(english, "Smart downloads", "دانلود هوشمند"),
                detail = tr(english, "Simple management", "مدیریت آسان")
            )
        }
    }
}

@Composable
fun IconBadge(symbol: String) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)
                    )
                )
            )
            .border(
                1.dp,
                GlassBlueBorder,
                RoundedCornerShape(13.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            symbol,
            fontSize = 22.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            subtitle,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun FeatureCard(
    modifier: Modifier = Modifier,
    symbol: String,
    title: String,
    detail: String
) {
    Card(
        modifier = modifier.border(
            1.dp,
            Brush.linearGradient(listOf(GlassHighlight, GlassBlueBorder)),
            RoundedCornerShape(21.dp)
        ),
        shape = RoundedCornerShape(21.dp),
        colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        )
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            IconBadge(symbol)
            Text(
                title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                detail,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DownloadsPage(english: Boolean) {
    val context = LocalContext.current

    val workInfos by WorkManager.getInstance(context)
        .getWorkInfosByTagLiveData(FlickrDownloadManager.TAG_ALL_DOWNLOADS)
        .observeAsState(initial = emptyList())

    val activeCount = workInfos.count {
        it.state == WorkInfo.State.ENQUEUED ||
        it.state == WorkInfo.State.RUNNING ||
        it.state == WorkInfo.State.BLOCKED
    }

    val completedCount = workInfos.count {
        it.state == WorkInfo.State.SUCCEEDED
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            tr(english, "Downloads", "دانلودها"),
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold
        )

        Text(
            tr(
                english,
                "Manage your Flickr downloads in one place.",
                "دانلودهای Flickr خود را از یک بخش مدیریت کن."
            ),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, GlassBlueBorder),
                colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.padding(17.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        tr(english, "In progress", "در حال انجام"),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        activeCount.toString(),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, GlassBlueBorder),
                colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier.padding(17.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        tr(english, "Completed", "تکمیل‌شده"),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        completedCount.toString(),
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (workInfos.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, GlassBlueBorder),
                colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 37.dp, horizontal = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconBadge("⇩")
                    Text(
                        tr(
                            english,
                            "Your downloads will appear here",
                            "دانلودهای شما اینجا نمایش داده می‌شوند"
                        ),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        tr(
                            english,
                            "Nothing to show yet.",
                            "هنوز دانلودی ثبت نشده است."
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            workInfos.forEach { info ->
                val title = info.tags
                    .firstOrNull { it.startsWith(FlickrDownloadManager.TAG_TITLE_PREFIX) }
                    ?.removePrefix(FlickrDownloadManager.TAG_TITLE_PREFIX)
                    ?.let { android.net.Uri.decode(it) }
                    .orEmpty()
                    .ifBlank { tr(english, "Flickr photo", "عکس Flickr") }

                val photoId = info.tags
                    .firstOrNull { it.startsWith(FlickrDownloadManager.TAG_PHOTO_PREFIX) }
                    ?.removePrefix(FlickrDownloadManager.TAG_PHOTO_PREFIX)
                    .orEmpty()

                val quality = info.tags
                    .firstOrNull { it.startsWith(FlickrDownloadManager.TAG_QUALITY_PREFIX) }
                    ?.removePrefix(FlickrDownloadManager.TAG_QUALITY_PREFIX)
                    ?.let { android.net.Uri.decode(it) }
                    .orEmpty()

                val progress = info.progress
                    .getInt(DownloadWorker.KEY_PROGRESS, -1)

                val fileName = info.outputData
                    .getString(DownloadWorker.KEY_FILE_NAME)

                val width = info.outputData
                    .getInt(DownloadWorker.KEY_WIDTH, 0)

                val height = info.outputData
                    .getInt(DownloadWorker.KEY_HEIGHT, 0)

                val isActive =
                    info.state == WorkInfo.State.ENQUEUED ||
                    info.state == WorkInfo.State.RUNNING ||
                    info.state == WorkInfo.State.BLOCKED

                val stateText = when (info.state) {
                    WorkInfo.State.ENQUEUED ->
                        tr(english, "Waiting in queue", "در صف دانلود")

                    WorkInfo.State.RUNNING ->
                        if (progress >= 0) "$progress%"
                        else tr(english, "Preparing download", "آماده‌سازی دانلود")

                    WorkInfo.State.BLOCKED ->
                        tr(english, "Blocked", "در انتظار")

                    WorkInfo.State.SUCCEEDED ->
                        tr(english, "Saved successfully", "با موفقیت ذخیره شد")

                    WorkInfo.State.FAILED ->
                        tr(english, "Download failed", "دانلود ناموفق بود")

                    WorkInfo.State.CANCELLED ->
                        tr(english, "Cancelled", "لغوشده")
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, GlassBlueBorder),
                    colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        Text(
                            title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2
                        )

                        Text(
                            "ID: $photoId",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (quality.isNotBlank()) {
                            Text(
                                tr(english, "Quality", "کیفیت") + ": $quality",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            stateText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when (info.state) {
                                WorkInfo.State.SUCCEEDED -> Color(0xFF20A878)
                                WorkInfo.State.FAILED -> MaterialTheme.colorScheme.error
                                WorkInfo.State.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )

                        if (info.state == WorkInfo.State.RUNNING) {
                            if (progress >= 0) {
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0, 100) / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        if (info.state == WorkInfo.State.SUCCEEDED) {
                            if (!fileName.isNullOrBlank()) {
                                Text(
                                    fileName,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (width > 0 && height > 0) {
                                Text(
                                    "${width} × ${height}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (info.state == WorkInfo.State.FAILED) {
                            val error = info.outputData
                                .getString(DownloadWorker.KEY_ERROR)
                                .orEmpty()

                            if (error.isNotBlank()) {
                                Text(
                                    error,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        if (isActive) {
                            Button(
                                onClick = {
                                    WorkManager.getInstance(context)
                                        .cancelWorkById(info.id)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.90f)
                                )
                            ) {
                                Text(
                                    tr(english, "Cancel download", "لغو دانلود")
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun SettingsPage(
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onThemeChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Text(
            tr(english, "Settings", "تنظیمات"),
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold
        )

        Text(
            tr(english, "Make Flickr Studio yours.",
                "فلیکر استودیو را مطابق سلیقه خودت تنظیم کن."),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(
                1.dp,
                GlassBlueBorder
            ),
            colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(21.dp),
                verticalArrangement = Arrangement.spacedBy(19.dp)
            ) {
                Text(
                    tr(english, "Appearance", "ظاهر برنامه"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )

                SettingSwitch(
                    title = tr(english, "Dark appearance", "تم تاریک"),
                    subtitle = tr(english, "Use the dark color palette",
                        "استفاده از رنگ‌بندی تیره"),
                    checked = darkMode,
                    onChange = onThemeChange
                )

                HorizontalDivider(
                    color = GlassHighlight
                )

                SettingSwitch(
                    title = tr(english, "English language", "زبان انگلیسی"),
                    subtitle = tr(english, "Switch between English and Persian",
                        "تغییر بین زبان فارسی و انگلیسی"),
                    checked = english,
                    onChange = onLanguageChange
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(
                1.dp,
                GlassBlueBorder
            ),
            colors = CardDefaults.cardColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(21.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "FLICKR STUDIO",
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    tr(english, "Premium photo downloader",
                        "دانلودر حرفه‌ای عکس"),
                    fontSize = 12.sp
                )
                Text(
                    "Version 1.0  •  Android",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange
        )
    }
}

@Composable
fun FloatingNavigationBar(
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    english: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        shadowElevation = 5.dp,
        border = BorderStroke(1.dp, GlassBlueBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val labels = listOf(
                tr(english, "Home", "خانه"),
                tr(english, "Downloads", "دانلودها"),
                tr(english, "Settings", "تنظیمات")
            )
            val symbols = listOf("⌂", "↓", "⚙")

            labels.forEachIndexed { index, label ->
                val selected = selectedTab == index

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) ElectricBlue.copy(alpha = 0.20f)
                            else Color.Transparent
                        )
                        .clickable { onSelect(index) }
                        .padding(horizontal = 5.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        symbols[index],
                        fontSize = 17.sp,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold
                        else FontWeight.Medium,
                        maxLines = 1,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

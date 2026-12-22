package com.marcos.anidroid

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AniDroidApp()
                }
            }
        }
    }
}

@Composable
fun AniDroidApp() {
    val scope = rememberCoroutineScope()
    var sourceMode by remember { mutableStateOf("tioanime") } // "tioanime", "animeflv", "miruro", "jkanime"
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var selectedAnime by remember { mutableStateOf<AnimeItem?>(null) }
    var episodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedEp by remember { mutableStateOf("") }
    var streamInfo by remember { mutableStateOf<StreamInfo?>(null) }
    var audioMode by remember { mutableStateOf("sub") }

    when {
        streamInfo != null && selectedAnime != null -> {
            VideoPlayerScreen(
                stream = streamInfo!!,
                animeId = selectedAnime!!.id,
                animeTitle = selectedAnime!!.title,
                episode = selectedEp,
                sourceMode = sourceMode,
                onBack = { streamInfo = null }
            )
        }
        selectedAnime != null -> {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Button(onClick = { selectedAnime = null; episodes = emptyList(); status = "" }) {
                    Text("← Volver")
                }
                Spacer(Modifier.height(12.dp))
                Text(selectedAnime!!.title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))

                when (sourceMode) {
                    "miruro" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = audioMode == "sub",
                                onClick = { audioMode = "sub" },
                                label = { Text("Subtitulado") }
                            )
                            FilterChip(
                                selected = audioMode == "dub",
                                onClick = { audioMode = "dub" },
                                label = { Text("Doblaje (EN)") }
                            )
                        }
                    }
                    "tioanime" -> {
                        Text(
                            text = "Fuente: TioAnime (Sub-ES)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    "animeflv" -> {
                        Text(
                            text = "Fuente: AnimeFLV (Sub-ES · puede dar HTTP 522)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    else -> {
                        Text(
                            text = "Fuente: JKAnime (Experimental - puede no listar episodios)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(status)
                }
                LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                    items(episodes) { ep ->
                        ListItem(
                            headlineContent = { Text("Episodio $ep") },
                            modifier = Modifier.clickable {
                                status = "Cargando stream..."
                                selectedEp = ep
                                scope.launch {
                                    try {
                                        val info = when (sourceMode) {
                                            "tioanime" -> TioAnimeApi.getStream(selectedAnime!!.id, ep)
                                            "animeflv" -> AnimeFlvApi.getStream(selectedAnime!!.id, ep)
                                            "jkanime" -> JkAnimeApi.getStream(selectedAnime!!.id, ep)
                                            else -> MiruroApi.getStream(selectedAnime!!.id, ep, mode = audioMode)
                                        }
                                        if (info != null) {
                                            streamInfo = info
                                            status = ""
                                        } else {
                                            status = "No se encontraron fuentes directas para el ep $ep"
                                        }
                                    } catch (e: Exception) {
                                        status = "Error: ${e.message}"
                                    }
                                }
                            }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
        else -> {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = sourceMode == "tioanime",
                        onClick = {
                            sourceMode = "tioanime"
                            results = emptyList()
                            status = ""
                        },
                        label = { Text("TioAnime (Sub-ES)") }
                    )
                    FilterChip(
                        selected = sourceMode == "animeflv",
                        onClick = {
                            sourceMode = "animeflv"
                            results = emptyList()
                            status = ""
                        },
                        label = { Text("AnimeFLV (Sub-ES)") }
                    )
                    FilterChip(
                        selected = sourceMode == "miruro",
                        onClick = {
                            sourceMode = "miruro"
                            results = emptyList()
                            status = ""
                        },
                        label = { Text("Miruro") }
                    )
                    FilterChip(
                        selected = sourceMode == "jkanime",
                        onClick = {
                            sourceMode = "jkanime"
                            results = emptyList()
                            status = ""
                        },
                        label = { Text("JKAnime (Exp.)") }
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Buscar anime") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (query.isBlank()) return@Button
                            status = "Buscando..."
                            scope.launch {
                                try {
                                    results = when (sourceMode) {
                                        "tioanime" -> TioAnimeApi.search(query.trim())
                                        "animeflv" -> AnimeFlvApi.search(query.trim())
                                        "jkanime" -> JkAnimeApi.search(query.trim())
                                        else -> MiruroApi.search(query.trim())
                                    }
                                    status = if (results.isEmpty()) "Sin resultados" else ""
                                } catch (e: Exception) {
                                    status = "Error: ${e.message}"
                                }
                            }
                        },
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text("Ir")
                    }
                }
                if (status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(status)
                }
                LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                    items(results) { anime ->
                        ListItem(
                            headlineContent = { Text(anime.title) },
                            modifier = Modifier.clickable {
                                selectedAnime = anime
                                status = "Cargando episodios..."
                                scope.launch {
                                    try {
                                        episodes = when (sourceMode) {
                                            "tioanime" -> TioAnimeApi.getEpisodes(anime.id)
                                            "animeflv" -> AnimeFlvApi.getEpisodes(anime.id)
                                            "jkanime" -> JkAnimeApi.getEpisodes(anime.id)
                                            else -> MiruroApi.getEpisodes(anime.id)
                                        }
                                        status = if (episodes.isEmpty()) "Sin episodios aún" else ""
                                    } catch (e: Exception) {
                                        status = "Error: ${e.message}"
                                    }
                                }
                            }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    stream: StreamInfo,
    animeId: String,
    animeTitle: String,
    episode: String,
    sourceMode: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var isFullscreen by remember { mutableStateOf(false) }
    var isZoomed by remember { mutableStateOf(false) }
    var selectedSub by remember(stream.url) { mutableStateOf<SubTrack?>(null) }
    var translatedSub by remember(stream.url) { mutableStateOf<SubTrack?>(null) }
    var isTranslating by remember(stream.url) { mutableStateOf(false) }
    var subStatus by remember(stream.url) { mutableStateOf("") }

    var downloadOptions by remember(stream.url) { mutableStateOf<List<DownloadOption>>(emptyList()) }
    var showDownloadDialog by remember(stream.url) { mutableStateOf(false) }
    var isLoadingDownloads by remember(stream.url) { mutableStateOf(false) }

    val player = remember(stream.url) {
        val headers = mutableMapOf<String, String>()
        if (stream.referer.isNotEmpty()) headers["Referer"] = stream.referer
        if (stream.origin.isNotEmpty()) headers["Origin"] = stream.origin

        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(stream.url)))
                prepare()
                playWhenReady = true
            }
    }

    // Cambia el subtítulo manteniendo el minuto exacto de reproducción
    LaunchedEffect(selectedSub) {
        val currentPos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady

        val mediaBuilder = MediaItem.Builder().setUri(Uri.parse(stream.url))
        selectedSub?.let { sub ->
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(sub.lang)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            mediaBuilder.setSubtitleConfigurations(listOf(subConfig))
        }

        player.setMediaItem(mediaBuilder.build(), currentPos)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    LaunchedEffect(isFullscreen) {
        activity?.let { act ->
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (isFullscreen) {
                WindowCompat.setDecorFitsSystemWindows(act.window, false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    act.window.attributes = act.window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                WindowCompat.setDecorFitsSystemWindows(act.window, true)
                controller.show(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.let { act ->
                WindowCompat.setDecorFitsSystemWindows(act.window, true)
                val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    if (showDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            title = { Text("Descargar Ep $episode") },
            text = {
                if (downloadOptions.isEmpty()) {
                    Text("No se encontraron enlaces de descarga.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        downloadOptions.forEach { opt ->
                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(opt.url))
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        subStatus = "No se pudo abrir el enlace: ${e.message}"
                                    }
                                    showDownloadDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(opt.server)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!isFullscreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onBack) {
                        Text("← Volver")
                    }
                    Button(onClick = { isFullscreen = true }) {
                        Text("Pantalla completa")
                    }
                    Button(
                        enabled = !isLoadingDownloads,
                        onClick = {
                            if (stream.url.contains(".mp4", ignoreCase = true)) {
                                try {
                                    JkAnimeApi.enqueueDownload(
                                        context = context,
                                        url = stream.url,
                                        fileName = "${animeTitle}_Ep$episode.mp4",
                                        referer = stream.referer
                                    )
                                    subStatus = "Descarga iniciada en Descargas/AniDroid"
                                } catch (e: Exception) {
                                    subStatus = "Error al descargar: ${e.message}"
                                }
                            } else if (sourceMode != "miruro") {
                                isLoadingDownloads = true
                                subStatus = "Buscando enlaces de descarga..."
                                scope.launch {
                                    try {
                                        downloadOptions = when (sourceMode) {
                                            "tioanime" -> TioAnimeApi.getDownloadOptions(animeId, episode)
                                            "animeflv" -> AnimeFlvApi.getDownloadOptions(animeId, episode)
                                            else -> JkAnimeApi.getDownloadOptions(animeId, episode)
                                        }
                                        showDownloadDialog = true
                                        subStatus = ""
                                    } catch (e: Exception) {
                                        subStatus = "Error al buscar descargas: ${e.message}"
                                    } finally {
                                        isLoadingDownloads = false
                                    }
                                }
                            } else {
                                subStatus = "Este stream (.m3u8) no permite descarga directa"
                            }
                        }
                    ) {
                        Text(if (isLoadingDownloads) "Buscando..." else "Descargar")
                    }
                }

                if (stream.subtitles.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = selectedSub == null,
                            onClick = {
                                selectedSub = null
                                subStatus = ""
                            },
                            label = { Text("Sin subs") }
                        )

                        if (stream.getEnglishSubtitle() != null) {
                            FilterChip(
                                selected = translatedSub != null && selectedSub?.url == translatedSub?.url,
                                onClick = {
                                    if (isTranslating) return@FilterChip
                                    if (translatedSub != null) {
                                        selectedSub = translatedSub
                                        subStatus = ""
                                        return@FilterChip
                                    }
                                    val enSub = stream.getEnglishSubtitle() ?: return@FilterChip
                                    isTranslating = true
                                    subStatus = "Traduciendo subtítulos a español..."
                                    scope.launch {
                                        try {
                                            val translatedVtt = SubTranslator.translateVtt(
                                                context = context,
                                                vttUrl = enSub.url,
                                                targetLang = "es",
                                                sourceLang = "en",
                                                referer = stream.referer,
                                                origin = stream.origin
                                            )
                                            val file = SubTranslator.saveToCache(context, translatedVtt, "sub_es.vtt")
                                            val localSub = SubTrack(
                                                label = "ES (Auto · Exp.)",
                                                lang = "es",
                                                url = file.toURI().toString()
                                            )
                                            translatedSub = localSub
                                            selectedSub = localSub
                                            subStatus = "Subtítulos traducidos listos"
                                        } catch (e: Exception) {
                                            subStatus = "Error al traducir: ${e.message}"
                                        } finally {
                                            isTranslating = false
                                        }
                                    }
                                },
                                label = { Text(if (isTranslating) "Traduciendo..." else "ES (Auto · Exp.)") }
                            )
                        }

                        stream.subtitles.forEach { sub ->
                            FilterChip(
                                selected = selectedSub?.url == sub.url,
                                onClick = {
                                    selectedSub = sub
                                    subStatus = ""
                                },
                                label = { Text(sub.label) }
                            )
                        }
                    }
                }

                if (subStatus.isNotEmpty()) {
                    Text(
                        text = subStatus,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }

            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        this.resizeMode = if (isZoomed) {
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        } else {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = if (isZoomed) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isFullscreen) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = { isFullscreen = false },
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                ) {
                    Text("Salir", modifier = Modifier.padding(horizontal = 8.dp))
                }
                SmallFloatingActionButton(
                    onClick = { isZoomed = !isZoomed },
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                ) {
                    Text(
                        if (isZoomed) "Ajustar" else "Zoom",
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }
}
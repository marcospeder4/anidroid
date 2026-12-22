package com.marcos.anidroid

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class DownloadOption(
    val server: String,
    val url: String
)

object JkAnimeApi {
    private const val BASE = "https://jkanime.net"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun fetch(url: String, referer: String = "$BASE/"): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "es-AR,es;q=0.9,en;q=0.8")
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw Exception("HTTP ${res.code} en $url")
            return res.body?.string() ?: ""
        }
    }

    // 1. Buscar anime por nombre
    suspend fun search(query: String): List<AnimeItem> = withContext(Dispatchers.IO) {
        val slugQuery = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "_")
        val html = fetch("$BASE/buscar/$slugQuery/")
        val results = mutableListOf<AnimeItem>()

        // Captura las tarjetas <div class="anime__item__text"> ... <h5><a href="https://jkanime.net/slug/">Titulo</a></h5>
        val cardRegex = Regex(
            """<h5[^>]*>\s*<a[^>]*href="https?://[^/]+/([^/"]+)/?"[^>]*>([^<]+)</a>""",
            RegexOption.IGNORE_CASE
        )
        for (match in cardRegex.findAll(html)) {
            val id = match.groupValues[1].trim()
            val title = decodeHtml(match.groupValues[2].trim())
            if (id.isNotEmpty() && title.isNotEmpty() &&
                !id.startsWith("buscar") && !id.startsWith("directorio")
            ) {
                results.add(AnimeItem(id = id, title = title))
            }
        }
        results.distinctBy { it.id }
    }

    // 2. Obtener lista de episodios (más tolerante al HTML de JKAnime)
    suspend fun getEpisodes(animeId: String): List<String> = withContext(Dispatchers.IO) {
        val html = fetch("$BASE/$animeId/")
        val escapedId = Regex.escape(animeId)

        // 1) Rangos tipo "1 - 12" en paginación (sin depender de class="numbers")
        val rangeEnd = Regex("""\b\d+\s*-\s*(\d+)\s*</a>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(html)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull()

        // 2) Enlaces directos al episodio: /anime-id/12 o /anime-id/12/
        val linkMax = Regex("""/$escapedId/(\d+)/?(?=["'\s?#])""")
            .findAll(html)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull()

        // 3) Textos sueltos tipo "Episodio 12" o "Ep 12"
        val textMax = Regex("""(?:Episodio|Ep\.?)\s*(\d+)""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull()

        val lastEp = listOfNotNull(rangeEnd, linkMax, textMax).maxOrNull()
            ?: return@withContext emptyList()

        (1..lastEp).map { it.toString() }
    }

    // 3. Extraer stream directo (sin WebView) para ExoPlayer
    suspend fun getStream(animeId: String, ep: String): StreamInfo? =
        withContext(Dispatchers.IO) {
            val epUrl = "$BASE/$animeId/$ep/"
            val html = fetch(epUrl)

            // JKAnime incluye: var servers = [{"remote":"BASE64_URL","server":"Desu",...}, ...];
            val serversJson = Regex("""var\s+servers\s*=\s*(\[.*?\]);""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1)
                ?: return@withContext null

            val arr = JSONArray(serversJson)
            val embedUrls = mutableListOf<Pair<String, String>>()

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val serverName = obj.optString("server", "unknown").lowercase()
                val remoteB64 = obj.optString("remote", "")
                if (remoteB64.isEmpty()) continue
                val decoded = try {
                    String(Base64.decode(remoteB64, Base64.DEFAULT), Charsets.UTF_8).trim()
                } catch (_: Exception) {
                    continue
                }
                embedUrls.add(serverName to decoded)
            }

            // Priorizamos servidores propios de JKAnime (um / desu / jkplayer) que exponen m3u8/mp4 directo
            val ordered = embedUrls.sortedBy { (name, url) ->
                when {
                    name.contains("desu") || url.contains("jkplayer/um") -> 0
                    name.contains("nozomi") || url.contains("jkplayer/umv") -> 1
                    name.contains("mp4upload") -> 2
                    else -> 3
                }
            }

            for ((_, embedUrl) in ordered) {
                val fullEmbed = if (embedUrl.startsWith("http")) embedUrl else "$BASE$embedUrl"
                val directUrl = try {
                    resolveDirectMedia(fullEmbed, epUrl)
                } catch (_: Exception) {
                    null
                }

                if (!directUrl.isNullOrBlank()) {
                    return@withContext StreamInfo(
                        url = directUrl,
                        referer = fullEmbed,
                        origin = extractOrigin(fullEmbed),
                        subtitles = emptyList() // Ya viene con subs en español pegados al video
                    )
                }
            }

            null
        }

    // Intenta sacar el .m3u8 o .mp4 directo de la página del reproductor
    private fun resolveDirectMedia(embedUrl: String, referer: String): String? {
        val html = fetch(embedUrl, referer = referer)

        // Patrón común en JKPlayer / Desu / DPlayer / JWPlayer: url: 'https://...m3u8' o file: "..."
        val patterns = listOf(
            Regex("""(?:url|file|src)\s*[:=]\s*['"](https?://[^'"]+\.(?:m3u8|mp4)[^'"]*)['"]"""),
            Regex("""<source[^>]*src=['"](https?://[^'"]+\.(?:mp4|m3u8)[^'"]*)['"]"""),
            Regex("""src\s*:\s*['"](https?://[^'"]+\.(?:mp4|m3u8)[^'"]*)['"]""")
        )

        for (p in patterns) {
            val found = p.find(html)?.groupValues?.get(1)
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    // 4. Extraer tabla de enlaces de descarga del episodio
    suspend fun getDownloadOptions(animeId: String, ep: String): List<DownloadOption> =
        withContext(Dispatchers.IO) {
            val html = fetch("$BASE/$animeId/$ep/")
            val options = mutableListOf<DownloadOption>()

            val tableBlock = Regex("""<div[^>]*class="[^"]*download[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1) ?: html

            val rowRegex = Regex(
                """<tr[^>]*>.*?<td[^>]*>([^<]+)</td>.*?<a[^>]*href="(https?://[^"]+)"[^>]*>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            )
            for (m in rowRegex.findAll(tableBlock)) {
                val server = decodeHtml(m.groupValues[1].trim())
                val url = m.groupValues[2].trim()
                if (url.isNotEmpty() && !url.contains("jkanime.net")) {
                    options.add(DownloadOption(server = server, url = url))
                }
            }
            options.distinctBy { it.url }
        }

    // 5. Encolar descarga directa (.mp4) en el DownloadManager nativo de Android
    fun enqueueDownload(
        context: Context,
        url: String,
        fileName: String,
        referer: String = ""
    ) {
        val safeName = fileName.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(safeName)
            .setDescription("Descargando episodio con AniDroid")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "AniDroid/$safeName"
            )
            .addRequestHeader("User-Agent", UA)

        if (referer.isNotEmpty()) {
            request.addRequestHeader("Referer", referer)
        }

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.enqueue(request)
    }

    private fun extractOrigin(url: String): String {
        return Regex("""^(https?://[^/]+)""").find(url)?.groupValues?.get(1) ?: ""
    }

    private fun decodeHtml(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
package com.marcos.anidroid

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object AnimeFlvApi {
    private const val BASE = "https://www3.animeflv.net"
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
            .header("Accept-Language", "es-AR,es;q=0.9,en;q=0.8")
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw Exception("HTTP ${res.code} en $url")
            return res.body?.string() ?: ""
        }
    }

    suspend fun search(query: String): List<AnimeItem> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val html = fetch("$BASE/browse?q=$encoded")
        val results = mutableListOf<AnimeItem>()

        val cardRegex = Regex(
            """<article[^>]*class="Anime[^"]*"[^>]*>.*?<a[^>]*href="/anime/([^"]+)"[^>]*>.*?<h3[^>]*class="Title"[^>]*>([^<]+)</h3>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        for (m in cardRegex.findAll(html)) {
            val id = m.groupValues[1].trim()
            val title = decodeHtml(m.groupValues[2].trim())
            if (id.isNotEmpty() && title.isNotEmpty()) {
                results.add(AnimeItem(id = id, title = title))
            }
        }
        results.distinctBy { it.id }
    }

    suspend fun getEpisodes(animeId: String): List<String> = withContext(Dispatchers.IO) {
        val html = fetch("$BASE/anime/$animeId")
        val arrayText = Regex("""var\s+episodes\s*=\s*\[(.*?)\];""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return@withContext emptyList()

        // Formato típico: [[12,12345],[11,12344],...]
        Regex("""\[(\d+)\s*,\s*\d+\]""").findAll(arrayText)
            .map { it.groupValues[1] }
            .distinct()
            .sortedBy { it.toIntOrNull() ?: 0 }
            .toList()
    }

    suspend fun getStream(animeId: String, ep: String): StreamInfo? =
        withContext(Dispatchers.IO) {
            val epUrl = "$BASE/ver/$animeId-$ep"
            val html = fetch(epUrl)

            val jsonText = Regex("""var\s+videos\s*=\s*(\{.*?\});""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1) ?: return@withContext null

            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("SUB") ?: return@withContext null

            val candidates = mutableListOf<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val server = obj.optString("server", "").lowercase()
                val code = obj.optString("code", "").replace("\\/", "/").trim()
                if (code.startsWith("http")) {
                    candidates.add(server to code)
                }
            }

            val ordered = candidates.sortedBy { (server, _) ->
                when {
                    server.contains("yourupload") -> 0
                    server.contains("mp4upload") -> 1
                    server.contains("okru") -> 2
                    else -> 3
                }
            }

            for ((_, embedUrl) in ordered) {
                val direct = try {
                    resolveDirectMedia(embedUrl, epUrl)
                } catch (_: Exception) {
                    null
                }
                if (!direct.isNullOrBlank()) {
                    return@withContext StreamInfo(
                        url = direct,
                        referer = embedUrl,
                        origin = extractOrigin(embedUrl),
                        subtitles = emptyList()
                    )
                }
            }
            null
        }

    suspend fun getDownloadOptions(animeId: String, ep: String): List<DownloadOption> =
        withContext(Dispatchers.IO) {
            val html = fetch("$BASE/ver/$animeId-$ep")
            val options = mutableListOf<DownloadOption>()
            val rowRegex = Regex(
                """<tr[^>]*>.*?<td[^>]*>([^<]+)</td>.*?href="(https?://[^"]+)"[^>]*>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            )
            for (m in rowRegex.findAll(html)) {
                val server = decodeHtml(m.groupValues[1].trim())
                val url = m.groupValues[2].trim()
                if (url.isNotEmpty() && !url.contains("animeflv.net")) {
                    options.add(DownloadOption(server = server, url = url))
                }
            }
            options.distinctBy { it.url }
        }

    private fun resolveDirectMedia(embedUrl: String, referer: String): String? {
        val html = fetch(embedUrl, referer = referer)
        val patterns = listOf(
            Regex("""(?:file|src|url)\s*[:=]\s*['"](https?://[^'"]+\.(?:m3u8|mp4)[^'"]*)['"]"""),
            Regex("""<source[^>]*src=['"](https?://[^'"]+\.(?:mp4|m3u8)[^'"]*)['"]"""),
            Regex("""property="og:video"[^>]*content="(https?://[^"]+\.mp4[^"]*)"""")
        )
        for (p in patterns) {
            val found = p.find(html)?.groupValues?.get(1)
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun extractOrigin(url: String): String =
        Regex("""^(https?://[^/]+)""").find(url)?.groupValues?.get(1) ?: ""

    private fun decodeHtml(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}
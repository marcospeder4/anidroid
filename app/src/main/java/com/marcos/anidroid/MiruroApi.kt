package com.marcos.anidroid

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AnimeItem(val id: String, val title: String)

data class SubTrack(
    val label: String,
    val lang: String,
    val url: String
)

data class StreamInfo(
    val url: String,
    val referer: String,
    val origin: String,
    val subtitles: List<SubTrack>
) {
    fun getEnglishSubtitle(): SubTrack? {
        return subtitles.firstOrNull {
            it.lang.startsWith("en", ignoreCase = true) ||
                    it.label.contains("english", ignoreCase = true)
        } ?: subtitles.firstOrNull()
    }
}

object MiruroApi {
    private const val BASE = "https://miruro.cx"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun fetch(url: String, referer: String = "", origin: String = ""): String {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
        if (referer.isNotEmpty()) reqBuilder.header("Referer", referer)
        if (origin.isNotEmpty()) reqBuilder.header("Origin", origin)

        client.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) throw Exception("Error HTTP ${res.code}")
            return res.body?.string() ?: ""
        }
    }

    // Equivalente a miruro_search
    suspend fun search(query: String): List<AnimeItem> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = fetch("$BASE/search?q=$encoded")
        val results = mutableListOf<AnimeItem>()

        val itemsBlock = Regex("""items:\[(.*?)\],entityItems:""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return@withContext emptyList()

        val entryRegex = Regex("""\{id:"([^"]+)".*?title:\{(.*?)\},format:""")
        for (match in entryRegex.findAll(itemsBlock)) {
            val id = match.groupValues[1]
            val titleBlock = match.groupValues[2]
            val title = Regex("""english:"([^"]+)"""").find(titleBlock)?.groupValues?.get(1)
                ?: Regex("""romaji:"([^"]+)"""").find(titleBlock)?.groupValues?.get(1)
                ?: continue
            results.add(AnimeItem(id = id, title = title))
        }
        results
    }

    // Equivalente a miruro_episodes
    suspend fun getEpisodes(animeId: String): List<String> = withContext(Dispatchers.IO) {
        val html = fetch("$BASE/watch/$animeId/x?ep=1")
        val epRegex = Regex("""[,{;]number:(\d+(?:\.\d+)?)|\.number=(\d+(?:\.\d+)?)""")
        epRegex.findAll(html)
            .mapNotNull { it.groupValues[1].ifEmpty { it.groupValues[2] }.ifEmpty { null } }
            .distinct()
            .sortedBy { it.toFloatOrNull() ?: 0f }
            .toList()
    }

    // Equivalente a miruro_media (permite elegir sub/dub y trae todos los subtítulos)
    suspend fun getStream(animeId: String, ep: String, mode: String = "sub"): StreamInfo? =
        withContext(Dispatchers.IO) {
            val html = fetch("$BASE/watch/$animeId/x?ep=$ep")
            val wanted = if (mode == "dub") listOf("dub") else listOf("ssub", "sub")

            val tracksBlock = Regex("""tracks:\[(.*?)\],config:""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1) ?: return@withContext null

            for (kind in wanted) {
                val trackSection = tracksBlock.split("{track:\"")
                    .firstOrNull { it.startsWith("$kind\"") } ?: continue

                val url = Regex("""streams:\[\{url:"([^"]+)"""").find(trackSection)?.groupValues?.get(1)
                    ?: continue
                val referer = Regex("""Referer:"([^"]*)"""").find(trackSection)?.groupValues?.get(1) ?: ""
                val origin = Regex("""Origin:"([^"]*)"""").find(trackSection)?.groupValues?.get(1)
                    ?: Regex("""^(https?://[^/]+)""").find(referer)?.groupValues?.get(1) ?: ""

                // Permite query strings opcionales (ej: .vtt?token=abc)
                val subRegex = Regex("""\{[^{}]*file:"([^"]+\.(?:vtt|srt|ass)(?:\?[^"]*)?)"[^{}]*\}""")
                val subs = subRegex.findAll(trackSection).mapNotNull { m ->
                    val block = m.value
                    val file = m.groupValues[1]
                    val lang = Regex("""language:"([^"]+)"""").find(block)?.groupValues?.get(1) ?: "und"
                    val label = Regex("""label:"([^"]+)"""").find(block)?.groupValues?.get(1) ?: lang
                    SubTrack(label = label, lang = lang, url = file)
                }.distinctBy { it.url }.toList()

                return@withContext StreamInfo(
                    url = url,
                    referer = referer,
                    origin = origin,
                    subtitles = subs
                )
            }
            null
        }
}
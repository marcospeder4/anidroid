package com.marcos.anidroid

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

object SubTranslator {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // Descarga el .vtt/.srt en RAM, lo normaliza a VTT, traduce solo el texto y lo devuelve listo
    suspend fun translateVtt(
        context: Context,
        vttUrl: String,
        targetLang: String = "es",
        sourceLang: String = "en",
        referer: String = "",
        origin: String = ""
    ): String = withContext(Dispatchers.IO) {
        val vttOrigin = try {
            val uri = URI(vttUrl)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            ""
        }

        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        val attempts = buildList {
            if (referer.isNotEmpty() || origin.isNotEmpty()) add(referer to origin)
            if (vttOrigin.isNotEmpty()) add("$vttOrigin/" to vttOrigin)
            add("https://miruro.cx/" to "https://miruro.cx")
            add("" to "")
        }.distinct()

        var rawSub: String? = null
        var lastCode = 0

        // 1. Intentar con OkHttp
        for ((ref, org) in attempts) {
            try {
                val reqBuilder = Request.Builder()
                    .url(vttUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                    .header("Accept-Language", "en-US,en;q=0.9,es;q=0.8")
                if (ref.isNotEmpty()) reqBuilder.header("Referer", ref)
                if (org.isNotEmpty()) reqBuilder.header("Origin", org)

                client.newCall(reqBuilder.build()).execute().use { res ->
                    lastCode = res.code
                    if (res.isSuccessful) {
                        rawSub = res.body?.string() ?: ""
                    }
                }
                if (!rawSub.isNullOrBlank()) break
            } catch (_: Exception) {
            }
        }

        // 2. Respaldo con HttpURLConnection
        if (rawSub.isNullOrBlank()) {
            for ((ref, org) in attempts) {
                try {
                    val conn = (URL(vttUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 20000
                        setRequestProperty("User-Agent", ua)
                        setRequestProperty("Accept", "*/*")
                        if (ref.isNotEmpty()) setRequestProperty("Referer", ref)
                        if (org.isNotEmpty()) setRequestProperty("Origin", org)
                    }
                    lastCode = conn.responseCode
                    if (lastCode in 200..299) {
                        rawSub = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        conn.disconnect()
                        break
                    }
                    conn.disconnect()
                } catch (_: Exception) {
                }
            }
        }

        // 3. Respaldo definitivo con WebView invisible (usa Chromium real)
        if (rawSub.isNullOrBlank()) {
            rawSub = fetchWithWebView(context, vttUrl, referer.ifEmpty { "https://miruro.cx/" })
        }

        val finalSub = rawSub?.takeIf { it.isNotBlank() }
            ?: throw Exception("HTTP $lastCode en $vttUrl")

        // Convertir .srt a .vtt si hace falta
        val normalized = normalizeToVtt(finalSub)

        val lines = normalized.replace("\r\n", "\n").split("\n")
        val textIndices = mutableListOf<Int>()
        val textLines = mutableListOf<String>()
        val htmlTagRegex = Regex("""<[^>]+>""")

        var inCue = false
        for ((i, line) in lines.withIndex()) {
            val trimmed = line.trim()
            when {
                trimmed.contains("-->") -> { inCue = true }
                trimmed.isEmpty() -> { inCue = false }
                inCue && !trimmed.startsWith("NOTE") -> {
                    val clean = trimmed.replace(htmlTagRegex, "").trim()
                    if (clean.isNotEmpty()) {
                        textIndices.add(i)
                        textLines.add(clean)
                    }
                }
            }
        }

        if (textLines.isEmpty()) return@withContext normalized

        // Agrupar en lotes para hacer pocas peticiones a Google Translate
        val translatedLines = mutableListOf<String>()
        val batch = mutableListOf<String>()
        var batchChars = 0

        suspend fun flushBatch() {
            if (batch.isEmpty()) return
            val joined = batch.joinToString("\n")
            val translated = googleTranslate(joined, sourceLang, targetLang)
            val split = translated.split("\n")
            if (split.size == batch.size) {
                translatedLines.addAll(split)
            } else {
                batch.forEach { translatedLines.add(it) }
            }
            batch.clear()
            batchChars = 0
        }

        for (t in textLines) {
            if (batchChars + t.length > 1500) {
                flushBatch()
            }
            batch.add(t)
            batchChars += t.length + 1
        }
        flushBatch()

        // Reconstruir el .vtt respetando exactamente los tiempos originales
        val result = lines.toMutableList()
        for ((idx, linePos) in textIndices.withIndex()) {
            if (idx < translatedLines.size) {
                result[linePos] = translatedLines[idx]
            }
        }
        result.joinToString("\n")
    }

    private fun normalizeToVtt(content: String): String {
        val clean = content.removePrefix("\uFEFF").replace("\r\n", "\n").trim()
        if (clean.startsWith("WEBVTT")) return clean
        val converted = clean.lines().joinToString("\n") { line ->
            if (line.contains("-->")) line.replace(",", ".") else line
        }
        return "WEBVTT\n\n$converted"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchWithWebView(
        context: Context,
        url: String,
        referer: String
    ): String? = suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val webView = WebView(context.applicationContext)
            var finished = false
            var attemptsLeft = 10

            fun done(result: String?) {
                if (!finished) {
                    finished = true
                    webView.stopLoading()
                    webView.destroy()
                    if (cont.isActive) cont.resume(result)
                }
            }

            fun checkContent() {
                if (finished) return
                webView.evaluateJavascript(
                    "(function(){ return document.body ? document.body.innerText : ''; })()"
                ) { raw ->
                    val text = decodeJsString(raw)
                    when {
                        text.contains("-->") -> done(text)
                        attemptsLeft > 0 -> {
                            attemptsLeft--
                            mainHandler.postDelayed({ checkContent() }, 1000)
                        }
                        else -> done(null)
                    }
                }
            }

            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = true
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    mainHandler.postDelayed({ checkContent() }, 1000)
                }
            }

            mainHandler.postDelayed({ done(null) }, 14000)

            val headers = mutableMapOf<String, String>()
            if (referer.isNotEmpty()) headers["Referer"] = referer
            webView.loadUrl(url, headers)
        }
    }

    private fun decodeJsString(js: String?): String {
        if (js == null || js == "null") return ""
        return try {
            JSONArray("[$js]").getString(0)
        } catch (_: Exception) {
            ""
        }
    }

    private fun googleTranslate(text: String, sl: String, tl: String): String {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$tl&dt=t&q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw Exception("Error del traductor (HTTP ${res.code})")
            val body = res.body?.string() ?: return text
            val json = JSONArray(body)
            val sentences = json.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                sb.append(sentences.getJSONArray(i).getString(0))
            }
            return sb.toString()
        }
    }

    fun saveToCache(context: Context, vttContent: String, fileName: String = "sub_es.vtt"): File {
        val file = File(context.cacheDir, fileName)
        file.writeText(vttContent, Charsets.UTF_8)
        return file
    }
}
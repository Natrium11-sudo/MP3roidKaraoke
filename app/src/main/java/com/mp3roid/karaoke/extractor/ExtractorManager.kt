package com.mp3roid.karaoke.extractor

import com.mp3roid.karaoke.data.VideoItem
import com.mp3roid.karaoke.data.Whitelist
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object ExtractorManager {

    private const val WEB_API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
    private const val ANDROID_API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
    private val API_KEY: String get() = WEB_API_KEY
    private const val WEB_CLIENT_VERSION = "2.20230920.00.00"
    private const val ANDROID_CLIENT_VERSION = "19.09.37"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val ANDROID_USER_AGENT =
        "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"

    private fun contextJson(client: String): JSONObject = JSONObject().apply {
        val clientObj = JSONObject().apply {
            put("hl", "de")
            put("gl", "DE")
            put("utcOffsetMinutes", 0)
            if (client == "ANDROID") {
                put("clientName", "ANDROID")
                put("clientVersion", ANDROID_CLIENT_VERSION)
                put("androidSdkVersion", 30)
            } else {
                put("clientName", "WEB")
                put("clientVersion", WEB_CLIENT_VERSION)
            }
        }
        put("client", clientObj)
    }

    private fun userAgent(client: String): String =
        if (client == "ANDROID") ANDROID_USER_AGENT else WEB_USER_AGENT

    private fun httpPost(endpoint: String, body: JSONObject, client: String, apiKey: String = WEB_API_KEY): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://www.youtube.com/youtubei/v1/$endpoint?key=$apiKey")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("User-Agent", userAgent(client))
                setRequestProperty("Accept-Language", "de-DE,de;q=0.9")
                setRequestProperty("Cookie", "CONSENT=YES+cb.20220419-08-p0.en+FX+123; GPS=1")
                if (client == "ANDROID") {
                    setRequestProperty("X-YouTube-Client-Name", "3")
                    setRequestProperty("X-YouTube-Client-Version", ANDROID_CLIENT_VERSION)
                }
                doOutput = true
                connectTimeout = 15000
                readTimeout = 20000
            }
            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode !in 200..299) {
                val err = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
                Log.e("ExtractorManager", "httpPost $endpoint client=$client code=${conn.responseCode} body=$err")
                return null
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.e("ExtractorManager", "httpPost error", e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    // ---------- Query manipulation (kid safety) ----------
    fun buildQuery(raw: String): String {
        val q = raw.trim()
        if (q.isEmpty()) return q
        val lower = q.lowercase()
        val karaokeTerms = listOf("karaoke", "sing along", "singalong", "karaoke version", "sing-a-long")
        val hasKaraoke = karaokeTerms.any { lower.contains(it) }
        return if (hasKaraoke) q else "$q karaoke"
    }

    // ---------- Search ----------
    fun search(rawQuery: String): List<VideoItem> {
        val query = buildQuery(rawQuery)
        if (query.isBlank()) return emptyList()
        val body = JSONObject().apply {
            put("context", contextJson("WEB"))
            put("query", query)
        }
        val json = httpPost("search", body, "WEB") ?: return emptyList()
        val result = mutableListOf<VideoItem>()
        try {
            val root = JSONObject(json)
            val contents = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnSearchResultsRenderer")
                ?.optJSONObject("primaryContents")
                ?.optJSONObject("sectionListRenderer")
                ?.optJSONArray("contents") ?: JSONArray()
            for (i in 0 until contents.length()) {
                val section = contents.optJSONObject(i) ?: continue
                val items = section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents") ?: continue
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: continue
                    val vr = item.optJSONObject("videoRenderer") ?: continue
                    val videoId = vr.optString("videoId")
                    if (videoId.isBlank()) continue
                    val title = vr.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                    val channel = (vr.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: vr.optJSONObject("shortBylineText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: "")
                    val durationText = vr.optJSONObject("lengthText")?.optString("simpleText") ?: ""
                    val duration = parseDuration(durationText)
                    // Block Shorts: url or duration <= 60s
                    if (duration in 1..60) continue
                    if (!Whitelist.isAllowed(channel)) continue
                    val thumbs = vr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumbUrl = if (thumbs != null && thumbs.length() > 0)
                        thumbs.optJSONObject(thumbs.length() - 1).optString("url") else ""
                    result.add(VideoItem(videoId, title, channel, thumbUrl, duration))
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return result
    }

    // ---------- Stream extraction ----------
    private val pipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi-libre.kavin.rocks",
        "https://api.piped.private.coffee",
        "https://pipedapi.ducks.party"
    )

    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.fdn.fr",
        "https://vid.puffyan.us"
    )

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", WEB_USER_AGENT)
                setRequestProperty("Accept", "application/json")
                connectTimeout = 15000
                readTimeout = 20000
            }
            if (conn.responseCode !in 200..299) {
                Log.w("ExtractorManager", "httpGet $url -> ${conn.responseCode}")
                return null
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w("ExtractorManager", "httpGet error $url", e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun getStreamUrlPiped(videoId: String): String? {
        for (base in pipedInstances) {
            val json = httpGet("$base/streams/$videoId") ?: continue
            try {
                val root = JSONObject(json)
                val streams = root.optJSONArray("videoStreams") ?: continue
                var best: Pair<Int, String>? = null
                for (i in 0 until streams.length()) {
                    val s = streams.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    if (url.isBlank()) continue
                    val mime = s.optString("mimeType", s.optString("format", ""))
                    if (!mime.contains("mp4", ignoreCase = true) && !mime.contains("mpeg", ignoreCase = true)) continue
                    val q = s.optString("quality", "0p").replace(Regex("[^0-9]"), "")
                    val height = q.toIntOrNull() ?: 0
                    if (best == null || height > best!!.first) best = height to url
                }
                if (best != null) {
                    Log.d("ExtractorManager", "Piped $base -> ${best!!.second}")
                    return best!!.second
                }
            } catch (e: Exception) {
                Log.w("ExtractorManager", "Piped parse error $base", e)
            }
        }
        return null
    }

    private fun getStreamUrlInvidious(videoId: String): String? {
        for (base in invidiousInstances) {
            val json = httpGet("$base/api/v1/videos/$videoId") ?: continue
            try {
                val root = JSONObject(json)
                // Prefer muxed formatStreams
                val formatStreams = root.optJSONArray("formatStreams")
                var best: Pair<Int, String>? = null
                if (formatStreams != null) {
                    for (i in 0 until formatStreams.length()) {
                        val s = formatStreams.optJSONObject(i) ?: continue
                        val url = s.optString("url")
                        if (url.isBlank()) continue
                        val container = s.optString("container", s.optString("type", ""))
                        if (!container.contains("mp4", ignoreCase = true) && !container.contains("mpeg", ignoreCase = true)) continue
                        val q = s.optString("qualityLabel", "0p").replace(Regex("[^0-9]"), "")
                        val height = q.toIntOrNull() ?: 0
                        if (best == null || height > best!!.first) best = height to url
                    }
                }
                if (best == null) {
                    val adaptive = root.optJSONArray("adaptiveFormats")
                    if (adaptive != null) {
                        for (i in 0 until adaptive.length()) {
                            val s = adaptive.optJSONObject(i) ?: continue
                            val url = s.optString("url")
                            if (url.isBlank()) continue
                            val type = s.optString("type", "")
                            if (!type.contains("video/mp4", ignoreCase = true)) continue
                            val q = s.optString("qualityLabel", "0p").replace(Regex("[^0-9]"), "")
                            val height = q.toIntOrNull() ?: 0
                            if (best == null || height > best!!.first) best = height to url
                        }
                    }
                }
                if (best != null) {
                    Log.d("ExtractorManager", "Invidious $base -> ${best!!.second}")
                    return best!!.second
                }
            } catch (e: Exception) {
                Log.w("ExtractorManager", "Invidious parse error $base", e)
            }
        }
        return null
    }

    fun getStreamUrl(videoId: String): String? {
        // 1. Piped (reliable direct URLs)
        getStreamUrlPiped(videoId)?.let { return it }
        // 2. Invidious
        getStreamUrlInvidious(videoId)?.let { return it }
        // 3. InnerTube ANDROID/WEB (fallback)
        for (client in listOf("ANDROID", "WEB")) {
            val key = if (client == "ANDROID") ANDROID_API_KEY else WEB_API_KEY
            val body = JSONObject().apply {
                put("context", contextJson(client))
                put("videoId", videoId)
            }
            val json = httpPost("player", body, client, key)
            if (json == null) {
                Log.w("ExtractorManager", "InnerTube $client httpPost null")
                continue
            }
            try {
                val root = JSONObject(json)
                val status = root.optJSONObject("playabilityStatus")?.optString("status")
                val reason = root.optJSONObject("playabilityStatus")?.optString("reason")
                Log.d("ExtractorManager", "InnerTube $client playability=$status reason=$reason")
                val streaming = root.optJSONObject("streamingData")
                if (streaming == null) {
                    Log.w("ExtractorManager", "InnerTube $client no streamingData")
                    continue
                }
                Log.d("ExtractorManager", "InnerTube $client has streamingData (formats=${streaming.optJSONArray("formats")?.length()}, adaptive=${streaming.optJSONArray("adaptiveFormats")?.length()})")
                val formats = streaming.optJSONArray("formats")
                val adaptive = streaming.optJSONArray("adaptiveFormats")
                val url = pickBestUrl(formats) ?: pickBestUrl(adaptive)
                if (!url.isNullOrBlank()) {
                    Log.d("ExtractorManager", "InnerTube $client -> $url")
                    return url
                } else {
                    Log.w("ExtractorManager", "InnerTube $client no url (formats=${formats?.length()} adaptive=${adaptive?.length()})")
                }
            } catch (e: Exception) {
                Log.e("ExtractorManager", "parse error client=$client", e)
            }
        }
        return null
    }

    private fun pickBestUrl(arr: JSONArray?): String? {
        if (arr == null) return null
        var best: Pair<Int, String>? = null // height -> url
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (url.isBlank()) continue
            val mime = f.optString("mimeType")
            // Prefer mp4
            if (!mime.contains("mp4") && !mime.contains("webm")) continue
            val height = f.optInt("height", 0)
            if (best == null || height > best!!.first) {
                best = height to url
            }
        }
        return best?.second
    }

    private fun parseDuration(text: String): Int {
        if (text.isBlank()) return 0
        // "3:45" or "1:02:03" or "45" or "45 Sekunden"
        val cleaned = text.replace(Regex("[^0-9:]"), "").trim()
        if (cleaned.isEmpty()) return 0
        val parts = cleaned.split(":")
        return try {
            when (parts.size) {
                1 -> parts[0].toInt()
                2 -> parts[0].toInt() * 60 + parts[1].toInt()
                3 -> parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toInt()
                else -> 0
            }
        } catch (e: Exception) { 0 }
    }

    @Suppress("unused")
    private fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
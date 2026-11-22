package com.mp3roid.karaoke.extractor

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimaler HTTP-Downloader fuer den NewPipeExtractor.
 * NewPipeExtractor braucht genau das, was die YouTube-Player-API erwartet:
 * Desktop-User-Agent, Accept-Language und korrekte Header-Weitergabe.
 */
class SimpleDownloader : Downloader() {

    private val userAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    override fun execute(request: Request): Response {
        var conn: HttpURLConnection? = null
        try {
            val requestHeaders = request.headers()

            conn = (URL(request.url()).openConnection() as HttpURLConnection).apply {
                requestMethod = request.httpMethod()
                connectTimeout = 15000
                readTimeout = 25000
                instanceFollowRedirects = true

                var hasUserAgent = false
                for ((key, values) in requestHeaders) {
                    val value = values.firstOrNull() ?: continue
                    if (key.equals("User-Agent", ignoreCase = true)) {
                        setRequestProperty("User-Agent", value)
                        hasUserAgent = true
                    } else {
                        setRequestProperty(key, value)
                    }
                }
                if (!hasUserAgent) setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")

                val body = request.dataToSend()
                if (body != null) {
                    doOutput = true
                    if (requestHeaders.keys.none { it.equals("Content-Type", true) }) {
                        setRequestProperty("Content-Type", "application/json")
                    }
                }
            }

            request.dataToSend()?.let { body ->
                conn.outputStream.use { it.write(body) }
            }

            val code = conn.responseCode
            val bodyStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = bodyStream?.let { stream ->
                ByteArrayOutputStream().use { bos ->
                    stream.use { it.copyTo(bos) }
                    bos.toByteArray().toString(Charsets.UTF_8)
                }
            } ?: ""

            val responseHeaders = mutableMapOf<String, List<String>>()
            conn.headerFields.forEach { (k, v) ->
                if (k != null && v != null && v.isNotEmpty()) responseHeaders[k] = v.toList()
            }
            conn.getHeaderField("Location")?.let { responseHeaders["Location"] = listOf(it) }

            val finalUrl = conn.url.toString()
            val message = conn.responseMessage ?: ""

            return Response(code, message, responseHeaders, responseText, finalUrl)
        } finally {
            conn?.disconnect()
        }
    }
}
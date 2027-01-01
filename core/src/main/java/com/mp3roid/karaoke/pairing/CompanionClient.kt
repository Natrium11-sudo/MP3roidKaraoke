package com.mp3roid.karaoke.pairing

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mp3roid.karaoke.queue.QueueItem
import com.mp3roid.karaoke.queue.QueueSnapshot
import java.net.HttpURLConnection
import java.net.URL

/** Ergebnis eines Aufrufs an den TV-Dienst. */
data class CompanionResult(
    val ok: Boolean,
    val token: String? = null,
    val state: QueueSnapshot? = null,
    val error: String? = null
)

/** HTTP-Client der Handy-Begleitung fuer die Kopplung an den TV-Dienst. */
class CompanionClient {

    private val gson = Gson()

    fun pair(host: String, port: Int, code: String): CompanionResult =
        request(
            method = "POST",
            url = baseUrl(host, port) + PairingProtocol.PATH_PAIR,
            body = gson.toJson(mapOf("code" to code.trim())),
            token = null
        )

    fun state(host: String, port: Int, token: String): CompanionResult =
        request("GET", baseUrl(host, port) + PairingProtocol.PATH_STATE, null, token)

    fun enqueue(host: String, port: Int, token: String, item: QueueItem): CompanionResult =
        request(
            "POST",
            baseUrl(host, port) + PairingProtocol.PATH_ENQUEUE,
            gson.toJson(item),
            token
        )

    fun action(host: String, port: Int, token: String, action: String, index: Int = -1): CompanionResult =
        request(
            "POST",
            baseUrl(host, port) + PairingProtocol.PATH_ACTION,
            gson.toJson(mapOf("action" to action, "index" to index)),
            token
        )

    private fun baseUrl(host: String, port: Int): String =
        "http://${PairingProtocol.normalizeHost(host)}:$port"

    private fun request(method: String, url: String, body: String?, token: String?): CompanionResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 5000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty(PairingProtocol.TOKEN_HEADER, token)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            if (json == null) {
                CompanionResult(ok = false, error = "Ungueltige Antwort (HTTP $status)")
            } else {
                val ok = json.get("ok")?.asBoolean ?: false
                if (!ok) {
                    CompanionResult(ok = false, error = json.get("error")?.asString ?: "Fehler (HTTP $status)")
                } else {
                    val newToken = json.get("token")?.takeIf { !it.isJsonNull }?.asString
                    val state = json.get("state")?.takeIf { !it.isJsonNull }?.let {
                        runCatching { gson.fromJson(it, QueueSnapshot::class.java) }.getOrNull()
                    }
                    CompanionResult(ok = true, token = newToken, state = state)
                }
            }
        } catch (e: Exception) {
            CompanionResult(ok = false, error = "Keine Verbindung zum TV-Geraet")
        } finally {
            conn?.disconnect()
        }
    }
}

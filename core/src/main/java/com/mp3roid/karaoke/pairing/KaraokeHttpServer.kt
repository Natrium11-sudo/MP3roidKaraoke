package com.mp3roid.karaoke.pairing

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mp3roid.karaoke.queue.QueueItem
import com.mp3roid.karaoke.queue.QueueSnapshot
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/** Der TV-Dienst implementiert diese Schnittstelle fuer den HTTP-Server. */
interface TvQueueController {
    fun pairingCode(): String
    fun pair(code: String): String?
    fun isAuthorized(token: String?): Boolean
    fun state(): QueueSnapshot
    fun enqueue(item: QueueItem): QueueSnapshot
    fun action(action: String, index: Int): QueueSnapshot
}

/**
 * Kleiner HTTP-Server fuer die Kopplung der Handy-Begleitung an das TV-Geraet.
 * Reines JVM-Socket-API, damit er ohne Android getestet werden kann.
 */
class KaraokeHttpServer(
    port: Int,
    private val controller: TvQueueController
) {
    private val requestedPort = port
    private val gson = Gson()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val clients = CopyOnWriteArrayList<Thread>()

    @Volatile
    var isRunning: Boolean = false
        private set

    val boundPort: Int get() = serverSocket?.localPort ?: requestedPort

    fun start() {
        if (isRunning) return
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(requestedPort))
        serverSocket = socket
        isRunning = true
        acceptThread = Thread({
            while (isRunning && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    val worker = Thread({ handleClient(client) }, "KaraokeHttpClient")
                    worker.isDaemon = true
                    clients.add(worker)
                    worker.start()
                } catch (e: Exception) {
                    if (isRunning) continue
                }
            }
        }, "KaraokeHttpServer").also {
            it.isDaemon = true
            it.start()
        }
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 10000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(client.getOutputStream(), Charsets.UTF_8))

            val requestLine = reader.readLine()
            if (requestLine.isNullOrBlank()) return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeResponse(writer, 400, errorJson("Ungueltige Anfrage"))
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = parseQuery(target.substringAfter('?', ""))
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            val body = if (contentLength > 0) {
                val chars = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(chars, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }
                String(chars, 0, read)
            } else ""

            val token = query["token"] ?: headers[PairingProtocol.TOKEN_HEADER.lowercase()]

            val (status, json) = route(method, path, token, body)
            writeResponse(writer, status, json)
        } catch (_: Exception) {
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun route(method: String, path: String, token: String?, body: String): Pair<Int, String> {
        return when (path) {
            PairingProtocol.PATH_INFO -> 200 to gson.toJson(mapOf(
                "ok" to true,
                "app" to PairingProtocol.APP_ID,
                "port" to boundPort
            ))
            PairingProtocol.PATH_PAIR -> {
                if (method != "POST") return 405 to errorJson("Methode nicht erlaubt")
                val code = runCatching {
                    JsonParser.parseString(body).asJsonObject.get("code")?.asString ?: ""
                }.getOrDefault("")
                val issued = controller.pair(code)
                if (issued == null) {
                    403 to errorJson("Falscher Kopplungscode")
                } else {
                    200 to gson.toJson(mapOf("ok" to true, "token" to issued))
                }
            }
            PairingProtocol.PATH_STATE -> {
                if (!controller.isAuthorized(token)) return 401 to errorJson("Nicht gekoppelt")
                200 to stateJson(controller.state())
            }
            PairingProtocol.PATH_ENQUEUE -> {
                if (method != "POST") return 405 to errorJson("Methode nicht erlaubt")
                if (!controller.isAuthorized(token)) return 401 to errorJson("Nicht gekoppelt")
                val item = runCatching { gson.fromJson(body, QueueItem::class.java) }.getOrNull()
                    ?: return 400 to errorJson("Ungueltiger Song")
                if (item.videoId.isBlank()) return 400 to errorJson("videoId fehlt")
                200 to stateJson(controller.enqueue(item))
            }
            PairingProtocol.PATH_ACTION -> {
                if (method != "POST") return 405 to errorJson("Methode nicht erlaubt")
                if (!controller.isAuthorized(token)) return 401 to errorJson("Nicht gekoppelt")
                val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: JsonObject()
                val action = obj.get("action")?.takeIf { !it.isJsonNull }?.asString ?: ""
                val index = runCatching { obj.get("index")?.asInt ?: -1 }.getOrDefault(-1)
                val allowed = setOf(
                    PairingProtocol.ACTION_PLAY_PAUSE,
                    PairingProtocol.ACTION_PLAY,
                    PairingProtocol.ACTION_NEXT,
                    PairingProtocol.ACTION_PREVIOUS,
                    PairingProtocol.ACTION_REMOVE,
                    PairingProtocol.ACTION_PLAY_INDEX,
                    PairingProtocol.ACTION_CLEAR
                )
                if (action !in allowed) return 400 to errorJson("Unbekannte Aktion")
                200 to stateJson(controller.action(action, index))
            }
            else -> 404 to errorJson("Nicht gefunden")
        }
    }

    private fun stateJson(state: QueueSnapshot): String =
        gson.toJson(mapOf("ok" to true, "state" to state))

    private fun errorJson(message: String): String =
        gson.toJson(mapOf("ok" to false, "error" to message))

    private fun writeResponse(writer: BufferedWriter, status: Int, json: String) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Error"
        }
        val bytes = json.toByteArray(Charsets.UTF_8)
        writer.write("HTTP/1.1 $status $reason\r\n")
        writer.write("Content-Type: application/json; charset=utf-8\r\n")
        writer.write("Content-Length: ${bytes.size}\r\n")
        writer.write("Connection: close\r\n")
        writer.write("\r\n")
        writer.write(json)
        writer.flush()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (part in query.split('&')) {
            val idx = part.indexOf('=')
            val key = if (idx >= 0) part.substring(0, idx) else part
            val value = if (idx >= 0) part.substring(idx + 1) else ""
            result[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
        }
        return result
    }
}

package com.mp3roid.karaoke.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.mp3roid.karaoke.pairing.KaraokeHttpServer
import com.mp3roid.karaoke.pairing.PairingProtocol
import com.mp3roid.karaoke.pairing.TvQueueController
import com.mp3roid.karaoke.queue.QueueItem
import com.mp3roid.karaoke.queue.QueueSnapshot
import com.mp3roid.karaoke.queue.QueueState
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArrayList

/** Befehle des TV-Dienstes an den laufenden Vollbild-Player. */
interface PlayerCommandListener {
    fun onPlayPause()
    fun onPlay()
    fun onLoadItem(item: QueueItem?)
}

/**
 * Haelt die Warteschlange und den Kopplungs-Server der TV-App.
 * Die Begleitung spricht per HTTP mit diesem Dienst.
 */
class TvQueueService : Service(), TvQueueController {

    inner class LocalBinder : Binder() {
        fun getService(): TvQueueService = this@TvQueueService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = QueueState()
    private val tokens = mutableSetOf<String>()
    private val stateListeners = CopyOnWriteArrayList<(QueueSnapshot) -> Unit>()

    private var pairingCode: String = PairingProtocol.generateCode()
    private var server: KaraokeHttpServer? = null
    private var playerListener: PlayerCommandListener? = null
    private var playerActive = false
    private var paused = false

    var serverPort: Int = PairingProtocol.DEFAULT_PORT
        private set

    var serverError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForegroundCompat()
        startServer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun startServer() {
        for (port in PairingProtocol.DEFAULT_PORT until PairingProtocol.DEFAULT_PORT + 10) {
            try {
                val candidate = KaraokeHttpServer(port, this)
                candidate.start()
                server = candidate
                serverPort = candidate.boundPort
                serverError = null
                return
            } catch (e: Exception) {
                serverError = e.message
            }
        }
    }

    override fun pairingCode(): String = pairingCode

    override fun pair(code: String): String? {
        if (!PairingProtocol.codeMatches(code, pairingCode)) return null
        val token = PairingProtocol.generateToken()
        synchronized(tokens) { tokens.add(token) }
        return token
    }

    override fun isAuthorized(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return synchronized(tokens) { tokens.contains(token) }
    }

    override fun state(): QueueSnapshot =
        queue.snapshot(isPlaying = playerActive && !paused, paused = paused)

    override fun enqueue(item: QueueItem): QueueSnapshot {
        val wasEmpty = queue.current == null
        queue.enqueue(item)
        val snapshot = state()
        postState(snapshot)
        if (wasEmpty && playerActive) {
            mainHandler.post { playerListener?.onLoadItem(queue.current) }
        }
        return snapshot
    }

    override fun action(action: String, index: Int): QueueSnapshot {
        when (action) {
            PairingProtocol.ACTION_PLAY_PAUSE -> {
                paused = if (playerActive) !paused else false
                mainHandler.post { playerListener?.onPlayPause() }
            }
            PairingProtocol.ACTION_PLAY -> {
                paused = false
                mainHandler.post { playerListener?.onPlay() }
            }
            PairingProtocol.ACTION_NEXT -> {
                if (queue.next()) {
                    paused = false
                    mainHandler.post { playerListener?.onLoadItem(queue.current) }
                }
            }
            PairingProtocol.ACTION_PREVIOUS -> {
                if (queue.previous()) {
                    paused = false
                    mainHandler.post { playerListener?.onLoadItem(queue.current) }
                }
            }
            PairingProtocol.ACTION_REMOVE -> {
                if (queue.removeAt(index)) {
                    if (playerActive) {
                        paused = false
                        mainHandler.post { playerListener?.onLoadItem(queue.current) }
                    }
                }
            }
            PairingProtocol.ACTION_PLAY_INDEX -> {
                if (queue.play(index)) {
                    paused = false
                    mainHandler.post { playerListener?.onLoadItem(queue.current) }
                }
            }
            PairingProtocol.ACTION_CLEAR -> {
                queue.clear()
                paused = false
                mainHandler.post { playerListener?.onLoadItem(null) }
            }
        }
        val snapshot = state()
        postState(snapshot)
        return snapshot
    }

    fun attachPlayer(listener: PlayerCommandListener) {
        playerListener = listener
        playerActive = true
        postState(state())
    }

    fun detachPlayer(listener: PlayerCommandListener) {
        if (playerListener === listener) playerListener = null
        playerActive = false
        paused = false
        postState(state())
    }

    fun updatePlaybackPaused(isPaused: Boolean) {
        paused = isPaused
        postState(state())
    }

    fun addStateListener(listener: (QueueSnapshot) -> Unit) {
        stateListeners.add(listener)
    }

    fun removeStateListener(listener: (QueueSnapshot) -> Unit) {
        stateListeners.remove(listener)
    }

    private fun postState(snapshot: QueueSnapshot) {
        mainHandler.post {
            for (listener in stateListeners) listener(snapshot)
        }
    }

    fun localIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            var fallback: String? = null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (address in iface.inetAddresses) {
                    if (address is Inet4Address && !address.isLoopbackAddress) {
                        if (address.isSiteLocalAddress) return address.hostAddress ?: "127.0.0.1"
                        if (fallback == null) fallback = address.hostAddress
                    }
                }
            }
            if (fallback != null) return fallback
        } catch (_: Exception) {
        }
        try {
            val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val ip = wifi?.connectionInfo?.ipAddress
            if (ip != null && ip != 0) {
                return String.format(
                    "%d.%d.%d.%d",
                    ip and 0xff, (ip shr 8) and 0xff, (ip shr 16) and 0xff, (ip shr 24) and 0xff
                )
            }
        } catch (_: Exception) {
        }
        return "127.0.0.1"
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Karaoke TV",
                NotificationManager.IMPORTANCE_LOW
            )
            manager?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat() {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("mp3roid Karaoke TV")
            .setContentText("Warteschlange und Kopplung aktiv")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "karaoke_tv_service"
        private const val NOTIFICATION_ID = 4101
    }
}

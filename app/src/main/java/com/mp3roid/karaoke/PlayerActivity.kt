package com.mp3roid.karaoke

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.services.youtube.YoutubeService
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.VideoStream

class PlayerActivity : Activity() {

    /** View-Sichtbarkeit als boolescher Wert. */
    private fun View.isShown(): Boolean = visibility == View.VISIBLE

    companion object {
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_TITLE = "title"
    }

    private lateinit var surfaceView: android.view.SurfaceView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorText: TextView
    private lateinit var backButton: ImageButton
    private lateinit var rotateButton: ImageButton
    private lateinit var playPauseButton: ImageButton
    private lateinit var rewindButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var controlsBar: View

    /** Sprungweite beim Vor-/Rueckspulen in Millisekunden. */
    private val seekStepMs = 10_000L

    /** Blendet die Steuerleiste nach dieser Zeit selbst aus. */
    private val controlsTimeoutMs = 3_500L
    private val hideControlsRunnable = Runnable { hideControls() }
    private val showControlsRunnable = Runnable { showControls() }

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** true = Hochformat, false = Querformat. */
    private var portrait = false

    /** Originalformat des Videos, fuer die korrekte Skalierung. */
    private var videoWidth = 0
    private var videoHeight = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)

        surfaceView = findViewById(R.id.surfaceView)
        progressBar = findViewById(R.id.progressBar)
        errorText = findViewById(R.id.errorText)
        backButton = findViewById(R.id.backButton)
        rotateButton = findViewById(R.id.rotateButton)
        playPauseButton = findViewById(R.id.playPauseButton)
        rewindButton = findViewById(R.id.rewindButton)
        forwardButton = findViewById(R.id.forwardButton)
        controlsBar = findViewById(R.id.controlsBar)

        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID) ?: run { finish(); return }
        backButton.setOnClickListener { finish() }
        rotateButton.setOnClickListener { toggleOrientation() }

        // --- Player-Steuerung ---
        playPauseButton.setOnClickListener { togglePlayPause() }
        rewindButton.setOnClickListener { seekBy(-seekStepMs) }
        forwardButton.setOnClickListener { seekBy(seekStepMs) }

        // Tippen auf das Video blendet die Steuerleiste ein bzw. aus.
        surfaceView.setOnClickListener { if (controlsBar.isShown) hideControls() else showControls() }

        showControls()

        surfaceView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                player?.setVideoSurfaceHolder(holder)
                computeSurfaceSize()
            }
            override fun surfaceChanged(
                holder: android.view.SurfaceHolder, f: Int, w: Int, h: Int
            ) {}
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                player?.setVideoSurfaceHolder(null)
            }
        })

        enterImmersiveMode()
        scope.launch { playVideo(videoId) }
    }

    /**
     * Passt die Surflaeche exakt an das Seitenverhaeltnis des Originalvideos an.
     *
     * Die Surface erhaelt genau die Groesse, bei der das Video vollstaendig
     * in die verfuegbare Flaeche passt ("fit"). Der Compositor skaliert den
     * Puffer anschliessend mittig in die View-Flaeche - das Bild wird daher
     * weder gestreckt noch abgeschnitten.
     */
    private fun computeSurfaceSize() {
        val viewW = surfaceView.width
        val viewH = surfaceView.height
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) return

        val scale = minOf(
            viewW.toFloat() / videoWidth.toFloat(),
            viewH.toFloat() / videoHeight.toFloat()
        )
        val w = (videoWidth * scale).toInt().coerceAtLeast(1)
        val h = (videoHeight * scale).toInt().coerceAtLeast(1)

        @Suppress("DEPRECATION")
        surfaceView.holder.setFixedSize(w, h)
        Log.d("PlayerActivity", "Videoformat ${videoWidth}x$videoHeight -> Surface ${w}x$h")
    }

    // ------------------------------------------------------------ Steuerung

/** Pausiert bzw. setzt die Wiedergabe fort. */
    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) {
            exo.pause()
            Log.d("PlayerActivity", "Pausiert")
        } else {
            exo.play()
            Log.d("PlayerActivity", "Weiter")
        }
        updatePlayPauseIcon()
        showControls()
    }

    /** Springt um [deltaMs] Millisekunden vor (positiv) oder zurueck (negativ). */
    private fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val duration = exo.duration
        val current = exo.currentPosition
        if (duration <= 0L) return

        val target = (current + deltaMs).coerceIn(0L, duration)
        exo.seekTo(target)
        Log.d("PlayerActivity", "Sprung: ${current / 1000}s -> ${target / 1000}s")
        showControls()
    }

    /** Zeigt die Steuerleiste und blendet sie nach kurzer Zeit wieder aus. */
    private fun showControls() {
        controlsBar.removeCallbacks(hideControlsRunnable)
        controlsBar.visibility = View.VISIBLE
        controlsBar.alpha = 1f
        controlsBar.postDelayed(hideControlsRunnable, controlsTimeoutMs)
    }

    private fun hideControls() {
        controlsBar.animate().alpha(0f).setDuration(300).withEndAction {
            controlsBar.visibility = View.GONE
        }.start()
    }

    /** Passt das Symbol an den aktuellen Wiedergabezustand an. */
    private fun updatePlayPauseIcon() {
        val playing = player?.isPlaying == true
        playPauseButton.setImageResource(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play
        )
        playPauseButton.contentDescription =
            getString(if (playing) R.string.pause else R.string.play)
    }

    /** Wechselt zwischen Hoch- und Querformat. */
    private fun toggleOrientation() {
        portrait = !portrait
        requestedOrientation =
            if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        Log.d("PlayerActivity", "Ausrichtung: ${if (portrait) "Hochformat" else "Querformat"}")
        // Nach dem Umbau die Surface neu berechnen.
        surfaceView.postDelayed({ computeSurfaceSize() }, 400)
    }

    private suspend fun playVideo(videoId: String) {
        progressBar.visibility = View.VISIBLE
        errorText.visibility = View.GONE

        val streamUrl = withContext(Dispatchers.IO) { extractStreamUrl(videoId) }

        if (streamUrl.isNullOrBlank()) {
            withContext(Dispatchers.Main) {
                progressBar.visibility = View.GONE
                errorText.text = getString(R.string.error_network)
                errorText.visibility = View.VISIBLE
            }
            return
        }

        Log.d("PlayerActivity", "Starte nativen Stream")
        withContext(Dispatchers.Main) { setupPlayer(streamUrl) }
    }

    /**
     * Holt die direkte Video-URL aus der YouTube-Player-API.
     * NewPipeExtractor entschluesselt dabei automatisch Signatur und Token,
     * deshalb liefert das eine echte, direkt abspielbare URL.
     */
    private fun extractStreamUrl(videoId: String): String? {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var extractor: StreamExtractor? = null
        try {
            val service = YoutubeService(0)
            extractor = service.getStreamExtractor(service.getStreamLHFactory().fromUrl(watchUrl))
            extractor.fetchPage()

            // Progressive Streams enthalten Ton und Bild in einer Datei.
            val streams: List<VideoStream> = extractor.videoStreams
            Log.d("PlayerActivity", "Gefundene Video-Streams: ${streams.size}")

            val usable = streams.filter { !it.url.isNullOrBlank() }
            // Nicht-video-only bevorzugen (hat Ton), dann hoechste Aufloesung.
            val best = usable
                .filter { !it.isVideoOnly }
                .maxByOrNull { it.getHeight() }
                ?: usable.maxByOrNull { it.getHeight() }

            Log.d("PlayerActivity", "Gewaehlt: ${best?.getResolution()} ${best?.getCodec()}")
            if (best?.url != null) return best.url

            // YouTube liefert oft keine progressiven Streams mehr, sondern
            // nur adaptive Formate (HLS/DASH). HLS kann ExoPlayer direkt
            // abspielen und enthaelt Ton und Bild.
            val hls = extractor.hlsUrl
            if (!hls.isNullOrBlank()) return hls

            val dash = extractor.dashMpdUrl
            return dash
        } catch (e: Exception) {
            Log.e("PlayerActivity", "Stream-Extraktion fehlgeschlagen", e)
            return null
        }
    }

    private fun setupPlayer(url: String) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            )
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.youtube.com/"))

        player?.release()
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .also { exo ->
                surfaceView.visibility = View.VISIBLE
                exo.setVideoSurfaceHolder(surfaceView.holder)
                exo.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                exo.prepare()
                exo.playWhenReady = true
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) {
                            progressBar.visibility = View.GONE
                            Log.d("PlayerActivity", "Wiedergabe laeuft (READY)")
                        }
                        updatePlayPauseIcon()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updatePlayPauseIcon()
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        Log.e("PlayerActivity", "ExoPlayer-Fehler", error)
                        progressBar.visibility = View.GONE
                        errorText.text = getString(R.string.error_network)
                        errorText.visibility = View.VISIBLE
                    }

                    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                        videoWidth = videoSize.width
                        videoHeight = videoSize.height
                        Log.d("PlayerActivity",
                            "Videoformat: ${videoWidth}x$videoHeight")
                        computeSurfaceSize()
                        updatePlayPauseIcon()
                    }
                })
            }
    }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Nach dem Drehen des Geraets die Surface neu berechnen.
        surfaceView.postDelayed({ computeSurfaceSize() }, 400)
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        controlsBar.removeCallbacks(hideControlsRunnable)
        player?.release()
        player = null
    }

    override fun onBackPressed() {
        finish()
    }
}

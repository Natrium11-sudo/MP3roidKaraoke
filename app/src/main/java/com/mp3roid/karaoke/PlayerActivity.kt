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
import androidx.media3.exoplayer.ExoPlayer
import com.mp3roid.karaoke.playback.KaraokePlayerFactory
import com.mp3roid.karaoke.playback.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    private fun updatePlayPauseIcon() {
        val playing = player?.isPlaying == true
        playPauseButton.setImageResource(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play
        )
        playPauseButton.contentDescription =
            getString(if (playing) R.string.pause else R.string.play)
    }

    private fun toggleOrientation() {
        portrait = !portrait
        requestedOrientation =
            if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        Log.d("PlayerActivity", "Ausrichtung: ${if (portrait) "Hochformat" else "Querformat"}")
        surfaceView.postDelayed({ computeSurfaceSize() }, 400)
    }

    private suspend fun playVideo(videoId: String) {
        progressBar.visibility = View.VISIBLE
        errorText.visibility = View.GONE

        val streamUrl = withContext(Dispatchers.IO) {
            StreamResolver.extractStreamUrl(videoId) { message -> Log.d("PlayerActivity", message) }
        }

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

    private fun setupPlayer(url: String) {
        player?.release()
        player = KaraokePlayerFactory.create(this)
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

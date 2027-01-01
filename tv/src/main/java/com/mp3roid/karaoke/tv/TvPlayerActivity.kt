package com.mp3roid.karaoke.tv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.mp3roid.karaoke.pairing.PairingProtocol
import com.mp3roid.karaoke.playback.KaraokePlayerFactory
import com.mp3roid.karaoke.playback.StreamResolver
import com.mp3roid.karaoke.queue.QueueItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Vollbild-Player der TV-App. Steuerung per Fernbedienung:
 * OK = Pause/Play, Links/Rechts = 10 s spulen, Zurueck = beenden.
 */
class TvPlayerActivity : Activity(), PlayerCommandListener {

    companion object {
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_TITLE = "title"
        private const val SEEK_STEP_MS = 10_000L
        private const val CONTROLS_TIMEOUT_MS = 4_000L
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorText: TextView
    private lateinit var titleText: TextView
    private lateinit var controlsBar: View
    private lateinit var playPauseButton: Button

    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loadJob: Job? = null
    private var currentVideoId: String? = null
    private var videoWidth = 0
    private var videoHeight = 0

    private var service: TvQueueService? = null
    private var bound = false

    private val hideControlsRunnable = Runnable { hideControls() }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as? TvQueueService.LocalBinder)?.getService() ?: return
            service = svc
            bound = true
            svc.attachPlayer(this@TvPlayerActivity)
            if (currentVideoId == null) {
                val current = svc.state().current
                if (current != null) playVideo(current.videoId, current.title)
                else finish()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tv_player)

        surfaceView = findViewById(R.id.surfaceView)
        progressBar = findViewById(R.id.progressBar)
        errorText = findViewById(R.id.errorText)
        titleText = findViewById(R.id.titleText)
        controlsBar = findViewById(R.id.controlsBar)
        playPauseButton = findViewById(R.id.playPauseButton)

        findViewById<Button>(R.id.prevButton).setOnClickListener {
            service?.action(PairingProtocol.ACTION_PREVIOUS, -1)
            showControls()
        }
        findViewById<Button>(R.id.nextButton).setOnClickListener {
            service?.action(PairingProtocol.ACTION_NEXT, -1)
            showControls()
        }
        findViewById<Button>(R.id.rewindButton).setOnClickListener {
            seekBy(-SEEK_STEP_MS)
            showControls()
        }
        findViewById<Button>(R.id.forwardButton).setOnClickListener {
            seekBy(SEEK_STEP_MS)
            showControls()
        }
        playPauseButton.setOnClickListener {
            togglePlayPause()
            showControls()
        }
        surfaceView.setOnClickListener { showControls() }

        surfaceView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                player?.setVideoSurfaceHolder(holder)
                computeSurfaceSize()
            }
            override fun surfaceChanged(holder: android.view.SurfaceHolder, f: Int, w: Int, h: Int) {}
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                player?.setVideoSurfaceHolder(null)
            }
        })

        enterImmersiveMode()
        showControls()

        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        if (videoId != null) playVideo(videoId, title)
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, TvQueueService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        super.onStop()
        if (bound) {
            service?.detachPlayer(this)
            unbindService(connection)
            bound = false
            service = null
        }
    }

    override fun onPlayPause() {
        togglePlayPause()
    }

    override fun onPlay() {
        player?.play()
        updatePlayPauseLabel()
        service?.updatePlaybackPaused(false)
    }

    override fun onLoadItem(item: QueueItem?) {
        if (item == null || item.videoId.isBlank()) {
            finish()
            return
        }
        playVideo(item.videoId, item.title)
    }

    private fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) exo.pause() else exo.play()
        updatePlayPauseLabel()
        service?.updatePlaybackPaused(exo.playWhenReady == false)
    }

    private fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        val duration = exo.duration
        if (duration <= 0L) return
        val target = (exo.currentPosition + deltaMs).coerceIn(0L, duration)
        exo.seekTo(target)
    }

    private fun updatePlayPauseLabel() {
        val playing = player?.isPlaying == true
        playPauseButton.text = getString(if (playing) R.string.pause else R.string.play)
    }

    private fun playVideo(videoId: String, title: String) {
        if (videoId.isBlank()) return
        if (videoId == currentVideoId && player != null) return
        currentVideoId = videoId
        titleText.text = title
        progressBar.visibility = View.VISIBLE
        errorText.visibility = View.GONE

        loadJob?.cancel()
        player?.release()
        player = null

        loadJob = scope.launch {
            val streamUrl = withContext(Dispatchers.IO) {
                StreamResolver.extractStreamUrl(videoId) { message -> Log.d("TvPlayerActivity", message) }
            }
            if (currentVideoId != videoId) return@launch
            if (streamUrl.isNullOrBlank()) {
                progressBar.visibility = View.GONE
                errorText.text = getString(R.string.error_network)
                errorText.visibility = View.VISIBLE
                return@launch
            }
            setupPlayer(streamUrl, videoId)
        }
    }

    private fun setupPlayer(url: String, videoId: String) {
        progressBar.visibility = View.VISIBLE
        errorText.visibility = View.GONE
        val exo = KaraokePlayerFactory.create(this)
        player = exo
        surfaceView.visibility = View.VISIBLE
        exo.setVideoSurfaceHolder(surfaceView.holder)
        exo.setMediaItem(MediaItem.fromUri(Uri.parse(url)))
        exo.prepare()
        exo.playWhenReady = true
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    progressBar.visibility = View.GONE
                    service?.updatePlaybackPaused(false)
                }
                if (state == Player.STATE_ENDED && currentVideoId == videoId) {
                    onTrackEnded()
                }
                updatePlayPauseLabel()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseLabel()
                if (isPlaying) showControls()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("TvPlayerActivity", "ExoPlayer-Fehler", error)
                progressBar.visibility = View.GONE
                errorText.text = getString(R.string.error_network)
                errorText.visibility = View.VISIBLE
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoWidth = videoSize.width
                videoHeight = videoSize.height
                computeSurfaceSize()
            }
        })
    }

    private fun onTrackEnded() {
        val svc = service
        if (svc == null) {
            finish()
            return
        }
        val snapshot = svc.state()
        if (snapshot.currentIndex >= 0 && snapshot.currentIndex + 1 < snapshot.items.size) {
            svc.action(PairingProtocol.ACTION_NEXT, -1)
        } else {
            finish()
        }
    }

    private fun computeSurfaceSize() {
        val viewW = surfaceView.width
        val viewH = surfaceView.height
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val scale = minOf(viewW.toFloat() / videoWidth, viewH.toFloat() / videoHeight)
        val w = (videoWidth * scale).toInt().coerceAtLeast(1)
        val h = (videoHeight * scale).toInt().coerceAtLeast(1)
        @Suppress("DEPRECATION")
        surfaceView.holder.setFixedSize(w, h)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_SPACE,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    togglePlayPause()
                    showControls()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekBy(-SEEK_STEP_MS)
                    showControls()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekBy(SEEK_STEP_MS)
                    showControls()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    service?.action(PairingProtocol.ACTION_NEXT, -1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    service?.action(PairingProtocol.ACTION_PREVIOUS, -1)
                    return true
                }
            }
            showControls()
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showControls() {
        controlsBar.removeCallbacks(hideControlsRunnable)
        controlsBar.visibility = View.VISIBLE
        controlsBar.alpha = 1f
        controlsBar.postDelayed(hideControlsRunnable, CONTROLS_TIMEOUT_MS)
    }

    private fun hideControls() {
        controlsBar.animate().alpha(0f).setDuration(300).withEndAction {
            controlsBar.visibility = View.GONE
        }.start()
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
        service?.updatePlaybackPaused(true)
    }

    override fun onDestroy() {
        super.onDestroy()
        loadJob?.cancel()
        scope.cancel()
        controlsBar.removeCallbacks(hideControlsRunnable)
        player?.release()
        player = null
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finish()
    }
}

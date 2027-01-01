package com.mp3roid.karaoke.playback

import android.content.Context
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Baut den ExoPlayer mit denselben HTTP-Einstellungen wie bisher in der
 * Handy-App (Browser-User-Agent, YouTube-Referer).
 */
object KaraokePlayerFactory {

    fun create(context: Context): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            )
            .setDefaultRequestProperties(mapOf("Referer" to "https://www.youtube.com/"))

        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
    }
}

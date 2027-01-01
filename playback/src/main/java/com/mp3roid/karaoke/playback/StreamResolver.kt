package com.mp3roid.karaoke.playback

import org.schabi.newpipe.extractor.services.youtube.YoutubeService
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * Holt die direkte Video-URL aus der YouTube-Player-API (gemeinsam fuer
 * Handy-App und TV-App). NewPipeExtractor entschluesselt Signatur und Token.
 * Die Logik entspricht der bisherigen Handy-App unveraendert.
 */
object StreamResolver {

    fun extractStreamUrl(videoId: String, onLog: (String) -> Unit = {}): String? {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var extractor: StreamExtractor? = null
        try {
            val service = YoutubeService(0)
            extractor = service.getStreamExtractor(service.getStreamLHFactory().fromUrl(watchUrl))
            extractor.fetchPage()

            val streams: List<VideoStream> = extractor.videoStreams
            onLog("Gefundene Video-Streams: ${streams.size}")

            val usable = streams.filter { !it.url.isNullOrBlank() }
            val best = usable
                .filter { !it.isVideoOnly }
                .maxByOrNull { it.getHeight() }
                ?: usable.maxByOrNull { it.getHeight() }

            onLog("Gewaehlt: ${best?.getResolution()} ${best?.getCodec()}")
            if (best?.url != null) return best.url

            val hls = extractor.hlsUrl
            if (!hls.isNullOrBlank()) return hls

            val dash = extractor.dashMpdUrl
            return dash
        } catch (e: Exception) {
            onLog("Stream-Extraktion fehlgeschlagen: ${e.message}")
            return null
        }
    }
}

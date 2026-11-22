package com.mp3roid.karaoke

import android.app.Application
import com.mp3roid.karaoke.config.ConfigFetcher
import com.mp3roid.karaoke.extractor.SimpleDownloader
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class KaraokeApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // NewPipeExtractor initialisieren: der Downloader liefert die Rohdaten
        // der YouTube-Player-API, aus denen die direkten Stream-URLs entstehen.
        NewPipe.init(
            SimpleDownloader(),
            Localization("de", "DE"),
            ContentCountry("DE")
        )

        // Dynamische Stream-Provider-Konfiguration im Hintergrund nachladen.
        ConfigFetcher.fetchAndUpdate(this)
    }
}
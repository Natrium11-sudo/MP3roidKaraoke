package com.mp3roid.karaoke.tv

import android.app.Application
import com.mp3roid.karaoke.config.ConfigFetcher
import com.mp3roid.karaoke.extractor.SimpleDownloader
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class TvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NewPipe.init(
            SimpleDownloader(),
            Localization("de", "DE"),
            ContentCountry("DE")
        )
        ConfigFetcher.fetchAndUpdate(this)
    }
}

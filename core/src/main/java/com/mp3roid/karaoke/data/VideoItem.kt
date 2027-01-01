package com.mp3roid.karaoke.data

data class VideoItem(
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val durationSeconds: Int
) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$videoId"

    val embedUrl: String
        get() = "https://www.youtube.com/embed/$videoId?controls=1&modestbranding=1&rel=0&autoplay=1"
}

package com.mp3roid.karaoke.queue

import com.mp3roid.karaoke.data.VideoItem

/** Ein Eintrag in der Warteschlange des TV-Dienstes. */
data class QueueItem(
    val videoId: String = "",
    val title: String = "",
    val channel: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0
)

/** Stand der Warteschlange, wie ihn die Begleitung vom TV abfragt. */
data class QueueSnapshot(
    val items: List<QueueItem> = emptyList(),
    val currentIndex: Int = -1,
    val current: QueueItem? = null,
    val isPlaying: Boolean = false,
    val paused: Boolean = false
)

fun VideoItem.toQueueItem(): QueueItem = QueueItem(
    videoId = videoId,
    title = title,
    channel = channel,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds
)

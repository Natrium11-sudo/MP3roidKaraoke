package com.mp3roid.karaoke.data

object Whitelist {
    // Known safe karaoke channels. Only videos from these channels are allowed.
    val channels: List<String> = listOf(
        "sing king",
        "karafun",
        "kidz bop",
        "karaoke version",
        "stingray karaoke",
        "party tyme karaoke",
        "lucky voice",
        "the karaoke channel",
        "karaoke playlists",
        "smule",
        "yokee",
        "red karaoke",
        "karaoke cloud",
        "singa",
        "karaoke tube",
        "hd karaoke",
        "karaoke on demand",
        "sing king karaoke",
        "karafun bar",
        "karaoke music"
    )

    fun isAllowed(channel: String): Boolean {
        val c = channel.lowercase().trim()
        return channels.any { c.contains(it) }
    }
}

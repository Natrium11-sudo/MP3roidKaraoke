package com.mp3roid.karaoke.pairing

import java.security.SecureRandom

/** Konstanten und Hilfsfunktionen fuer die Kopplung per IP/Port und Code. */
object PairingProtocol {
    const val DEFAULT_PORT = 8787
    const val APP_ID = "mp3roid-karaoke-tv"

    const val PATH_INFO = "/info"
    const val PATH_PAIR = "/pair"
    const val PATH_STATE = "/state"
    const val PATH_ENQUEUE = "/enqueue"
    const val PATH_ACTION = "/action"

    const val TOKEN_HEADER = "X-Pair-Token"

    const val ACTION_PLAY_PAUSE = "playpause"
    const val ACTION_PLAY = "play"
    const val ACTION_NEXT = "next"
    const val ACTION_PREVIOUS = "previous"
    const val ACTION_REMOVE = "remove"
    const val ACTION_PLAY_INDEX = "playIndex"
    const val ACTION_CLEAR = "clear"

    private val random = SecureRandom()

    fun generateCode(): String = (100000 + random.nextInt(900000)).toString()

    fun generateToken(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun codeMatches(input: String, expected: String): Boolean {
        val a = input.trim()
        val b = expected.trim()
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    fun normalizeHost(host: String): String =
        host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .trimEnd('/')
}

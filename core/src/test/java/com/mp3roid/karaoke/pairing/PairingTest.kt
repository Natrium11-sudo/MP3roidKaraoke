package com.mp3roid.karaoke.pairing

import com.mp3roid.karaoke.queue.QueueItem
import com.mp3roid.karaoke.queue.QueueSnapshot
import com.mp3roid.karaoke.queue.QueueState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {

    @Test
    fun generatedCodeIsSixDigits() {
        repeat(50) {
            val code = PairingProtocol.generateCode()
            assertTrue(code.length == 6)
            assertTrue(code.all { it.isDigit() })
        }
    }

    @Test
    fun codeComparisonTrimsWhitespace() {
        assertTrue(PairingProtocol.codeMatches(" 123456 ", "123456"))
        assertFalse(PairingProtocol.codeMatches("123457", "123456"))
        assertFalse(PairingProtocol.codeMatches("12345", "123456"))
    }

    @Test
    fun hostIsNormalized() {
        assertEquals("192.168.1.20", PairingProtocol.normalizeHost(" http://192.168.1.20/ "))
        assertEquals("tv.local", PairingProtocol.normalizeHost("tv.local"))
    }

    @Test
    fun httpServerHandlesPairingAndQueue() {
        val code = "246810"
        val token = PairingProtocol.generateToken()
        var currentToken: String? = null
        val queue = QueueState()
        val controller = object : TvQueueController {
            override fun pairingCode(): String = code
            override fun pair(input: String): String? {
                if (!PairingProtocol.codeMatches(input, code)) return null
                currentToken = token
                return token
            }
            override fun isAuthorized(t: String?): Boolean = t != null && t == currentToken
            override fun state(): QueueSnapshot = queue.snapshot()
            override fun enqueue(item: QueueItem): QueueSnapshot {
                queue.enqueue(item)
                return queue.snapshot()
            }
            override fun action(action: String, index: Int): QueueSnapshot {
                when (action) {
                    PairingProtocol.ACTION_NEXT -> queue.next()
                    PairingProtocol.ACTION_PREVIOUS -> queue.previous()
                    PairingProtocol.ACTION_REMOVE -> queue.removeAt(index)
                    PairingProtocol.ACTION_CLEAR -> queue.clear()
                    PairingProtocol.ACTION_PLAY_INDEX -> queue.play(index)
                }
                return queue.snapshot()
            }
        }

        val server = KaraokeHttpServer(0, controller)
        server.start()
        try {
            val port = server.boundPort

            val beforePair = CompanionClient().state("127.0.0.1", port, "falsch")
            assertFalse(beforePair.ok)
            assertNotNull(beforePair.error)

            val wrongCode = CompanionClient().pair("127.0.0.1", port, "000000")
            assertFalse(wrongCode.ok)
            assertNull(wrongCode.token)

            val paired = CompanionClient().pair("http://127.0.0.1/", port, code)
            assertTrue(paired.ok)
            assertEquals(token, paired.token)

            val client = CompanionClient()
            val added = client.enqueue(
                "127.0.0.1", port, token,
                QueueItem(videoId = "vid1", title = "Song 1", channel = "Sing King")
            )
            assertTrue(added.ok)
            assertEquals(1, added.state?.items?.size)
            assertEquals("vid1", added.state?.current?.videoId)

            client.enqueue("127.0.0.1", port, token, QueueItem(videoId = "vid2", title = "Song 2"))
            val next = client.action("127.0.0.1", port, token, PairingProtocol.ACTION_NEXT)
            assertTrue(next.ok)
            assertEquals("vid2", next.state?.current?.videoId)

            val removed = client.action("127.0.0.1", port, token, PairingProtocol.ACTION_REMOVE, 0)
            assertTrue(removed.ok)
            assertEquals(1, removed.state?.items?.size)
            assertEquals("vid2", removed.state?.current?.videoId)
        } finally {
            server.stop()
        }
    }
}

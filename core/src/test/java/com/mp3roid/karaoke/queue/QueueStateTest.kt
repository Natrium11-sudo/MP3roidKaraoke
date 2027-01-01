package com.mp3roid.karaoke.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueStateTest {

    private fun item(id: String) = QueueItem(videoId = id, title = "Titel $id")

    @Test
    fun enqueueSetsFirstItemAsCurrent() {
        val q = QueueState()
        q.enqueue(item("a"))
        assertEquals(1, q.size)
        assertEquals(0, q.currentIndex)
        assertEquals("a", q.current?.videoId)
    }

    @Test
    fun enqueueKeepsCurrentWhenNotEmpty() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        assertEquals(0, q.currentIndex)
        assertEquals(2, q.size)
    }

    @Test
    fun blankVideoIdIsIgnored() {
        val q = QueueState()
        q.enqueue(QueueItem(videoId = " ", title = "leer"))
        assertEquals(0, q.size)
        assertNull(q.current)
    }

    @Test
    fun nextAndPreviousMoveWithinBounds() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        assertFalse(q.previous())
        assertTrue(q.next())
        assertEquals("b", q.current?.videoId)
        assertFalse(q.next())
        assertTrue(q.previous())
        assertEquals("a", q.current?.videoId)
    }

    @Test
    fun removeBeforeCurrentAdjustsIndex() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        q.enqueue(item("c"))
        q.play(2)
        assertTrue(q.removeAt(0))
        assertEquals("c", q.current?.videoId)
        assertEquals(1, q.currentIndex)
    }

    @Test
    fun removeCurrentAdvancesToNextItem() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        assertTrue(q.removeAt(0))
        assertEquals("b", q.current?.videoId)
        assertEquals(0, q.currentIndex)
    }

    @Test
    fun removeLastCurrentKeepsValidIndex() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        q.play(1)
        assertTrue(q.removeAt(1))
        assertEquals("a", q.current?.videoId)
        assertEquals(0, q.currentIndex)
    }

    @Test
    fun removeOnlyItemLeavesEmptyQueue() {
        val q = QueueState()
        q.enqueue(item("a"))
        assertTrue(q.removeAt(0))
        assertEquals(0, q.size)
        assertEquals(-1, q.currentIndex)
        assertNull(q.current)
    }

    @Test
    fun clearResetsQueue() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        q.clear()
        assertEquals(0, q.size)
        assertEquals(-1, q.currentIndex)
    }

    @Test
    fun snapshotContainsCurrentItem() {
        val q = QueueState()
        q.enqueue(item("a"))
        q.enqueue(item("b"))
        q.play(1)
        val snap = q.snapshot(isPlaying = true, paused = false)
        assertEquals(2, snap.items.size)
        assertEquals("b", snap.current?.videoId)
        assertTrue(snap.isPlaying)
    }
}

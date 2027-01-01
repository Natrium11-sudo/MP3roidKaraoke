package com.mp3roid.karaoke.queue

/**
 * Reine Warteschlangen-Logik (ohne Android-Abhaengigkeiten).
 * Der TV-Dienst haelt genau eine Instanz.
 */
class QueueState {

    private val _items = mutableListOf<QueueItem>()

    var currentIndex: Int = -1
        private set

    val items: List<QueueItem> get() = _items.toList()
    val size: Int get() = _items.size
    val current: QueueItem? get() = _items.getOrNull(currentIndex)

    fun enqueue(item: QueueItem) {
        if (item.videoId.isBlank()) return
        _items.add(item)
        if (currentIndex < 0) currentIndex = 0
    }

    fun play(index: Int): Boolean {
        if (index !in _items.indices) return false
        currentIndex = index
        return true
    }

    fun removeAt(index: Int): Boolean {
        if (index !in _items.indices) return false
        _items.removeAt(index)
        when {
            _items.isEmpty() -> currentIndex = -1
            index < currentIndex -> currentIndex--
            index == currentIndex -> currentIndex = currentIndex.coerceAtMost(_items.size - 1)
        }
        return true
    }

    fun clear() {
        _items.clear()
        currentIndex = -1
    }

    fun next(): Boolean {
        if (currentIndex + 1 >= _items.size) return false
        currentIndex++
        return true
    }

    fun previous(): Boolean {
        if (currentIndex <= 0) return false
        currentIndex--
        return true
    }

    fun snapshot(isPlaying: Boolean = false, paused: Boolean = false): QueueSnapshot =
        QueueSnapshot(
            items = _items.toList(),
            currentIndex = currentIndex,
            current = current,
            isPlaying = isPlaying,
            paused = paused
        )
}

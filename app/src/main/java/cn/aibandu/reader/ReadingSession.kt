package cn.aibandu.reader

import android.os.SystemClock
import cn.aibandu.data.Store

/** Counts foreground reading intervals. The reader owns the start/stop lifecycle. */
class ReadingSession(private val store: Store, private val bookId: String) {
    private var startedAt: Long? = null

    @Synchronized
    fun start() {
        if (startedAt == null) startedAt = SystemClock.elapsedRealtime()
    }

    @Synchronized
    fun stop() {
        val start = startedAt ?: return
        val duration = (SystemClock.elapsedRealtime() - start).coerceAtLeast(0L)
        store.update(bookId) { book ->
            val saved = book.optLong("readingTimeMs", 0L).coerceAtLeast(0L)
            book.put("readingTimeMs", saved + duration)
        }
        startedAt = null
    }

    @Synchronized
    fun elapsedMillis(): Long {
        val saved = store.read(bookId).optLong("readingTimeMs", 0L).coerceAtLeast(0L)
        val running = startedAt?.let { (SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) } ?: 0L
        return saved + running
    }
}

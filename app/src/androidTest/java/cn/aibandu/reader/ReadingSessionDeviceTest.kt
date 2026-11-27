package cn.aibandu.reader

import android.os.SystemClock
import android.test.InstrumentationTestCase
import org.json.JSONObject
import java.util.UUID
import cn.aibandu.data.Store

@Suppress("DEPRECATION")
class ReadingSessionDeviceTest : InstrumentationTestCase() {
    private lateinit var store: Store
    private lateinit var bookId: String
    private lateinit var session: ReadingSession

    override fun setUp() {
        super.setUp()
        store = Store.get(instrumentation.targetContext)
        bookId = "book:reading-session-" + UUID.randomUUID().toString()
        store.update(bookId) { book ->
            book.put("id", bookId)
            book.put("title", "阅读计时验证书")
            book.put("position", JSONObject().put("segment", "s0").put("offset", 7))
        }
        session = ReadingSession(store, bookId)
    }

    override fun tearDown() {
        try {
            session.stop()
            store.delete(bookId)
        } finally {
            super.tearDown()
        }
    }

    fun testOldBookStartsAtZeroAndStoppedTimePersists() {
        assertFalse(store.read(bookId).has("readingTimeMs"))
        assertEquals(0L, session.elapsedMillis())
        session.start()
        SystemClock.sleep(80)
        assertTrue("Running foreground time must be included", session.elapsedMillis() >= 80L)
        session.stop()
        val saved = store.read(bookId).getLong("readingTimeMs")
        assertTrue("Foreground duration must be saved", saved >= 80L)
        assertEquals(saved, ReadingSession(store, bookId).elapsedMillis())
        SystemClock.sleep(80)
        assertEquals("Stopped time must remain constant", saved, session.elapsedMillis())
    }

    fun testRepeatedStartAndStopAreIdempotent() {
        session.stop()
        assertFalse("Stopping an unopened session must not add state", store.read(bookId).has("readingTimeMs"))
        session.start()
        SystemClock.sleep(80)
        session.start()
        SystemClock.sleep(80)
        session.stop()
        val saved = store.read(bookId).getLong("readingTimeMs")
        assertTrue("Repeated start must preserve the original start time", saved >= 160L)
        session.stop()
        assertEquals("Repeated stop must not count the same interval twice", saved, store.read(bookId).getLong("readingTimeMs"))
    }

    fun testStopAddsToLatestDurationAndPreservesReadingPosition() {
        store.update(bookId) { it.put("readingTimeMs", 1_000L) }
        session.start()
        SystemClock.sleep(80)
        val newerPosition = JSONObject().put("segment", "s4").put("offset", 123)
        store.update(bookId) {
            it.put("readingTimeMs", 2_000L)
            it.put("position", newerPosition)
            it.put("unrelatedState", "保留")
        }
        session.stop()
        val book = store.read(bookId)
        assertTrue("Stop must add to the latest saved total", book.getLong("readingTimeMs") >= 2_080L)
        assertEquals("s4", book.getJSONObject("position").getString("segment"))
        assertEquals(123, book.getJSONObject("position").getInt("offset"))
        assertEquals("保留", book.getString("unrelatedState"))
    }
}

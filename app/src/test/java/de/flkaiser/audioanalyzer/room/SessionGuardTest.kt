package de.flkaiser.audioanalyzer.room

import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionGuardTest {

    private class FakeSession {
        @Volatile var closed = false
        @Volatile var usedAfterClose = false
        fun update() { if (closed) usedAfterClose = true }
    }

    @Test
    fun closingWaitsForTheFrameInProgress() {
        val guard = SessionGuard<FakeSession>()
        val session = FakeSession()
        guard.set(session)
        val inFrame = CountDownLatch(1)
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gl = thread {
            guard.use {
                inFrame.countDown()
                Thread.sleep(100)
                it.update()
                events += "frame done"
            }
        }
        assertTrue(inFrame.await(1, TimeUnit.SECONDS))
        // "Restart tracking" on the main thread while the GL thread is inside update().
        guard.take {
            events += "close"
            it.closed = true
        }
        gl.join()
        assertEquals(listOf("frame done", "close"), events)
        assertTrue(!session.usedAfterClose)
    }

    @Test
    fun framesAfterCloseSeeNoSession() {
        val guard = SessionGuard<FakeSession>()
        guard.set(FakeSession())
        guard.take { it.closed = true }
        assertNull(guard.use { it.update() })
        assertNull(guard.peek())
    }

    @Test
    fun manyRestartsDuringFramesNeverTouchAClosedSession() {
        val guard = SessionGuard<FakeSession>()
        guard.set(FakeSession())
        val sessions = java.util.Collections.synchronizedList(mutableListOf<FakeSession>())
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val gl = thread { while (running.get()) guard.use { it.update(); sessions += it } }
        repeat(200) {
            guard.take { it.closed = true }
            guard.set(FakeSession())
        }
        running.set(false)
        gl.join()
        assertTrue(sessions.none { it.usedAfterClose })
    }
}

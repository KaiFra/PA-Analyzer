package de.flkaiser.audioanalyzer.audio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveJobTest {
    private val job = LiveJob(CoroutineScope(Dispatchers.Unconfined))
    private val events = ArrayList<String>()

    private fun start(name: String, block: suspend () -> Unit = { awaitCancellation() }) =
        job.start(onEnd = { events += "$name ended" }) {
            events += "$name began"
            block()
        }

    @Test
    fun onlyOneRunsAtATime() {
        start("first")
        start("second")
        assertEquals(listOf("first began"), events)
        assertTrue(job.isActive)
    }

    @Test
    fun stoppingReportsTheEnd() {
        start("first")
        job.stop()
        assertEquals(listOf("first began", "first ended"), events)
        assertFalse(job.isActive)
    }

    @Test
    fun anInputThatEndsByItselfIsReported() {
        start("first") {}
        assertEquals(listOf("first began", "first ended"), events)
    }

    @Test
    fun aLateEndDoesNotCountOnceTheNextOneRuns() {
        val read = CompletableDeferred<Unit>()
        start("first") { withContext(NonCancellable) { read.await() } } // hangs in its read
        job.stop()
        start("second")
        read.complete(Unit)
        assertEquals(listOf("first began", "second began"), events)
        assertTrue(job.isActive)
        job.stop()
        assertEquals("second ended", events.last())
    }
}

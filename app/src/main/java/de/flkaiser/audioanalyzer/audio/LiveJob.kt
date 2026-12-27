package de.flkaiser.audioanalyzer.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * The recording of a listening tool. When it is stopped and started again (another microphone, the
 * settings opened and closed), the old recording may end after the new one has begun, because it first
 * has to leave its blocking read. Its end is then not reported, so the tool keeps showing the new one.
 *
 * Use from the main thread.
 */
class LiveJob(private val scope: CoroutineScope) {
    private var job: Job? = null

    val isActive: Boolean get() = job?.isActive == true

    /** Runs [block] unless a recording is active. [onEnd] follows when it ended or was stopped and no newer one runs. */
    fun start(onEnd: () -> Unit, block: suspend () -> Unit) {
        if (isActive) return
        // Lazy, so [job] is set before the block runs (it may end at once).
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } finally {
                if (job === currentCoroutineContext().job) onEnd()
            }
        }
        job = next
        next.start()
    }

    fun stop() {
        job?.cancel()
    }
}

package de.flkaiser.audioanalyzer.room

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Holds a resource that one thread uses (the GL thread, per frame) while another replaces or
 * closes it (the main thread). A native ARCore session must never be closed while another
 * thread is inside one of its calls: that crashes the app, an exception can't catch it.
 */
class SessionGuard<T : Any> {
    private val lock = ReentrantLock()

    @Volatile
    private var value: T? = null

    /** The current value without waiting; only for quick checks and calls that are safe in parallel (pause). */
    fun peek(): T? = value

    /** Runs [block] with the current value, if any; closing waits until it returns. */
    fun <R> use(block: (T) -> R): R? = lock.withLock { value?.let(block) }

    /** Sets a new value (the old one must have been taken out with [take]). */
    fun set(new: T?) = lock.withLock { value = new }

    /** Removes the value once no [use] is running and hands it to [release] (still under the lock). */
    fun take(release: (T) -> Unit) = lock.withLock {
        val old = value
        value = null
        old?.let(release)
    }
}

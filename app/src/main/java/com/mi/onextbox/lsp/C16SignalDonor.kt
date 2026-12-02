package com.mi.onextbox.lsp

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

/** Start one donor ABI probe on demand. The Compose caller can always draw stock while it runs. */
internal class C16SignalDonor<T : Any>(
    private val worker: Executor,
    load: () -> T,
    private val finished: (Throwable?) -> Unit,
) {
    private val started = AtomicBoolean()
    @Volatile private var value: T? = null
    @Volatile var closed = false
        private set

    private val task = object : FutureTask<T>(Callable(load)) {
        override fun done() = synchronized(this@C16SignalDonor) {
            if (closed || isCancelled) return@synchronized
            try {
                value = get()
            } catch (failure: ExecutionException) {
                finished(failure.cause ?: failure)
                return@synchronized
            }
            finished(null)
        }
    }

    fun getOrPrepare(): T? {
        if (closed) return null
        if (!started.get() && started.compareAndSet(false, true)) worker.execute(task)
        return value
    }

    @Synchronized fun close() {
        closed = true
        task.cancel(true)
        value = null
    }
}

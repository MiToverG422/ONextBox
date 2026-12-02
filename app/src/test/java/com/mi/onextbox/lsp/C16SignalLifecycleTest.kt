package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadResourceCoordinator
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class C16SignalLifecycleTest {
    private class Queue : Executor {
        val pending = mutableListOf<Runnable>()
        override fun execute(command: Runnable) { pending += command }
        fun runNext() = pending.removeAt(0).run()
    }

    // C17's interface is a marker after R8. Invalidation lives on the implementation.
    private interface NativeScopeMarker
    private class NativeScope : NativeScopeMarker {
        var invalidations = 0
        var valid = true
        fun invalidate() { invalidations++ }
    }

    @Test fun stockCanDrawUntilOneBackgroundProbePublishesItsResult() {
        val queue = Queue()
        val callbacks = mutableListOf<Throwable?>()
        val drawing = Any()
        val donor = C16SignalDonor(queue, { drawing }, callbacks::add)
        repeat(12) { assertNull(donor.getOrPrepare()) }
        assertEquals(1, queue.pending.size)
        queue.runNext()
        assertSame(drawing, donor.getOrPrepare())
        assertEquals(listOf(null), callbacks)
        donor.close()
        assertNull(donor.getOrPrepare())
        assertTrue(queue.pending.isEmpty())
    }

    @Test fun closeCancelsQueuedDrawingWithoutCallingIntoTheNextGeneration() {
        val queue = Queue()
        var loads = 0
        val draws = mutableListOf<Throwable?>()
        val old = C16SignalDonor(queue, { ++loads }, draws::add)
        old.getOrPrepare()
        old.close()
        val current = C16SignalDonor(queue, { ++loads }, draws::add)
        current.getOrPrepare()
        queue.runNext()
        assertEquals(0, loads)
        assertTrue(draws.isEmpty())
        queue.runNext()
        assertEquals(1, current.getOrPrepare())
        assertEquals(listOf(null), draws)
    }

    @Test fun donorAbiFailureStaysNativeAndIsReportedOnlyOnce() {
        val queue = Queue()
        val failure = NoSuchMethodException()
        val errors = mutableListOf<Throwable?>()
        val donor = C16SignalDonor<Any>(queue, { throw failure }, errors::add)
        donor.getOrPrepare()
        queue.runNext()
        repeat(6) { assertNull(donor.getOrPrepare()) }
        assertTrue(queue.pending.isEmpty())
        assertEquals(listOf(failure), errors)
    }

    @Test fun retirementDuringPreflightCannotPublishAStaleDrawing() {
        val entered = CountDownLatch(1)
        val exit = CountDownLatch(1)
        val done = CountDownLatch(1)
        var published = false
        val donor = C16SignalDonor(Executor { task ->
            Thread { try { task.run() } finally { done.countDown() } }.start()
        }, {
            entered.countDown()
            try { exit.await() } catch (_: InterruptedException) { /* Simulate a late native result. */ }
            Any()
        }) { published = true }
        try {
            assertNull(donor.getOrPrepare())
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            donor.close()
        } finally {
            exit.countDown()
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertFalse(published)
        assertNull(donor.getOrPrepare())
    }

    @Test fun aReplacementRefreshesTheSameNativeScopesOnceWithoutRetainingTheOldRenderer() {
        val loader = javaClass.classLoader!!
        val first = C16StackedSignalHooker.SignalScopes(loader)
        val normal = NativeScope()
        val keyguard = NativeScope()
        first.remember(normal)
        first.remember(normal)
        first.remember(keyguard)
        val next = C16StackedSignalHooker.SignalScopes(loader)
        next.restore(first.capture())
        assertEquals(1, normal.invalidations)
        assertEquals(1, keyguard.invalidations)
        next.invalidateKnown()
        assertEquals(2, normal.invalidations)
        assertEquals(2, keyguard.invalidations)
        normal.valid = false
        keyguard.valid = false
        assertFalse(next.invalidateKnown())
        assertTrue(next.capture().isEmpty())
        assertFalse(next.remember(Any()))
    }

    @Test fun noDrawAndDisabledScopesPassTheActualGenerationHandoff() {
        val scopes = C16StackedSignalHooker.SignalScopes(javaClass.classLoader!!)
        val lifecycle = HotReloadResourceCoordinator { run -> run() }
        lifecycle.register("c16-signal-state", capture = scopes::capture)
        val saved = lifecycle.prepare()
        assertEquals(emptyList<Any>(), saved["c16-signal-state"])
        scopes.restore(saved["c16-signal-state"])
        assertFalse(scopes.invalidateKnown())
    }
}

package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class RefreshRateIdleLifecycleTest {
    @Test fun movesShareOneTouchAndAnObsoleteTimeoutCannotLowerTheRefreshRate() {
        val queued = mutableListOf<Runnable>()
        var updates = 0
        var removals = 0
        val input = RefreshRateIdleInput(queued::add, { queued.remove(it); removals++ }, { updates++ })
        input.start()
        val oldTimeout = queued.single()
        repeat(240) { input.touch() }
        assertEquals(1, removals)
        input.release()
        val newTimeout = queued.single()
        oldTimeout.run() // Already removed or dequeued by the policy handler.
        assertEquals(7, input.pick(7))
        newTimeout.run()
        assertEquals(3, input.pick(7))
        assertEquals(1, updates)
        input.touch()
        assertEquals(7, input.pick(7))
        assertEquals(2, updates)
    }

    @Test fun disablingOrRetiringIgnoresSavedCallbacksAndARestoredOwnerStartsFresh() {
        val pending = mutableSetOf<Runnable>()
        var updates = 0
        fun owner() = RefreshRateIdleInput(pending::add, pending::remove, { updates++ })
        val old = owner()
        old.start()
        val stale = pending.single()
        old.stop()
        val fresh = owner()
        fresh.start()
        old.release()
        old.touch()
        stale.run()
        assertEquals(0, updates)
        assertEquals(7, old.pick(7))
        assertEquals(7, fresh.pick(7))
        pending.single().run()
        assertEquals(3, fresh.pick(7))
        fresh.stop()
        assertEquals(7, fresh.pick(7))
    }

    @Test fun fixedRateChangeRefreshesOnlyTheAffectedObserverWithoutAPreferenceWrite() {
        val changes = SystemUiActivationChanges<String>(emptySet(), "revision")
        changes.add("idle", setOf("unlock"), refresh = false)
        changes.add("other", setOf("other"), refresh = false)
        assertTrue(changes.force { it == "idle" })
        assertFalse(changes.force { it == "idle" })
        assertEquals(listOf("idle"), changes.drain(emptyMap()))
        changes.remove("idle")
        assertFalse(changes.force { it == "idle" })
    }

    @Test fun legacyRemovalRequiresTheExactProxyInterfaceAndAnIndependentModuleClassLoader() {
        val entry = IdleTestEntry::class.java
        val handlerClass = IdleTestHandler::class.java
        fun loader(vararg owned: Class<*>) = object : ClassLoader(entry.classLoader) {
            init {
                for (type in owned) {
                    val path = "/" + type.name.replace('.', '/') + ".class"
                    val bytes = type.getResourceAsStream(path)!!.use { it.readBytes() }
                    defineClass(type.name, bytes, 0, bytes.size)
                }
            }
        }
        fun proxy(loader: ClassLoader): Any {
            val handler = loader.loadClass(handlerClass.name).getDeclaredConstructor().apply {
                isAccessible = true
            }.newInstance() as InvocationHandler
            return Proxy.newProxyInstance(loader, arrayOf(Runnable::class.java), handler)
        }
        val actual = proxy(loader(entry, handlerClass))
        assertTrue(LegacyIdleTouchMigration.isPredecessor(actual, Runnable::class.java, entry))
        assertFalse(LegacyIdleTouchMigration.isPredecessor(actual, Comparable::class.java, entry))
        assertFalse(LegacyIdleTouchMigration.isPredecessor(proxy(entry.classLoader), Runnable::class.java, entry))
        assertFalse(LegacyIdleTouchMigration.isPredecessor(proxy(loader(handlerClass)), Runnable::class.java, entry))
    }

    @Test fun anEmptyOrDuplicatedLegacyInstallationCanHandOverWithoutTouchingStockListeners() {
        class Listener(val ours: Boolean)
        val stock = Listener(false)
        val first = Listener(true)
        val second = Listener(true)
        fun owners(display: List<Listener>, dispatch: List<Listener>) =
            LegacyIdleTouchMigration.verifiedOwners(display, dispatch) { (it as Listener).ours }

        assertTrue(owners(listOf(stock), emptyList()).isEmpty())
        val display = mutableListOf(first, stock, second)
        val dispatch = mutableListOf(stock, second, first)
        for (old in owners(display, dispatch)) {
            assertTrue(display.remove(old))
            assertTrue(dispatch.remove(old))
        }
        assertEquals(listOf(stock), display)
        assertEquals(listOf(stock), dispatch)
        assertTrue(owners(display, dispatch).isEmpty())
        assertThrows(IllegalStateException::class.java) { owners(listOf(first), listOf(second)) }
        assertThrows(IllegalStateException::class.java) { owners(emptyList(), listOf(first)) }
    }
}

private class IdleTestEntry

private class IdleTestHandler : InvocationHandler {
    override fun invoke(proxy: Any?, method: Method?, args: Array<out Any?>?): Any? =
        if (method?.name == "toString") "ONextBox165IdleListener" else null
}

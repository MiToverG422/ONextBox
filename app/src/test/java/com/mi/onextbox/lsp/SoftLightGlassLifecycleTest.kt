package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadResourceCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftLightGlassLifecycleTest {
    private val key = "soft-light:host-programs"

    @Test fun coldAndLateShelfActivationsEachDetachTheirOwnSession() {
        val lifecycle = HotReloadResourceCoordinator { it() }
        lifecycle.begin()
        val events = mutableListOf<String>()
        repeat(3) { generation ->
            val scope = HookActivationScope()
            scope.run {
                SoftLightGlassHooker.attach({ null }, { events += "off$generation" }, {
                    assertEquals(null, it)
                    events += "on$generation"
                }, lifecycle)
            }
            scope.close()
            scope.close()
        }
        assertEquals(listOf("on0", "off0", "on1", "off1", "on2", "off2"), events)
        assertTrue(lifecycle.prepare().isEmpty())
    }

    @Test fun shaderBindingsAreRestoredOncePerHandoverAndAgainOnRollback() {
        val lifecycle = HotReloadResourceCoordinator { it() }
        val previous = arrayOf("host-shader")
        val captured = arrayOf("updated-host-shader")
        lifecycle.begin(mapOf(key to previous))
        var detaches = 0
        val restored = mutableListOf<Any?>()
        SoftLightGlassHooker.attach({ captured }, { detaches++ }, restored::add, lifecycle)
        assertTrue(restored.isEmpty())
        lifecycle.replaySavedState()
        lifecycle.complete()
        assertEquals(1, restored.size)
        assertSame(previous, restored.single())
        val saved = lifecycle.prepare()
        assertEquals(1, detaches)
        assertSame(captured, saved[key])
        lifecycle.cancelPreparation(saved)
        assertEquals(2, restored.size)
        assertSame(captured, restored.last())
    }

    @Test fun aStagedFirstActivationWaitsForCommitEvenWithoutPriorShaderBindings() {
        val lifecycle = HotReloadResourceCoordinator { it() }
        lifecycle.begin(emptyMap())
        var starts = 0
        SoftLightGlassHooker.attach({ null }, {}, { starts++ }, lifecycle)
        assertEquals(0, starts)
        lifecycle.complete()
        assertEquals(1, starts)
    }

    @Test fun pluginDrawHooksFollowTheirOwnerAcrossDisableAndReenable() {
        val loaders = GlassDrawHookLoaders()
        val host = object : ClassLoader() {}
        val firstPlugin = object : ClassLoader() {}
        val secondPlugin = object : ClassLoader() {}
        val events = mutableListOf<Pair<ClassLoader, Boolean>>()
        var registrations = 0
        fun observe(loader: ClassLoader) = loaders.observe(loader) { registrations++ }
        fun enable(owner: HookActivationScope, late: Boolean) = owner.run {
            loaders.install(late) { loader, discoveredLate ->
                assertSame(owner, HookActivationScope.current)
                events += loader to discoveredLate
            }
        }

        observe(host)
        val first = HookActivationScope()
        enable(first, false)
        observe(firstPlugin)
        observe(firstPlugin)
        first.close()
        observe(secondPlugin)
        assertEquals(listOf(host to false, firstPlugin to true), events)

        val second = HookActivationScope()
        enable(second, true)
        assertEquals(listOf(host to true, firstPlugin to true, secondPlugin to true), events.drop(2))
        assertEquals(1, registrations)
        second.close()
    }
}

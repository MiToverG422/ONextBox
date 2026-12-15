package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class SystemUiActivationStateTest {
    @Test fun readinessReconcilesEvenWhenTheSelectedValuesAreIdentical() {
        val changes = SystemUiActivationChanges<String>(setOf("ready"), "revision")
        changes.add("default-on", setOf("feature"), refresh = true)
        assertEquals(listOf("default-on"), changes.drain(emptyMap(), ready = true))
        changes.changed("revision")
        assertEquals(listOf("default-on"), changes.drain(emptyMap(), ready = false))
        changes.changed("revision")
        assertEquals(listOf("default-on"), changes.drain(emptyMap(), ready = true))
        assertTrue(changes.drain(emptyMap(), ready = true).isEmpty())
    }

    private fun changes() = SystemUiActivationChanges<String>(setOf("ready", "safe"), "revision")

    @Test fun onePublicationOnlyRefreshesGroupsWhoseSettingsActuallyChanged() {
        val changes = changes()
        changes.add("corners", setOf("corners_enabled"), true)
        changes.add("pin", setOf("pin_enabled"), true)
        val initial = mapOf("ready" to true, "corners_enabled" to false, "pin_enabled" to false)
        assertEquals(listOf("corners", "pin"), changes.drain(initial))
        assertTrue(changes.changed("revision"))
        assertTrue(changes.changed("corners_enabled"))
        assertTrue(changes.changed("revision"))
        assertFalse(changes.changed("launcher_icons"))
        assertEquals(listOf("corners"), changes.drain(initial + ("corners_enabled" to true)))
        changes.changed("revision")
        assertTrue(changes.drain(initial + ("corners_enabled" to true)).isEmpty())
    }

    @Test fun revisionOnlyDeletionAndSafeModeChangesRemainVisible() {
        val changes = changes()
        changes.add("corners", setOf("value"), true)
        changes.add("pin", setOf("pin"), true)
        val initial = mapOf("ready" to true, "safe" to false, "value" to 16)
        changes.drain(initial)
        changes.changed("revision")
        assertEquals(listOf("corners"), changes.drain(initial - "value"))
        changes.changed("revision")
        assertEquals(listOf("corners", "pin"), changes.drain((initial - "value") + ("safe" to true)))
        changes.changed(null)
        assertEquals(listOf("corners", "pin"), changes.drain((initial - "value") + ("safe" to true)))
    }

    @Test fun detachedObserversDoNotRunAndRejectionRearmsTheExistingOwnerOnce() {
        val changes = changes()
        val config = mapOf("ready" to true, "enabled" to true)
        changes.add("old", setOf("enabled"), true)
        changes.drain(config)
        changes.changed("enabled")
        changes.remove("old")
        assertTrue(changes.isEmpty)
        assertTrue(changes.drain(config).isEmpty())
        changes.add("old", setOf("enabled"), true)
        changes.add("old", setOf("enabled"), true)
        assertEquals(listOf("old"), changes.drain(config))
        assertTrue(changes.drain(config).isEmpty())
    }

    @Test fun cleanFailureOnlyRetriesAfterARelevantChangeAndCanLaterDisable() {
        val changes = changes()
        val state = SystemUiActivationState(true)
        var attempts = 0
        var cleanups = 0
        val failure = IllegalStateException("target unavailable")
        assertSame(failure, state.install({ attempts++; throw failure }, { cleanups++ }))
        assertFalse(state.installed)
        assertTrue(state.canReload)
        val config = mapOf("ready" to true, "enabled" to true, "style" to 1)
        changes.add("feature", setOf("enabled", "style"), refresh = !state.failed)
        assertTrue(changes.drain(config).isEmpty())
        changes.changed("revision")
        assertTrue(changes.drain(config + ("unrelated" to 1)).isEmpty())
        changes.changed("style")
        assertEquals(listOf("feature"), changes.drain(config + ("style" to 2)))
        assertNull(state.install({ attempts++ }, { cleanups++ }))
        assertTrue(state.installed)
        assertFalse(state.failed)
        assertNull(state.install({ attempts++ }, { cleanups++ }))
        assertEquals(2, attempts)
        assertNull(state.disable { cleanups++ })
        assertFalse(state.installed)
        assertEquals(2, cleanups)
    }

    @Test fun irreversiblePartialInstallKeepsOwnershipAndCannotInstallDuplicates() {
        val state = SystemUiActivationState(false)
        var attempts = 0
        assertNotNull(state.install({ attempts++; error("partially installed") }, { fail("irreversible cleanup") }))
        assertTrue(state.installed)
        assertTrue(state.failed)
        assertFalse(state.canReload)
        state.install({ attempts++ }, {})
        state.disable { fail("irreversible disable") }
        assertEquals(1, attempts)
        assertTrue(state.installed)
    }

    @Test fun failedRollbackAndFailedDisableRetainOwnershipForSafeReloadRejection() {
        val state = SystemUiActivationState(true)
        val installFailure = IllegalStateException("partial install")
        val cleanupFailure = IllegalArgumentException("cleanup incomplete")
        assertSame(installFailure, state.install({ throw installFailure }, { throw cleanupFailure }))
        assertEquals(listOf(cleanupFailure), installFailure.suppressed.toList())
        assertTrue(state.installed)
        assertFalse(state.canReload)
        state.install({ fail("duplicate hooks after failed rollback") }, {})

        val live = SystemUiActivationState(true)
        assertNull(live.install({}, {}))
        assertSame(cleanupFailure, live.disable { throw cleanupFailure })
        assertTrue(live.installed)
        assertFalse(live.canReload)
        live.disable { fail("failed scope cannot report successful cleanup later") }
    }
}

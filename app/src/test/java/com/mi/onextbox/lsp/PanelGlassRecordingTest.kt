package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelGlassRecordingTest {
    @Test fun tileAndPluginBoundsUpdatesResolveOnlyTheCurrentSynchronousOwner() {
        var walks = 0
        var fallback = 6
        val owners = PanelPathOwner(1) { walks++; fallback }
        owners.duringUpdate(false) {
            repeat(5) { assertEquals(6, owners.resolve()) }
            owners.duringUpdate(true) {
                repeat(5) { assertEquals(1, owners.resolve()) }
                runCatching { owners.duringUpdate(false) { error("host cancelled") } }
                assertEquals(1, owners.resolve())
            }
            assertEquals(6, owners.resolve())
        }
        assertEquals(1, walks)
        fallback = 0
        owners.duringUpdate(false) { repeat(5) { assertEquals(0, owners.resolve()) } }
        assertEquals(2, walks)
        fallback = 9
        assertEquals(9, owners.resolve())
        fallback = 10
        assertEquals(10, owners.resolve())
        assertEquals(4, walks)
    }

    @Test fun initialSnapshotIsKeptAndRoleAndSelectionChangesProduceOneNewSnapshot() {
        val shader = Any()
        val tints = mutableMapOf<Any, PanelTint>()
        val writes = mutableListOf<Int>()
        val selected = GlassSelectionUniform<Any> { _, value -> writes += value }
        var tintWrites = 0
        var snapshots = 0
        fun setTint(surface: Int, owner: Int, dark: Boolean = true) =
            tints.updatePanelTint(shader, surface, dark, owner) { tintWrites++ }
        fun draw(surface: Int, owner: Int, state: Int, dark: Boolean = true) =
            refreshGlassDraw({ setTint(surface, owner, dark) }, { selected.update(shader, state) }) { snapshots++ }

        selected.update(shader, 0)
        setTint(0, 0)
        draw(0, 0, 0)
        assertEquals(0, snapshots)
        draw(0, 9, 0) // An unlocked notification may use the same native surface.
        assertEquals(9, tints.getValue(shader).owner)
        assertEquals(0, snapshots)
        draw(10, 9, 3) // First recorded owner and selection both differ from the initial shader.
        assertEquals(1, snapshots)
        draw(11, 9, 3) // Locked notification moves to the always-on display.
        draw(9, 9, 3)
        draw(9, 9, 3, dark = false)
        draw(9, 9, 3, dark = false)
        assertEquals(4, snapshots)
        assertEquals(listOf(0, 3), writes)
        assertEquals(5, tintWrites)
    }

    @Test fun unknownRestoredShadersAndFailedWritesGetARealUpdate() {
        val shader = Any()
        var fail = true
        val selected = GlassSelectionUniform<Any> { _, _ -> if (fail) error("unavailable") }
        assertTrue(runCatching { selected.update(shader, 0) }.isFailure)
        fail = false
        assertTrue(selected.update(shader, 0))
        assertFalse(selected.update(shader, 0))
        val other = Any()
        selected.copy(shader, other)
        assertFalse(selected.update(other, 0))
        val adopted = Any()
        assertTrue(selected.update(adopted, 0))
    }
}

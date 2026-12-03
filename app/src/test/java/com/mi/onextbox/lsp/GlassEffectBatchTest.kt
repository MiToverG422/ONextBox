package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class GlassEffectBatchTest {
    // Equal values still represent separate native shader instances.
    private data class Shader(var uniform: Int)
    private data class Target(val shader: Shader, val mode: Int)
    private class Effect(val uniform: Int)

    @Test fun sharesOnlyWithinOneUniformUpdateAndKeepsEveryNodesMode() {
        val shaders = List(8) { Shader(1) }
        val targets = List(48) { Target(shaders[it % 8], it % 3) }
        val firstFrame = mutableListOf<Effect>()
        var snapshots = 0
        repeat(2) { frame ->
            shaders.forEach { it.uniform = frame }
            var node = 0
            rebindGlassEffects(targets, Target::shader, { shader ->
                snapshots++
                Effect(shader.uniform)
            }, { target, effect ->
                assertSame(targets[node], target)
                assertEquals(node % 3, target.mode)
                assertEquals(frame, effect.uniform)
                if (frame == 0) {
                    if (node >= 8) assertSame(firstFrame[node % 8], effect)
                    else assertFalse(firstFrame.any { it === effect })
                    firstFrame.add(effect)
                } else assertNotSame(firstFrame[node], effect)
                node++
            }, { throw it })
            assertEquals(targets.size, node)
        }
        assertEquals(16, snapshots)
    }

    @Test fun failedSnapshotsCanRetryAndOneFailedNodeDoesNotBlockAnother() {
        val shader = Shader(1)
        var attempts = 0
        var failures = 0
        val seen = mutableListOf<Int>()
        rebindGlassEffects(listOf(0, 1, 2), { shader }, {
            if (++attempts == 1) error("snapshot unavailable")
            Effect(it.uniform)
        }, { node, _ ->
            if (node == 1) error("node unavailable")
            seen.add(node)
        }, { failures++ })
        assertEquals(2, attempts)
        assertEquals(2, failures)
        assertEquals(listOf(2), seen)
    }

    @Test fun legacyShaderDeclarationsAreRecognizedIndependently() {
        val old = SoftLightGlassShader.Layout("uniform float onbKeepWhite;\nuniform float2 onbPanelSurface;")
        assertTrue(old.customizable)
        assertTrue(old.panelSurface)
        assertFalse(old.plugin)
        assertFalse(old.directional)
        assertFalse(old.aod)
        assertNull(old.panelMode)
    }
}

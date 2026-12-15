package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaWatermarkEditsTest {
    private class Parameters {
        @JvmField var text: String? = "factory"
        @JvmField var visible = true
    }
    private val text = Parameters::class.java.getDeclaredField("text").apply { isAccessible = true }
    private val visible = Parameters::class.java.getDeclaredField("visible").apply { isAccessible = true }

    @Test fun partialPreparationRollsBackBeforeConvertingOnce() {
        val input = Parameters()
        var conversions = 0
        val errors = ArrayList<Throwable>()
        val changes = MediaWatermarkEdits { errors.add(it) }
        val result = changes.temporarily({
            set(input, text, "custom")
            set(input, visible, "invalid")
        }) {
            conversions++
            assertTrue(input.visible)
            input.text
        }
        assertEquals("factory", result)
        assertEquals(1, errors.size)
        assertEquals(1, conversions)
    }

    @Test fun nativeFailureEscapesOnceAndRestoresEveryOriginalInReverseOrder() {
        val input = Parameters()
        val nativeFailure = IllegalStateException("native")
        val changes = MediaWatermarkEdits { throw it }
        var conversions = 0
        val error = runCatching {
            changes.temporarily<Unit>({
                set(input, text, null)
                set(input, text, "again")
                set(input, visible, false)
            }) {
                conversions++
                assertEquals("again", input.text)
                throw nativeFailure
            }
        }.exceptionOrNull()
        assertSame(nativeFailure, error)
        assertEquals("factory", input.text)
        assertTrue(input.visible)
        assertEquals(1, conversions)
    }

    @Test fun outputEditsAreCommittedTogetherOrReverted() {
        val output = Parameters()
        var errors = 0
        val changes = MediaWatermarkEdits { errors++ }
        changes.commit {
            set(output, text, "discard")
            set(output, visible, "invalid")
        }
        assertEquals("factory", output.text)
        assertTrue(output.visible)
        assertEquals(1, errors)
        changes.commit {
            set(output, text, "commit")
            set(output, visible, false)
        }
        assertEquals("commit", output.text)
        assertEquals(false, output.visible)
    }
}

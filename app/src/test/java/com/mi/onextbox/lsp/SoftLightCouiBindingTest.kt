package com.mi.onextbox.lsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class SoftLightCouiBindingTest {
    private val owner = Any()
    private val method = Any::class.java.getMethod("toString")

    @Test fun repeatedSettersKeepOneOriginalSnapshotAndDoNotRetainTheView() {
        val args = mutableListOf<Any?>(Any(), 18f, 0x11223344, null, -1, null)
        var binding: SoftLightCouiPass.Binding? = null
        var snapshots = 0
        repeat(1_000) {
            val next = SoftLightCouiPass.Binding.forCall(binding, owner, method, args)
            if (next !== binding) snapshots++
            binding = next
        }
        assertEquals(1, snapshots)
        args[1] = 0f
        assertArrayEquals(arrayOf<Any?>(18f, 0x11223344, null, -1, null), binding!!.original)
    }

    @Test fun changesToEitherLayerRadiusOwnerOrSetterReplaceTheOriginalForReplay() {
        val args = listOf(Any(), 18f, 0x11223344, null, -1, null)
        val old = SoftLightCouiPass.Binding.forCall(null, owner, method, args)
        for ((index, value) in listOf(1 to 20f, 2 to 1, 3 to Any(), 4 to 2, 5 to Any())) {
            val changed = args.toMutableList().apply { this[index] = value }
            val next = SoftLightCouiPass.Binding.forCall(old, owner, method, changed)
            assertNotSame(old, next)
            assertEquals(value, next.original[index - 1])
        }
        assertSame(old, SoftLightCouiPass.Binding.forCall(old, owner, method, args))
        assertNotSame(old, SoftLightCouiPass.Binding.forCall(old, Any(), method, args))
        assertNotSame(old, SoftLightCouiPass.Binding.forCall(old, owner, Any::class.java.getMethod("hashCode"), args))
    }
}

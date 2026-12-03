package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PanelProgressGetterTest {
    private open class Config(var corner: Float) {
        @Suppress("unused")
        private fun getCornerRadius() = corner
    }

    private class Child(corner: Float) : Config(corner)

    @Test fun cachesOnlyTheAccessorAndReadsChangesFromTheCurrentInstance() {
        val getter = PanelProgressGetter("getCornerRadius")
        val first = Child(3f)
        val method = getter.get(first.javaClass)!!
        assertEquals(3f, method.invoke(first))
        first.corner = 15f
        assertEquals(15f, method.invoke(first))
        val replacement = Child(8f)
        assertSame(method, getter.get(replacement.javaClass))
        assertEquals(8f, method.invoke(replacement))
    }

    @Test fun missingMethodOnOneFirmwareTypeDoesNotDisableOtherTypes() {
        val getter = PanelProgressGetter("getCornerRadius")
        assertNull(getter.get(Any::class.java))
        assertEquals(4f, getter.get(Config::class.java)!!.invoke(Config(4f)))
    }
}

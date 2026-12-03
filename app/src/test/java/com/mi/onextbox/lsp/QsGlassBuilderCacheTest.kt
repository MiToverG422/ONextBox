package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.FutureTask

class QsGlassBuilderCacheTest {
    @Test fun nativeCacheRequestIsLocalToTheMatchingConstructorAndThread() {
        val request = ThreadLocal<String>()
        val source = String(charArrayOf('Q', 'S'))
        val nested = String(source.toCharArray())
        assertEquals(source, nested)
        assertNotSame(source, nested)
        request.withGlassBuilderSource(source) {
            assertSame(source, request.get())
            val other = FutureTask { request.get() }
            Thread(other).start()
            assertNull(other.get())
            assertThrows(IllegalStateException::class.java) {
                request.withGlassBuilderSource(nested) {
                    assertSame(nested, request.get())
                    error("driver rejected the program")
                }
            }
            assertSame(source, request.get())
        }
        assertNull(request.get())
    }
}

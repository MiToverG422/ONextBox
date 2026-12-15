package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SmartSidebarTargetsTest {
    class OptimizedProxy {
        @JvmField var instanceFlag = true

        companion object {
            @JvmField var i = true
            @JvmField var j = true
            const val FIXED = true
        }
    }

    class NamedProxy {
        companion object {
            @JvmField var hasLoadedAllApp = true
            @JvmField var other = true
        }
    }

    @Test fun useOnlyTheMutableAppCacheFlagReferencedByTheLoadMethod() {
        val type = OptimizedProxy::class.java
        val loaded = type.getDeclaredField("i")
        val references = listOf(loaded, loaded, type.getDeclaredField("instanceFlag"),
            type.getDeclaredField("FIXED"), NamedProxy::class.java.getDeclaredField("other"))
        assertEquals(loaded, SmartSidebarTargets.loadedFlag(type, references))
        assertThrows(IllegalArgumentException::class.java) {
            SmartSidebarTargets.loadedFlag(type, references + type.getDeclaredField("j"))
        }
    }

    @Test fun namedCacheWinsOnOlderBuilds() {
        val type = NamedProxy::class.java
        assertEquals("hasLoadedAllApp", SmartSidebarTargets.loadedFlag(type, type.declaredFields.toList()).name)
    }
}

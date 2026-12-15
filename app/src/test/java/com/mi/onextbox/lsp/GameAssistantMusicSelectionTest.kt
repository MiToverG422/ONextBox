package com.mi.onextbox.lsp

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GameAssistantMusicSelectionTest {
    private class Config(@JvmField var packages: Set<String>)
    private val original = setOf("player.stock")
    private val config = Config(original)
    private val selection = GameAssistantMusicSelection(Config::class.java.getDeclaredField("packages"))

    @Test fun cardSelectionIsThreadLocalAndNestedReadsRestoreIdentity() {
        selection.duringCardRead(config) {
            assertTrue("player.other" in config.packages)
            assertFalse("" in config.packages)
            selection.duringCardRead(config) { assertTrue("player.stock" in config.packages) }
            assertTrue("player.other" in config.packages)
            val volume = FutureTask { "player.other" in config.packages }
            Thread(volume).start()
            assertFalse(volume.get(3, TimeUnit.SECONDS))
        }
        assertSame(original, config.packages)
        assertFalse("player.other" in config.packages)
    }

    @Test fun failedReadRestoresTheBackingSetUnlessTheHostHasReplacedIt() {
        assertThrows(IllegalStateException::class.java) {
            selection.duringCardRead(config) { error("host failed") }
        }
        assertSame(original, config.packages)
        val replacement = setOf("new.player")
        selection.duringCardRead(config) { config.packages = replacement }
        assertSame(replacement, config.packages)
    }

    @Test fun unknownConfigRetainsNativeBehavior() {
        selection.duringCardRead(Any()) { assertSame(original, config.packages) }
        selection.duringCardRead(null) { assertSame(original, config.packages) }
    }
}

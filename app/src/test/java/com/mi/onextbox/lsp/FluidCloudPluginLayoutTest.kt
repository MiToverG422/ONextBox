package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

@Suppress("UNUSED_PARAMETER")
class FluidCloudPluginLayoutTest {
    private class View
    private class Root
    private class Overlay
    private class NewBuilder { fun l(view: View, root: Root, overlay: Overlay?) = Unit }
    private class OldBuilder { fun b(view: View, root: Root) = Unit }
    private class OldWithOverlay { fun b(view: View, root: Root, overlay: Overlay?) = Unit }
    private class Unrelated {
        fun b(value: Any) = Unit
        fun l(view: View, root: Root, overlay: Overlay) = true
    }

    private fun resolve(merged: Class<*>?, old: Class<*>?, overlay: Class<*>? = Overlay::class.java) =
        FluidCloudPluginLayout.resolve(View::class.java, Root::class.java, overlay) {
            when (it) {
                "com.oplus.systemui.plugins.r8.t41" -> merged
                "com.heytap.log.nx.obus.a" -> old
                else -> null
            }
        }

    @Test fun mergedBuilderWinsEvenWhenTheOldClassStillExists() {
        val (layout, method) = resolve(NewBuilder::class.java, Unrelated::class.java)
        assertEquals(NewBuilder::class.java, method.declaringClass)
        assertEquals(3, method.parameterCount)
        assertEquals("com.oplus.systemui.plugins.r8.cp", layout.gradientClass(true))
        assertEquals("com.oplus.systemui.plugins.r8.b50", layout.blurOwner(true))
        assertEquals("v", layout.instantBind)
        assertEquals("o", layout.configMethod)
        // t(int) and F are native lighting controls on this plugin.
        assertEquals("s", layout.backgroundFlag)
        assertEquals("G", layout.backgroundField)
    }

    @Test fun oldBuildersRemainSupportedWithAndWithoutAnOverlay() {
        val (layout, builder) = resolve(null, OldWithOverlay::class.java)
        assertEquals(3, builder.parameterCount)
        assertEquals("t", layout.backgroundFlag)
        assertEquals("F", layout.backgroundField)
        assertEquals("p", layout.configMethod)
        assertEquals("u", layout.instantBind)
        assertEquals(2, resolve(null, OldBuilder::class.java, null).second.parameterCount)
        assertEquals(2, resolve(Unrelated::class.java, OldBuilder::class.java).second.parameterCount)
    }

    @Test(expected = NoSuchMethodException::class)
    fun unrelatedOrMissingTargetsNeverAuthorizeClearingTemplates() {
        resolve(Unrelated::class.java, Unrelated::class.java)
    }

    private class Card
    private class Mode
    private class Proxy
    private class OldManager {
        fun headsupCardMotionMixConfig(card: Card, mode: Mode) = mode
    }
    private class NewManager {
        fun headsupCardMotionMixConfig(card: Card, mode: Mode, proxy: Proxy?) = proxy
        fun headsupCardMotionMixConfig(card: Card, mode: Mode): Nothing = error("Missing row progress")
    }

    private fun binding(manager: Any) =
        FluidCloudMotionMix(manager.javaClass, Card::class.java, Mode::class.java, Proxy::class.java)

    @Test fun usesCurrentProxyForProgressAndNullForFirstCreation() {
        val manager = NewManager()
        val mix = binding(manager)
        val proxy = Proxy()
        val writes = mutableListOf<Any?>()
        mix.apply(manager, Card(), Mode(), null) { writes.add(it) }
        mix.apply(manager, Card(), Mode(), proxy) { writes.add(it) }
        assertEquals(listOf(null, proxy), writes)
    }

    @Test fun oldMotionSignatureAndMissingOptionalMotionPreserveStaticRendering() {
        val old = OldManager()
        val mode = Mode()
        val writes = mutableListOf<Any?>()
        binding(old).apply(old, Card(), mode, Proxy()) { writes.add(it) }
        binding(Any()).apply(Any(), Card(), mode, Proxy()) { writes.add(it) }
        assertEquals(listOf(mode), writes)
    }
}

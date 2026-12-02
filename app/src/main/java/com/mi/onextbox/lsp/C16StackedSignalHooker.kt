package com.mi.onextbox.lsp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import dalvik.system.InMemoryDexClassLoader
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.WeakHashMap
import java.util.concurrent.Executor

/** Only the Compose ABI/model boundary is adapted; drawing lives in the C16 donor dex. */
internal object C16StackedSignalHooker {
    private const val TAG = "ONextBox-C16Signal"
    private const val PREFIX = "com.android.systemui.statusbar.pipeline.shared.ui.composable."
    private const val STRATEGY = PREFIX + "OplusStackedMobileIconLayoutStrategy"
    private const val OWNER = "systemui:c16-stacked-signal"

    fun hook(loader: ClassLoader) {
        val scopes = SignalScopes(loader)
        // This key also covers the old participant when its generation permits retirement.
        HotReloadLifecycle.register("c16-signal-state", capture = scopes::capture, restore = scopes::restore)
        val callers = lazy { deoptimizeCallers(loader) }
        SystemUiHookActivation.installReversible(
            OWNER, setOf(C16StackedSignalSettings.KEY), C16StackedSignalSettings::enabledXposed,
            legacyTarget = { it.declaringClass.name == STRATEGY && it.name.startsWith("SignalIcon-") && it.parameterCount == 7 },
        ) { late ->
            runCatching {
                val method = HostClassLookup.load(STRATEGY, false, loader).declaredMethods.single {
                    it.name.startsWith("SignalIcon-") && it.parameterCount == 7
                }
                val renderer = Adapter(loader, scopes)
                HotReloadLifecycle.register("$OWNER:renderer", detach = renderer::detach,
                    restore = { renderer.resume() }, resumeAfterRejection = { scopes.invalidateKnown() })
                ModernHookRegistry.installFastMigrating("c16-stacked-signal", method, 0, XposedInterface.Hooker { chain ->
                    val args = chain.args
                    val composer = args[5] ?: return@Hooker chain.proceed()
                    try {
                        // Subscribe the existing native caller so Compose re-enters the strategy
                        // with fresh models. No module restart callback is handed to the host.
                        if (!renderer.observe(composer)) return@Hooker chain.proceed()
                        val drawing = renderer.drawing() ?: return@Hooker chain.proceed()
                        renderer.draw(drawing, args, composer)
                        null
                    } catch (error: InvocationTargetException) {
                        // Never replay native content after entering a real composition group.
                        throw error.targetException
                    }
                })
                callers.value
                if (late) HotReloadLifecycle.afterCommit { scopes.refreshExistingIcon() }
                HookLog.i(TAG, "C16 donor adapter installed for the dual-SIM stacked branch")
                HookEvidence.report("stacked_signal", "installed")
            }.onFailure {
                HookEvidence.report("stacked_signal", "unavailable")
                HookLog.w(TAG, "Stacked entry unavailable", it)
            }.getOrThrow()
        }
    }

    private fun deoptimizeCallers(loader: ClassLoader) {
        val module = ModernHookRuntime.requireModule()
        listOf("DefaultStackedMobileIconLayoutStrategy", "BigTypeStackedMobileIconLayoutStrategy",
            "TigoFiveGStackedMobileIconLayoutStrategy", "OplusStackedMobileIconLayoutStrategy\$ComposeDefaultImpls")
            .forEach { name ->
                runCatching {
                    HostClassLookup.load(PREFIX + name, false, loader).declaredMethods
                        .filter { it.name.startsWith("SignalIcon") || it.name == "StackedMobileIcon" }
                        .forEach { module.deoptimize(it) }
                }.onFailure { HookLog.w(TAG, "Could not deoptimize stacked caller $name", it) }
            }
    }

    internal class SignalScopes(private val loader: ClassLoader) {
        private class Operations(val invalidate: Method, val valid: Method?)
        private val known = WeakHashMap<Any, Operations>()
        private val operations = HashMap<Class<*>, Operations?>()

        fun remember(scope: Any): Boolean = synchronized(known) {
            if (scope in known) return true
            val type = scope.javaClass
            if (type !in operations) {
                // On C17 R8 removed invalidate() from the interface; the concrete native
                // RecomposeScopeImpl still exposes invalidate() and getValid().
                operations[type] = runCatching {
                    Operations(type.getMethod("invalidate").apply { isAccessible = true },
                        type.methods.firstOrNull { it.name == "getValid" && it.parameterCount == 0 }
                            ?.apply { isAccessible = true })
                }.getOrNull()
            }
            known[scope] = operations[type] ?: return false
            true
        }
        // An empty Kotlin singleton is module-loaded. Always export a bootstrap container.
        fun capture(): List<Any> = synchronized(known) { ArrayList(known.keys) }
        fun restore(saved: Any?) {
            (saved as? List<*>)?.filterNotNull()?.forEach(::remember)
            invalidateKnown()
        }

        fun invalidateKnown(): Boolean {
            val scopes = synchronized(known) { known.entries.map { it.key to it.value } }
            var refreshed = false
            for ((scope, methods) in scopes) runCatching {
                if (methods.valid?.invoke(scope) == false) {
                    synchronized(known) { known.remove(scope) }
                } else {
                    methods.invalidate.invoke(scope)
                    refreshed = true
                }
            }.onFailure { HookLog.w(TAG, "Could not invalidate native signal scope", it) }
            return refreshed
        }

        fun refreshExistingIcon() {
            if (invalidateKnown()) return
            // On the first live enable no SignalIcon callback has ever run. Restart just
            // the ComposeView in the dedicated native stacked slot, if the ROM exposes it.
            runCatching {
                val viewType = HostClassLookup.load("androidx.compose.ui.platform.ComposeView", false, loader)
                val displayable = HostClassLookup.load("com.android.systemui.statusbar.StatusIconDisplayable", false, loader)
                val slot = displayable.getMethod("getSlot")
                val dispose = viewType.getMethod("disposeComposition")
                SystemUiWindowViews.find(loader) { view ->
                    viewType.isInstance(view) && view.isAttachedToWindow &&
                        generateSequence(view) { it.parent as? View }.any { parent ->
                            displayable.isInstance(parent) && slot.invoke(parent) == "stacked_mobile"
                        }
                }.forEach { dispose.invoke(it) } // AbstractComposeView recreates its content on measurement.
            }.onFailure { HookLog.d(TAG, "Waiting for the next native stacked signal update") }
        }
    }

    private class Adapter(private val loader: ClassLoader, private val scopes: SignalScopes) {
        private fun type(name: String) = HostClassLookup.load(name, false, loader)
        private val composerType = type("androidx.compose.runtime.Composer")
        private val nativeScope = composerType.getMethod("getRecomposeScope")
        private val recordUsed = composerType.getMethod("recordUsed", type("androidx.compose.runtime.RecomposeScope"))
        private val group = if (composerType.methods.any { it.name == "startReplaceGroup" }) "ReplaceGroup" else "ReplaceableGroup"
        private val start = composerType.getMethod("start$group", Int::class.javaPrimitiveType)
        private val end = composerType.getMethod("end$group")
        private val main = Handler(Looper.getMainLooper())
        private val owner = checkNotNull(HookActivationScope.current)
        private val ready = Runnable {
            HotReloadLifecycle.withHook({}, {
                if (owner.active && C16StackedSignalSettings.enabledXposed()) scopes.invalidateKnown()
            })
        }
        private fun newDonor() = C16SignalDonor(
            Executor { task -> Thread(task, "ONextBox-C16Signal").apply { isDaemon = true }.start() },
            { Drawing(loader) },
        ) { error ->
            if (error == null) main.post(ready)
            else {
                HookEvidence.report("stacked_signal", "unavailable")
                HookLog.w(TAG, "Donor unavailable; retaining stock drawing", error)
            }
        }
        @Volatile private var donor = newDonor()

        fun observe(composer: Any): Boolean {
            val scope = nativeScope.invoke(composer) ?: return false
            if (!scopes.remember(scope)) return false
            recordUsed.invoke(composer, scope)
            return true
        }

        fun drawing() = donor.getOrPrepare()

        fun draw(drawing: Drawing, args: List<Any?>, composer: Any) {
            start.invoke(composer, 0x4f4e1637)
            drawing.render(args, composer)
            end.invoke(composer)
        }

        fun detach() {
            donor.close()
            main.removeCallbacks(ready)
            if (!HotReloadLifecycle.isRetiring) scopes.invalidateKnown()
        }

        fun resume() {
            if (donor.closed) donor = newDonor()
        }
    }

    private class Drawing(private val loader: ClassLoader) {
        private fun type(name: String) = HostClassLookup.load(name, false, loader)
        private val context = HostClassLookup.load("android.app.ActivityThread").getMethod("currentApplication")
            .invoke(null) as Context
        private val donor = InMemoryDexClassLoader(ByteBuffer.wrap(
            context.createPackageContext("com.mi.onextbox", 0).assets.open("c16-stacked-signal.dex").use { it.readBytes() }), loader)
        private fun port(name: String) = HostClassLookup.load("com.mi.onextbox.port.c16.$name", true, donor)
        private val four = port("FourBarsDimensions").getField("INSTANCE").get(null)
        private val five = port("FiveBarsDimensions").getField("INSTANCE").get(null)
        private val dimensions = port("StackedMobileIconDimensions")
        private val width = port("BarsDependentDimensions").getMethod("getTotalWidth-XSAIIZE")
        private val height = dimensions.getField("IconHeightSp").getLong(null)
        private val iconSpacing = dimensions.getField("IconSpacingSp").getLong(null)
        private val callback = port("StackedMobileIconKt\$StackedMobileIcon\$3\$1")
            .declaredConstructors.single().apply { isAccessible = true }
        private val dualType = type("com.android.systemui.statusbar.pipeline.mobile.ui.model.DualSim")
        private val primary = dualType.getMethod("getPrimary")
        private val secondary = dualType.getMethod("getSecondary")
        private val cellType = primary.returnType
        private val levels = cellType.getMethod("getNumberOfLevels")
        private val composerType = type("androidx.compose.runtime.Composer")
        private val consume = composerType.getMethod("consume", type("androidx.compose.runtime.CompositionLocal"))
        private val densityLocal = type("androidx.compose.ui.platform.CompositionLocalsKt").getMethod("getLocalDensity").invoke(null)
        private val toDp = type("androidx.compose.ui.unit.FontScaling").getMethod("toDp-GaN1DYA", Long::class.javaPrimitiveType)
        private val modifierType = type("androidx.compose.ui.Modifier")
        private val rowScope = type("androidx.compose.foundation.layout.RowScopeInstance")
            .getField("INSTANCE").get(null)
        private val alignInRow = type("androidx.compose.foundation.layout.RowScope").getMethod("align",
            modifierType, type("androidx.compose.ui.Alignment\$Vertical"))
        private val centerVertically = type("androidx.compose.ui.Alignment\$Companion")
            .getMethod("getCenterVertically")
            .invoke(type("androidx.compose.ui.Alignment").getField("Companion").get(null))
        private val size = type("androidx.compose.foundation.layout.SizeKt").getMethod("size-VpY3zN4",
            modifierType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        private val horizontalPadding = type("androidx.compose.foundation.layout.PaddingKt").getMethod("padding-VpY3zN4",
            modifierType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        private val canvas = type("androidx.compose.foundation.CanvasKt").getMethod("Canvas", modifierType,
            type("kotlin.jvm.functions.Function1"), composerType, Int::class.javaPrimitiveType)
        private var reported = false
        init { preflight() }

        fun render(args: List<Any?>, composer: Any) {
            val dual = args[0]!!
            val bars = maxOf(levels.invoke(primary.invoke(dual)) as Int, levels.invoke(secondary.invoke(dual)) as Int) - 1
            val dims = if (bars == 5) five else four
            val density = consume.invoke(composer, densityLocal)
            // C17's stacked Row defaults to Bottom, while big network-type text has
            // its own CenterVertically parent data. Give the shorter C16 Canvas the
            // same alignment so revealing 4G/5G text cannot pin it to the row bottom.
            // Keep the caller's horizontal padding and the donor's original size.
            val aligned = alignInRow.invoke(rowScope, args[4], centerVertically)
            // C16's outer Row supplied spacing separately from its drawing bounds.
            // Reuse that 2sp separation around this transplanted child, retaining
            // C17's group padding instead of copying the whole C16 group's 4sp inset.
            // Padding MUST precede size: otherwise it shrinks the donor Canvas.
            val spaced = horizontalPadding.invoke(null, aligned, toDp.invoke(density, iconSpacing), 0f)
            val modifier = size.invoke(null, spaced, toDp.invoke(density, width.invoke(dims)), toDp.invoke(density, height))
            canvas.invoke(null, modifier, callback.newInstance(dims, bars, dual, args[2]), composer, 0)
            if (!reported) {
                reported = true
                HookEvidence.report("stacked_signal", "observed")
                HookLog.i(TAG, "C16 original drawing active: $bars bars, dual SIM; donor dex ABI preflight passed")
            }
        }

        private fun preflight() {
            val scopeType = type("androidx.compose.ui.graphics.drawscope.CanvasDrawScope")
            val scope = scopeType.getConstructor().newInstance()
            val draw = scopeType.declaredMethods.single { it.name == "draw-yzxVdVo" }
            val density = type("androidx.compose.ui.unit.DensityImpl")
                .getConstructor(Float::class.javaPrimitiveType, Float::class.javaPrimitiveType).newInstance(3f, 1f)
            val direction = type("androidx.compose.ui.unit.LayoutDirection").getField("Ltr").get(null)
            val hostCanvasType = type("androidx.compose.ui.graphics.AndroidCanvas")
            val hostCanvas = hostCanvasType.getConstructor().newInstance()
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            try {
                hostCanvasType.getDeclaredField("internalCanvas").apply { isAccessible = true }.set(hostCanvas, Canvas(bitmap))
                val packedSize = (96f.toRawBits().toLong() shl 32) or (96f.toRawBits().toLong() and 0xffffffffL)
                val cell = cellType.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                val dual = dualType.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, cellType, cellType)
                for (count in 4..5) for (level in 0..count) for (warning in listOf(false, true)) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    val model = dual.newInstance(1, 2, cell.newInstance(level, count + 1, warning, false),
                        cell.newInstance(count - level, count + 1, warning, false))
                    draw.invoke(scope, density, direction, hostCanvas, packedSize,
                        callback.newInstance(if (count == 5) five else four, count, model, -0x100000000L))
                }
                HookLog.i(TAG, "Donor preflight passed: four/five bars, every level, exclamation paths")
            } finally { bitmap.recycle() }
        }
    }
}

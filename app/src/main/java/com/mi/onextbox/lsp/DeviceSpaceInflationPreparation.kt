package com.mi.onextbox.lsp

import android.os.Bundle
import android.os.Looper
import android.os.MessageQueue
import android.os.Process
import android.os.Trace
import android.view.ViewGroup
import android.widget.LinearLayout
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

internal object DeviceSpaceInflationPreparation {
    private const val KEY = "systemui:device-space-native-inflation"
    private const val SDK = "com.oplus.deviceplugin.sdk"
    private const val CARD = "$SDK.ui.view.separatecardview"
    private const val BATTERY = "$SDK.ui.view.progressbar"
    private val viewTypes = listOf(
        "$SDK.ui.view.CustomConstraintLayout", "$CARD.SquareDeviceCardView", "$CARD.SquareEntranceCardView",
        "$CARD.RectangleDeviceCardView", "$CARD.RectangleEntranceCardView", "$CARD.NoDeviceEntranceCardView",
        "$BATTERY.BatteryCircularProgressLayout", "$BATTERY.TotalBatteryHorizontalProgressLayout",
        "$SDK.entity.PanelInfo", "$SDK.entity.PanelState",
    )
    @Volatile private var linkedLoader: ClassLoader? = null

    fun install(loader: ClassLoader) {
        val keys = setOf(SoftLightGlassSettings.ENABLED, SoftLightGlassSettings.CUSTOM, SoftLightGlassSettings.SELECTION)
        SystemUiHookActivation.installReversible(KEY, keys, enabled = SoftLightGlassSettings::controlGlassEnabledXposed) { late ->
            var hostLoader = HotReloadLifecycle.restoredState("$KEY:loader") as? ClassLoader
            HotReloadLifecycle.register("$KEY:loader", capture = { hostLoader })
            val serviceName = "$SDK.SysUiPluginService"
            val service = hostLoader?.let { ModernReflect.findClassIfExists(serviceName, it) }
                ?: ModernReflect.findClassIfExists(serviceName, loader)
            if (service != null) {
                hostLoader = service.classLoader ?: loader
                installSdk(service, checkNotNull(hostLoader))
            } else if (late) {
                // If the plugin lives in its own split, an attached card knows the loader that created it.
                HotReloadLifecycle.afterCommit {
                    val actual = SystemUiWindowViews.find(loader) { it.javaClass.name in viewTypes }
                        .firstNotNullOfOrNull { view ->
                            view.javaClass.classLoader?.let { ModernReflect.findClassIfExists(serviceName, it) }
                        } ?: return@afterCommit
                    hostLoader = actual.classLoader ?: return@afterCommit
                    installSdk(actual, checkNotNull(hostLoader))
                }
            }
        }
    }

    private fun installSdk(service: Class<*>, loader: ClassLoader) {
        val span = ModernReflect.findClassIfExists("com.android.systemui.plugins.qs.SpanSizeInPlugin", loader) ?: return
        val platform = ModernReflect.findClassIfExists("$SDK.utils.PlatformUtils", loader) ?: return
        val create = runCatching { service.getDeclaredMethod("onCreateView", ViewGroup::class.java, span, Bundle::class.java) }
            .getOrNull()?.takeIf { it.returnType == Void.TYPE } ?: return
        val color = runCatching { platform.getDeclaredMethod("getSystemUIColor", String::class.java, Float::class.javaPrimitiveType) }
            .getOrNull()?.takeIf { Modifier.isStatic(it.modifiers) && it.returnType == Int::class.javaObjectType } ?: return
        val palette = ThreadLocal<DeviceSpaceInflationColors>()
        val panelStarted = AtomicBoolean()
        // The retired DeviceSpaceLayoutWarmup owned slot zero on exactly this service method.
        ModernHookRegistry.installFastMigrating("$KEY:create", create, 0) { chain ->
            if (Looper.myLooper() !== Looper.getMainLooper()) return@installFastMigrating chain.proceed()
            val previous = palette.get()
            if ((chain.getArg(2) as? Bundle)?.getInt("device_mode_key", -1) != 1) {
                if (previous == null) return@installFastMigrating chain.proceed()
                palette.remove()
                return@installFastMigrating try { chain.proceed() } finally { palette.set(previous) }
            }
            panelStarted.set(true)
            palette.during("ONextBox DeviceSpace native create", "ONextBox DeviceSpace color reuses") { chain.proceed() }
        }
        ModernHookRegistry.installFast("$KEY:color", color) { chain ->
            val colors = palette.get() ?: return@installFast chain.proceed()
            colors.resolve(chain.getArg(0) as? String, chain.getArg(1) as? Float) { chain.proceed() }
        }
        installRowBind(loader, palette)
        linkWhenIdle(loader, panelStarted)
    }

    private fun installRowBind(loader: ClassLoader, palette: ThreadLocal<DeviceSpaceInflationColors>) {
        val adapter = ModernReflect.findClassIfExists("$SDK.ui.adapter.d", loader) ?: return
        val holder = ModernReflect.findClassIfExists("$SDK.ui.adapter.b", loader) ?: return
        val method = runCatching { adapter.getDeclaredMethod("onBindViewHolder", holder, Int::class.javaPrimitiveType) }
            .getOrNull()?.takeIf { it.returnType == Void.TYPE && !it.isBridge } ?: return
        val row = runCatching { holder.getDeclaredField("a") }.getOrNull()?.takeIf { it.type == LinearLayout::class.java } ?: return
        row.isAccessible = true
        ModernHookRegistry.installFast("$KEY:row-colors", method) { chain ->
            if (palette.get() != null || Looper.myLooper() !== Looper.getMainLooper() ||
                (row.get(chain.getArg(0)) as? LinearLayout)?.childCount != 0) return@installFast chain.proceed()
            palette.during("ONextBox DeviceSpace native row", "ONextBox DeviceSpace row color reuses") { chain.proceed() }
        }
    }

    private inline fun <T> ThreadLocal<DeviceSpaceInflationColors>.during(label: String, counter: String, block: () -> T): T {
        val traced = Trace.isEnabled()
        if (traced) Trace.beginSection(label)
        return try {
            withDeviceSpaceColors { colors ->
                try { block() } finally {
                    if (traced) Trace.setCounter(counter, colors.reuses.toLong())
                }
            }
        } finally { if (traced) Trace.endSection() }
    }

    private fun linkWhenIdle(loader: ClassLoader, panelStarted: AtomicBoolean) {
        if (linkedLoader === loader) return
        val owner = checkNotNull(HookActivationScope.current)
        val queue = Looper.getMainLooper().queue
        fun active() = owner.active && !HotReloadLifecycle.isRetiring && !panelStarted.get()
        val idle = MessageQueue.IdleHandler {
            if (active() && linkedLoader !== loader) Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val traced = Trace.isEnabled()
                if (traced) Trace.beginSection("ONextBox DeviceSpace link classes")
                try {
                    for (name in viewTypes) {
                        val admitted = HotReloadLifecycle.withHook(fallback = { false }) {
                            if (!active()) return@withHook false
                            try {
                                // Resolve through ART only. Native constructors and static initializers run normally.
                                Class.forName(name, false, loader)
                            } catch (_: ClassNotFoundException) {
                                // OEM layouts differ.
                            } catch (_: LinkageError) {
                                // Leave optional dependencies to the real host.
                            }
                            true
                        }
                        if (!admitted) return@Thread
                    }
                    HotReloadLifecycle.withHook(fallback = {}) { if (active()) linkedLoader = loader }
                } finally {
                    if (traced) Trace.endSection()
                }
            }, "ONextBox-device-class-link").apply { isDaemon = true }.start()
            false
        }
        fun schedule() {
            if (active() && linkedLoader !== loader) queue.addIdleHandler(idle)
        }
        HotReloadLifecycle.register("$KEY:idle", detach = { queue.removeIdleHandler(idle) }, resumeAfterRejection = ::schedule)
        HotReloadLifecycle.afterCommit(::schedule)
    }
}

internal inline fun <T> ThreadLocal<DeviceSpaceInflationColors>.withDeviceSpaceColors(block: (DeviceSpaceInflationColors) -> T): T {
    val previous = get()
    val colors = DeviceSpaceInflationColors()
    set(colors)
    return try { block(colors) } finally {
        if (previous == null) remove() else set(previous)
    }
}

/** A palette is local to one synchronous creation, with the original SystemUI context and theme. */
internal class DeviceSpaceInflationColors {
    private val colors = HashMap<String, Int>(8)
    var reuses = 0
        private set

    fun resolve(name: String?, alpha: Float?, native: () -> Any?): Any? {
        if (alpha != 1f || name == null || name !in names) return native()
        colors[name]?.let { reuses++; return it }
        return native().also { if (it is Int) colors[name] = it }
    }

    private companion object {
        val names = setOf("status_bar_qs_tile_icon_color_active", "status_bar_qs_tile_icon_color_inactive",
            "status_qs_device_charging_image_color", "status_qs_device_charging_image_color_under",
            "status_bar_qs_highlight_tile_label_color_active", "status_bar_qs_tile_label_color")
    }
}

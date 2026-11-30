package com.mi.onextbox.lsp

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import java.lang.reflect.AccessibleObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bottom Google search bar extras (ColorOS 17.5.4 / 17.5.5). Always on, no settings.
 *
 * - Google menu: on the Google bar, hide the browser-only "Search settings" item and make
 *   "Customize appearance" open the Google search widget customization (stock overseas way:
 *   the launcher widget host starts the widget configure activity).
 * - No relayout: toggling the bottom bar no longer shows the "reset home layout" warning or re-lays
 *   out the icons. The handling class is obfuscated per build (17.5.4 vt0, 17.5.5 du0), so it is found
 *   at runtime by its method shape.
 * - Keep size: stock slightly scales the bar's widget content down; keep it at full size.
 */
internal object LauncherSearchBar {
    private const val TAG = "LauncherSearchBar"
    private const val GOOGLE_PKG = "com.google.android.googlequicksearchbox"
    private const val SHORTCUT = "com.android.launcher3.popup.OplusBaseSystemShortcut$"
    private val FLOAT = Float::class.javaPrimitiveType!!
    private val INT = Int::class.javaPrimitiveType!!
    private val BOOL = Boolean::class.javaPrimitiveType!!

    fun hook(loader: ClassLoader, apkPath: String) {
        runCatching { hookMenu(loader) }.onFailure { HookLog.w(TAG, "Search bar menu unavailable", it) }
        runCatching { hookKeepSize(loader) }.onFailure { HookLog.w(TAG, "Search bar size unavailable", it) }
        // Scanning class names is slow; do it off the launcher start path (only used when the switch is toggled).
        Thread({
            runCatching { hookNoRelayout(loader, apkPath) }
                .onFailure { HookLog.w(TAG, "Search bar relayout guard unavailable", it) }
        }, "OnextboxQsbScan").start()
    }

    private fun <T : AccessibleObject> T.open(): T = apply { isAccessible = true }

    private fun field(type: Class<*>, name: String): Field {
        var c: Class<*>? = type
        while (c != null) {
            val k: Class<*> = c
            val f = k.declaredFields.firstOrNull { it.name == name }
            if (f != null) return f.open()
            c = k.superclass
        }
        throw NoSuchFieldException(name)
    }

    private fun call(target: Any, name: String): Any? {
        var c: Class<*>? = target.javaClass
        while (c != null) {
            val k: Class<*> = c
            val m = k.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }
            if (m != null) return m.open().invoke(target)
            c = k.superclass
        }
        throw NoSuchMethodException(name)
    }

    private fun isBottomBar(v: View): Boolean {
        var p = v.parent
        while (p is View) {
            if (p.javaClass.name.endsWith("BottomSearchBoxContainerView")) return true
            p = p.parent
        }
        return false
    }

    // ───────────── Google menu ─────────────
    private fun isGoogleItem(shortcut: Any): Boolean = runCatching {
        val info = field(shortcut.javaClass, "mItemInfo").get(shortcut) ?: return false
        (call(info, "getTargetComponent") as? ComponentName)?.packageName == GOOGLE_PKG
    }.getOrDefault(false)

    private fun hookMenu(loader: ClassLoader) {
        val setting = loader.loadClass(SHORTCUT + "CustomizeSearchBoxAppearanceSetting")
        ModernHookRegistry.installFast("$TAG:hideSetting", setting.getDeclaredMethod("isEnabled")) { chain ->
            val result = chain.proceed()
            if (result == true && isGoogleItem(chain.thisObject!!)) false
            else result
        }
        val appearance = loader.loadClass(SHORTCUT + "CustomizeSearchBoxAppearance")
        ModernHookRegistry.installFast("$TAG:customize", appearance.getDeclaredMethod("onClick", View::class.java)) { chain ->
            val self = chain.thisObject ?: return@installFast chain.proceed()
            if (!isGoogleItem(self)) return@installFast chain.proceed()
            val opened = runCatching {
                val launcher = field(self.javaClass, "mTarget").get(self) as? Activity ?: return@runCatching false
                val info = field(self.javaClass, "mItemInfo").get(self) ?: return@runCatching false
                openCustomize(launcher, field(info.javaClass, "appWidgetId").getInt(info))
            }.getOrDefault(false)
            if (!opened) return@installFast chain.proceed()
            runCatching {
                loader.loadClass("com.android.launcher3.popup.PopupMenuManager")
                    .getMethod("closeOpenContainerCompat").invoke(null)
            }
            null
        }
    }

    /** Google search widget customization — the stock overseas settings screen does the same. */
    private fun openCustomize(launcher: Activity, id: Int): Boolean {
        if (id == -1) return false
        return runCatching {
            val info = AppWidgetManager.getInstance(launcher).getAppWidgetInfo(id)
            if (info?.configure == null) return@runCatching false
            val host = call(launcher, "getAppWidgetHost") as AppWidgetHost
            host.startAppWidgetConfigureActivityForResult(launcher, id, Intent.FLAG_ACTIVITY_NEW_TASK, 13, null as Bundle?)
            true
        }.onFailure { HookLog.w(TAG, "Google customize failed", it) }.getOrDefault(false)
    }

    // ───────────── keep size ─────────────
    private fun hookKeepSize(loader: ClassLoader) {
        val host = loader.loadClass("com.android.launcher3.widget.CustomLauncherAppWidgetHostView")
        ModernHookRegistry.installFast("$TAG:childScale", host.getDeclaredMethod("setChildScale", FLOAT, FLOAT)) { chain ->
            val view = chain.thisObject as? View
            if (view == null || !isBottomBar(view)) return@installFast chain.proceed()
            chain.proceed(arrayOf(1f, 1f))
        }
        ModernHookRegistry.installFast("$TAG:layout",
            host.getDeclaredMethod("onLayout", BOOL, INT, INT, INT, INT)) { chain ->
            val result = chain.proceed()
            val view = chain.thisObject as? View
            if (view != null && isBottomBar(view)) {
                runCatching {
                    field(host, "mChildScaleX").set(view, 1f)
                    field(host, "mChildScaleY").set(view, 1f)
                }
                (view as? ViewGroup)?.takeIf { it.childCount > 0 }?.getChildAt(0)?.apply {
                    scaleX = 1f
                    scaleY = 1f
                }
            }
            result
        }
    }

    // ───────────── no relayout ─────────────
    @Suppress("DEPRECATION")
    private fun hookNoRelayout(loader: ClassLoader, apkPath: String) {
        val launcher = loader.loadClass("com.android.launcher3.Launcher")
        val dex = dalvik.system.DexFile(apkPath)
        var found: Class<*>? = null
        try {
            found = dex.entries().asSequence()
                .filter { it.indexOf('.') < 0 && it.length <= 4 } // short names in the default package
                .mapNotNull { runCatching { Class.forName(it, false, loader) }.getOrNull() }
                .firstOrNull { looksLikeCompat(it, launcher) }
        } finally {
            dex.close()
        }
        val compat = found
        if (compat == null) {
            HookLog.w(TAG, "BottomSearchCompat not found")
            return
        }
        for (m in compat.declaredMethods) {
            val p = m.parameterTypes
            val static = Modifier.isStatic(m.modifiers)
            when {
                // Re-lays out the home rows for the bar → skip.
                !static && p.size == 1 && p[0] == launcher && m.returnType == Void.TYPE ->
                    ModernHookRegistry.installFast("$TAG:relayout", m) { chain ->
                        null
                    }
                // "Reset layout" warning needed? (same shape as "bar in use", told apart by name — o in 17.5.4/17.5.5)
                static && m.name == "o" && p.size == 1 && p[0] == Context::class.java && m.returnType == BOOL ->
                    ModernHookRegistry.installFast("$TAG:needAlert", m) { chain ->
                        false
                    }
                // Schedules the warning → skip.
                static && p.size == 2 && p[0] == Context::class.java && p[1] == BOOL && m.returnType == Void.TYPE ->
                    ModernHookRegistry.installFast("$TAG:setAlert", m) { chain ->
                        null
                    }
            }
        }
        runCatching { (compat.getDeclaredField("r").open().get(null) as? AtomicBoolean)?.set(false) }
        HookLog.i(TAG, "Relayout guard installed on ${compat.name}")
    }

    private fun looksLikeCompat(c: Class<*>, launcher: Class<*>): Boolean = runCatching {
        val statics = c.declaredFields.filter { Modifier.isStatic(it.modifiers) }
        if (statics.none { it.type == c } || statics.count { it.type == AtomicBoolean::class.java } < 2) return false
        val ms = c.declaredMethods
        fun has(pred: (Method) -> Boolean) = ms.any(pred)
        has { it.name == "getLogTag" && it.parameterTypes.isEmpty() && it.returnType == String::class.java } &&
            has { !Modifier.isStatic(it.modifiers) && it.parameterTypes.contentEquals(arrayOf(launcher)) && it.returnType == Void.TYPE } &&
            has { Modifier.isStatic(it.modifiers) && it.parameterTypes.contentEquals(arrayOf(Context::class.java)) && it.returnType == BOOL } &&
            has { Modifier.isStatic(it.modifiers) && it.parameterTypes.contentEquals(arrayOf(Context::class.java, BOOL)) && it.returnType == Void.TYPE } &&
            has { it.parameterTypes.contentEquals(arrayOf(ComponentName::class.java)) && it.returnType == BOOL }
    }.getOrDefault(false)
}

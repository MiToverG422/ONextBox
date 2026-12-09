package com.mi.onextbox.lsp

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadHookIds
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_READY_KEY
import com.mi.onextbox.lsp.compat.MODERN_PREFERENCES_REVISION_KEY
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Independently owns the three Control Center visibility groups and their native view state. */
internal object SystemUiControlCenterHooks {
    private const val EDIT = "systemui_hide_qs_edit"
    private const val SETTINGS = "systemui_hide_qs_settings"
    private const val MORE = "systemui_hide_qs_more"
    private const val CARRIER = "systemui_hide_qs_top_carrier"
    private const val OXYGEN15_ENTRANCE = "com.oplus.systemui.plugins.qs.bottom.OplusQSBottomViewController"
    internal const val ENTRANCE = "com.oplus.systemui.plugins.qs.quickentrance.OplusQSQuickEntranceComponent"
    private const val OXYGEN15_CARRIER = "com.oplus.systemui.qs.widget.OplusQSCarrierText"
    internal const val CARRIER_VIEW = "com.oplus.systemui.qs.widget.OplusSecondCarrierText"
    internal const val CONTROLLER = "com.oplus.systemui.plugins.qs.quickentrance.popupwindow.OplusQSMoreButtonPopupWindowController"
    internal val popups = listOf("com.oplus.systemui.qs.widget.MoreButtonPopupWindow",
        "com.oplus.systemui.plugins.qs.quickentrance.popupwindow.OplusQSMoreButtonPopupWindow")
    private val carrierRefresh = setOf("onAttachedToWindow", "onConfigurationChanged", "onSizeChanged",
        "onWindowFocusChanged", "setMarqueeAllowedByPanel", "updateTextSize\$1")

    internal enum class Group(val key: String, val keys: Set<String>) {
        Menu("systemui:qs-menu", setOf(EDIT, MORE)),
        Entrance("systemui:qs-entrance", setOf(EDIT, SETTINGS, MORE)),
        Carrier("systemui:qs-carrier", setOf(CARRIER));

        fun enabled(): Boolean = when (this) {
            Menu -> LspConfig.isSystemUiHideQsEditEnabledXposed() || LspConfig.isSystemUiHideQsMoreEnabledXposed()
            Entrance -> Menu.enabled() || LspConfig.isSystemUiHideQsSettingsEnabledXposed()
            Carrier -> LspConfig.isSystemUiHideQsTopCarrierEnabledXposed()
        }

        fun owns(owner: String, method: String, constructor: Boolean = false): Boolean = when (this) {
            Menu -> owner in popups && (constructor || method.startsWith("initList") || method.startsWith("show")) ||
                owner == CONTROLLER && !constructor && method in setOf("showEdit", "showPopupWindow")
            Entrance -> owner == ENTRANCE && (constructor || method.startsWith("update") ||
                method == "onViewAttached" || method == "refreshItemViewBackground") ||
                owner == OXYGEN15_ENTRANCE && (constructor || method in setOf("init", "onViewAttached", "updateVisibility"))
            Carrier -> (owner == CARRIER_VIEW || owner == OXYGEN15_CARRIER) && (constructor || method in carrierRefresh || method == "updateEverything")
        }

        fun owns(target: Executable): Boolean = owns(target.declaringClass.name, target.name, target is Constructor<*>)
    }

    fun hook(loader: ClassLoader?, oxygen15: Boolean = false) {
        Group.entries.forEach { group ->
            val settingsMenu = oxygen15 && group == Group.Menu
            val keys = if (settingsMenu) group.keys + SETTINGS else group.keys
            SystemUiHookActivation.installReversible(group.key, keys, {
                group.enabled() || settingsMenu && LspConfig.isSystemUiHideQsSettingsEnabledXposed()
            }, group::owns) { late ->
                Session(group, loader, oxygen15).install(late)
            }
        }
    }

    private class Session(private val group: Group, private val loader: ClassLoader?, private val oxygen15: Boolean) {
        private val state = "${group.key}:views"
        private val main = Handler(Looper.getMainLooper())
        private val owners = WeakHashMap<Any, Boolean>()
        private val visibility = ControlCenterVisibility<View>(
            read = { ControlCenterVisibility.Value(it.visibility, it.alpha) },
            write = { view, value -> view.visibility = value.visibility; view.alpha = value.alpha },
        )
        private var preferences: SharedPreferences? = null
        @Volatile private var active = true
        private var refreshPosted = false
        private val refresh = Runnable {
            refreshPosted = false
            if (active && !HotReloadLifecycle.isRetiring) owners.keys.toList().forEach { owner ->
                apply(owner)
                if (group == Group.Menu) refreshMenu(owner)
            }
        }
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (active && store === preferences && (key == null || key in group.keys ||
                key == MODERN_PREFERENCES_READY_KEY || key == MODERN_PREFERENCES_REVISION_KEY) && !refreshPosted
            ) refreshPosted = main.post(refresh)
        }

        fun install(late: Boolean) {
            val classes = when (group) {
                Group.Menu -> popups + CONTROLLER
                Group.Entrance -> listOf(if (oxygen15) OXYGEN15_ENTRANCE else ENTRANCE)
                Group.Carrier -> listOf(if (oxygen15) OXYGEN15_CARRIER else CARRIER_VIEW)
            }
            classes.mapNotNull { Reflect.findClassIfExists(it, loader) }.forEach { type ->
                // The legacy initList deduplication selected one overload per name.
                val methods = type.declaredMethods.filter(group::owns)
                val selected = methods.filterNot { it.name.startsWith("initList") } +
                    methods.filter { it.name.startsWith("initList") }.distinctBy { it.name }
                selected.forEach(::installTarget)
                type.declaredConstructors.filter(group::owns).forEach(::installTarget)
            }
            HotReloadLifecycle.register(state, capture = { owners.keys.toTypedArray() }, detach = ::detach,
                restore = ::restore, resumeAfterRejection = ::activate)
            HotReloadLifecycle.afterCommit {
                activate()
                if (late && group == Group.Carrier && loader != null) {
                    SystemUiWindowViews.find(loader) { it.javaClass.name in classes }.forEach(::apply)
                }
            }
        }

        private fun installTarget(target: Executable) {
            val callback = object : ModernMethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (group != Group.Menu) return
                    val owner = param.thisObject ?: return
                    if (target.declaringClass.name == CONTROLLER) {
                        if (target.name == "showEdit" && LspConfig.isSystemUiHideQsEditEnabledXposed() ||
                            target.name == "showPopupWindow" && LspConfig.isSystemUiHideQsMoreEnabledXposed()) param.result = null
                    } else if (target is Method) {
                        apply(owner)
                        if (target.name.startsWith("show")) refreshMenu(owner)
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.throwable != null) return
                    val owner = param.thisObject ?: return
                    if (group == Group.Menu) {
                        if (target is Constructor<*>) { apply(owner); refreshMenu(owner) }
                    } else apply(owner)
                }
            }
            // No other adapter hooks these targets. Keep their original per-method slot 0,
            // including after disable/re-enable, so a live old generation remains replaceable.
            val handle = ModernHookBridge.hookMethod(target, callback, HotReloadHookIds.idForSlot(0))
            checkNotNull(HookActivationScope.current).own(handle::unhook)
        }

        private fun activate() {
            active = true
            if (preferences == null) preferences = ModernHookRuntime.remotePreferences("lsp_features")?.also {
                it.registerOnSharedPreferenceChangeListener(listener)
            }
        }

        private fun restore(saved: Any?) {
            activate()
            (saved as? Array<*>)?.filterNotNull()?.forEach { owner ->
                apply(owner)
                if (group == Group.Menu) refreshMenu(owner)
            }
        }

        private fun apply(owner: Any) {
            if (!active || HotReloadLifecycle.isRetiring) return
            owners[owner] = true
            fun field(name: String, hide: Boolean) {
                val view = runCatching { Reflect.getObjectField(owner, name) as? View }.getOrNull() ?: return
                visibility.update(view, hide)
            }
            when (group) {
                Group.Menu -> {
                    if (oxygen15) field("ccSettingView", LspConfig.isSystemUiHideQsSettingsEnabledXposed())
                    field("editButton", LspConfig.isSystemUiHideQsEditEnabledXposed())
                    field("outSwitchView", LspConfig.isSystemUiHideQsMoreEnabledXposed())
                    field("usersView", LspConfig.isSystemUiHideQsMoreEnabledXposed())
                }
                Group.Entrance -> {
                    listOf("editBtn", "editBtnRedDot").forEach { field(it, LspConfig.isSystemUiHideQsEditEnabledXposed()) }
                    listOf("settingsButton", "settingsButtonIcon").forEach { field(it, LspConfig.isSystemUiHideQsSettingsEnabledXposed()) }
                    listOf("moreBtn", "moreBtnIcon", "moreBtnRedDot").forEach { field(it, LspConfig.isSystemUiHideQsMoreEnabledXposed()) }
                }
                Group.Carrier -> (owner as? View)?.let { visibility.update(it, group.enabled()) }
            }
        }

        private fun refreshMenu(owner: Any) {
            runCatching { Reflect.callMethod(owner, "initList") }
                .recoverCatching { Reflect.callMethod(owner, "initList\$1") }
        }

        private fun detach() {
            active = false
            preferences?.unregisterOnSharedPreferenceChangeListener(listener)
            preferences = null
            main.removeCallbacks(refresh)
            refreshPosted = false
            visibility.restoreAll()
            if (group == Group.Menu) owners.keys.toList().forEach(::refreshMenu)
            owners.clear()
        }
    }
}

/** Remember native visibility independently per field; never restore an unrelated host update. */
internal class ControlCenterVisibility<T : Any>(
    private val read: (T) -> Value,
    private val write: (T, Value) -> Unit,
) {
    data class Value(val visibility: Int, val alpha: Float)
    private val native = WeakHashMap<T, Value>()
    private val hidden = Value(8, 0f)

    fun update(target: T, hide: Boolean) {
        val current = read(target)
        if (hide) {
            val previous = native[target]
            native[target] = if (previous == null) current else Value(
                if (current.visibility == hidden.visibility) previous.visibility else current.visibility,
                if (current.alpha == hidden.alpha) previous.alpha else current.alpha,
            )
            if (current != hidden) write(target, hidden)
        } else native.remove(target)?.let { original ->
            write(target, Value(if (current.visibility == hidden.visibility) original.visibility else current.visibility,
                if (current.alpha == hidden.alpha) original.alpha else current.alpha))
        }
    }

    fun restoreAll() { native.keys.toList().forEach { update(it, false) } }
}

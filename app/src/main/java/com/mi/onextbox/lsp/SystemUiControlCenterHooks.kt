package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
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
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Independently owns the Control Center visibility groups and their native view state. */
internal object SystemUiControlCenterHooks {
    private const val EDIT = "systemui_hide_qs_edit"
    private const val SETTINGS = "systemui_hide_qs_settings"
    private const val MORE = "systemui_hide_qs_more"
    private const val CARRIER = "systemui_hide_qs_top_carrier"
    internal const val ENTRANCE = "com.oplus.systemui.plugins.qs.quickentrance.OplusQSQuickEntranceComponent"
    internal const val FOOTER = "com.oplus.systemui.qs.OplusQSFooterImpl"
    internal const val CARRIER_VIEW = "com.oplus.systemui.qs.widget.OplusSecondCarrierText"
    internal const val CONTROLLER = "com.oplus.systemui.plugins.qs.quickentrance.popupwindow.OplusQSMoreButtonPopupWindowController"
    internal val popups = listOf("com.oplus.systemui.qs.widget.MoreButtonPopupWindow",
        "com.oplus.systemui.plugins.qs.quickentrance.popupwindow.OplusQSMoreButtonPopupWindow")
    private val carrierRefresh = setOf("onAttachedToWindow", "onConfigurationChanged", "onSizeChanged",
        "onWindowFocusChanged", "setMarqueeAllowedByPanel", "updateTextSize\$1")

    internal fun editAction(name: String) = name == "showEdit" || name == "showEdit\$1"

    internal enum class Button {
        Edit, Settings, More;

        fun hidden(): Boolean = when (this) {
            Edit -> LspConfig.isSystemUiHideQsEditEnabledXposed()
            Settings -> LspConfig.isSystemUiHideQsSettingsEnabledXposed()
            More -> LspConfig.isSystemUiHideQsMoreEnabledXposed()
        }
    }

    internal enum class Group(val key: String, val keys: Set<String>) {
        Menu("systemui:qs-menu", setOf(EDIT, MORE)),
        Entrance("systemui:qs-entrance", setOf(EDIT, SETTINGS, MORE)),
        Carrier("systemui:qs-carrier", setOf(CARRIER)),
        Footer("systemui:qs-footer", setOf(SETTINGS, MORE));

        fun enabled(): Boolean = when (this) {
            Menu -> LspConfig.isSystemUiHideQsEditEnabledXposed() || LspConfig.isSystemUiHideQsMoreEnabledXposed()
            Entrance -> Menu.enabled() || LspConfig.isSystemUiHideQsSettingsEnabledXposed()
            Carrier -> LspConfig.isSystemUiHideQsTopCarrierEnabledXposed()
            Footer -> Button.Settings.hidden() || Button.More.hidden()
        }

        fun owns(owner: String, method: String, constructor: Boolean = false): Boolean = when (this) {
            Menu -> owner in popups && (constructor || method.startsWith("initList") || method.startsWith("show")) ||
                owner == CONTROLLER && !constructor && (editAction(method) || method == "showPopupWindow")
            Entrance -> owner == ENTRANCE && (constructor || method.startsWith("update") ||
                method == "onViewAttached" || method == "refreshItemViewBackground" || method == "refreshItemViewBackground\$1")
            Footer -> owner == FOOTER && !constructor && (method == "onFinishInflate" || method == "updateUi" ||
                method == "updateResources" || method == "updateResources\$11")
            Carrier -> owner == CARRIER_VIEW && (constructor || method in carrierRefresh || method == "updateEverything")
        }

        // Resolve only once per host class. Some builds have no moreBtn fields on
        // the split panel, and its update methods also run during every expansion.
        fun bindings(type: Class<*>): Map<Field, Button> = buildMap {
            fun bind(button: Button, vararg names: String) {
                for (name in names) {
                    val field = generateSequence(type) { it.superclass }.firstNotNullOfOrNull { owner ->
                        runCatching { owner.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
                    } ?: continue
                    put(field, button)
                }
            }
            when (this@Group) {
                Menu -> {
                    bind(Button.Edit, "editButton")
                    bind(Button.More, "outSwitchView", "usersView")
                }
                Entrance -> {
                    bind(Button.Edit, "editBtn", "editBtnRedDot")
                    // The visual button and the actual click target are separate.
                    bind(Button.Settings, "settingsButton", "settingsButtonIcon", "settingsButtonRemote")
                    bind(Button.More, "moreBtn", "moreBtnIcon", "moreBtnRedDot")
                }
                Footer -> {
                    bind(Button.Settings, "mSettingsButton")
                    bind(Button.More, "mMore")
                }
                Carrier -> Unit
            }
        }

        fun owns(target: Executable): Boolean = owns(target.declaringClass.name, target.name, target is Constructor<*>)
    }

    fun hook(loader: ClassLoader?) {
        Group.entries.forEach { group ->
            SystemUiHookActivation.installReversible(group.key, group.keys, group::enabled, group::owns) { late ->
                Session(group, loader).install(late)
            }
        }
    }

    private class Session(private val group: Group, private val loader: ClassLoader?) {
        private val state = "${group.key}:views"
        private val main = Handler(Looper.getMainLooper())
        private val owners = WeakHashMap<Any, Boolean>()
        private val buttons = mutableMapOf<Class<*>, Map<Field, Button>>()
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
                Group.Entrance -> listOf(ENTRANCE)
                Group.Carrier -> listOf(CARRIER_VIEW)
                Group.Footer -> listOf(FOOTER)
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
                if (late && (group == Group.Carrier || group == Group.Footer) && loader != null) {
                    SystemUiWindowViews.find(loader) { it.javaClass.name in classes }.forEach(::apply)
                }
            }
        }

        private fun installTarget(target: Executable) {
            val callback = HookInterceptor(
                before = fun(param: HookCall) {
                    if (group != Group.Menu) return
                    val owner = param.thisObject ?: return
                    if (target.declaringClass.name == CONTROLLER) {
                        if (editAction(target.name) && LspConfig.isSystemUiHideQsEditEnabledXposed() ||
                            target.name == "showPopupWindow" && LspConfig.isSystemUiHideQsMoreEnabledXposed()) param.result = null
                    } else if (target is Method) {
                        apply(owner)
                        if (target.name.startsWith("show")) refreshMenu(owner)
                    }
                },
                after = fun(param: HookCall) {
                    if (param.throwable != null) return
                    val owner = param.thisObject ?: return
                    if (group == Group.Menu) {
                        if (target is Constructor<*>) { apply(owner); refreshMenu(owner) }
                    } else apply(owner)
                },
            )
            // No other adapter hooks these targets. Keep their original per-method slot 0,
            // including after disable/re-enable, so a live old generation remains replaceable.
            val handle = ModernHookBridge.hookMethodFast(target, HotReloadHookIds.idForSlot(0), callback)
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
            if (group == Group.Carrier) {
                (owner as? View)?.let { visibility.update(it, group.enabled()) }
                return
            }
            val fields = buttons.getOrPut(owner.javaClass) { group.bindings(owner.javaClass) }
            fields.forEach { (field, button) ->
                val view = runCatching { field.get(owner) as? View }.getOrNull() ?: return@forEach
                visibility.update(view, button.hidden())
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

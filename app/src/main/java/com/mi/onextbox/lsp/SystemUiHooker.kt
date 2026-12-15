package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

// These hooks execute only inside Android 16+ SystemUI. The module app's minSdk is not the host API.
@SuppressLint("NewApi", "StaticFieldLeak")
object SystemUiHooker {
    private const val TAG = "ONextBox-LSP"
    private const val SYSTEM_UI_RESOURCE_PACKAGE = "com.android.systemui"
    private const val ALWAYS_SHOW_DATA_RAT_ICON_RESOURCE = "always_show_data_rat_icon_bool"
    private const val APP_FEATURE_PROVIDER_CLASS =
        "com.oplus.coreapp.appfeature.AppFeatureProviderUtils"
    private const val ORIGIN_NOTIFICATION_BEHAVIOR_FEATURE =
        "com.android.systemui.origin_notification_behavior"
    private const val FEATURE_OPTION_CLASS =
        "com.oplusos.systemui.common.feature.FeatureOption"
    private const val NOTIFICATION_SORT_EX_IMPL_CLASS =
        "com.oplus.systemui.notification.sort.NotificationSortExImpl"
    private const val THEME_OVERLAY_CONTROLLER_CLASS =
        "com.android.systemui.theme.ThemeOverlayController"
    private const val FRAMEWORK_THEME_STYLE_CLASS = "android.content.theming.ThemeStyle"
    private const val MONET_DYNAMIC_SCHEME_CLASS =
        "com.google.ux.material.libmonet.dynamiccolor.DynamicScheme"
    private const val MONET_SPEC_VERSION_CLASS =
        "com.google.ux.material.libmonet.dynamiccolor.ColorSpec\$SpecVersion"
    private const val OPLUS_NODE_SPEC_BUILDER_EX_IMPL_CLASS =
        "com.oplus.systemui.statusbar.notification.collection.render.OplusNodeSpecBuilderExImpl"
    private const val OS17_MOBILE_BINDING_CLASS =
        "com.oplus.systemui.statusbar.pipeline.mobile.ui.view.OplusStatusBarMobileViewBinder\$Os17Binding"
    private const val LEGACY_OS16_MOBILE_BINDING_CLASS =
        "com.oplus.systemui.statusbar.pipeline.mobile.ui.view.LegacyOplusStatusBarMobileViewBinder\$Os16Binding"
    private const val BIG_TYPE_MOBILE_BINDER_LEGACY_CLASS =
        "com.oplus.systemui.statusbar.pipeline.mobile.ui.view.BigTypeStatusBarMobileViewBinderLegacy"
    private const val STACKED_MOBILE_ICON_VIEW_MODEL_CLASS =
        "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModelImpl"
    private const val OPLUS_STACKED_MOBILE_ICON_VIEW_MODEL_CLASS =
        "com.oplus.systemui.statusbar.pipeline.ui.viewmodel.OplusStackedMobileIconViewModelImpl"
    private const val OPLUS_MOBILE_BINDING_CLASS =
        "com.oplus.systemui.statusbar.pipeline.mobile.ui.view.AbstractOplusStatusBarMobileViewBinder\$Binding"
    private const val WIFI_VIEW_BINDER_CLASS =
        "com.android.systemui.statusbar.pipeline.wifi.ui.binder.WifiViewBinder"
    private const val OPLUS_WIFI_SIGNAL_EX_IMPL_CLASS =
        "com.oplus.systemui.statusbar.pipeline.OplusWifiSignalExImpl"
    private const val GLOBAL_ACTIONS_IMPL_CLASS =
        "com.android.systemui.globalactions.GlobalActionsImpl"
    private const val GLOBAL_ACTIONS_DIALOG_LITE_CLASS =
        "com.android.systemui.globalactions.GlobalActionsDialogLite"
    private val NATIVE_POWER_MENU_PROVIDER_HOLDER_CLASSES = arrayOf(
        "com.android.systemui.qs.footer.ui.viewmodel.FooterActionsViewModel\$Factory",
        "com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel",
    )
    private const val MOBILE_ROAMING_SPACE_VIEW_ID = 0x7f0a0889
    private const val MOBILE_ROAMING_TEXT_VIEW_ID = 0x7f0a088a
    private const val HIDE_MOBILE_ROAMING = "systemui:hide-mobile-roaming"
    private val internationalNetworkDisplayApplied = AtomicBoolean(false)
    private val internationalNotificationStyleApplied = AtomicBoolean(false)
    private val tonalSpotStyleApplied = AtomicBoolean(false)
    private val monetColorSpecApplied = AtomicBoolean(false)
    private val mobileRoamingIndicatorHidden = AtomicBoolean(false)
    private val networkActivityIndicatorHidden = AtomicBoolean(false)
    private val nativePowerMenuShown = AtomicBoolean(false)
    private val internationalNotificationStyleScope = ThreadLocal<Int>()
    private val nativePowerMenuLock = Any()
    private data class WifiGuard(
        val layout: View.OnLayoutChangeListener,
        val drawing: ViewTreeObserver.OnPreDrawListener,
        val observer: ViewTreeObserver,
        val originalVisibility: List<Pair<WeakReference<View>, Int>>,
        val attachment: View.OnAttachStateChangeListener,
    )
    private val guardedWifiActivityRoots = Collections.synchronizedMap(WeakHashMap<View, WifiGuard>())
    @Volatile private var nativePowerMenuProvider: Any? = null
    @Volatile private var nativePowerMenuDialog: Any? = null
    @Volatile private var observedNativePowerMenuDialog: Any? = null

    fun hook(packageName: String, classLoader: ClassLoader?) {
        fun install(label: String, action: () -> Unit) {
            try {
                action()
            } catch (error: Throwable) {
                // During handoff reject an incomplete generation instead of dropping
                // working hooks. Cold starts can isolate an unsupported OEM component.
                if (HotReloadLifecycle.isStaging || error is VirtualMachineError || error is ThreadDeath) throw error
                HookLog.w(TAG, "Unavailable SystemUI component $label", error)
            }
        }
        HotReloadLifecycle.register("systemui:views",
            capture = { arrayOf(synchronized(guardedWifiActivityRoots) { guardedWifiActivityRoots.keys.toTypedArray() },
                nativePowerMenuProvider, nativePowerMenuDialog, observedNativePowerMenuDialog,
                synchronized(mobileActivityBindings) {
                    mobileActivityBindings.map { (binding, value) -> arrayOf(binding, value) }.toTypedArray()
                }) },
            detach = {
                releaseActivityViews()
                nativePowerMenuProvider = null
                nativePowerMenuDialog = null
                observedNativePowerMenuDialog = null
            },
            restore = { saved ->
                val values = saved as? Array<*>
                nativePowerMenuProvider = values?.getOrNull(1)
                nativePowerMenuDialog = values?.getOrNull(2)
                observedNativePowerMenuDialog = values?.getOrNull(3)
                if (LspConfig.isSystemUiHideNetworkActivityIndicatorEnabledXposed()) {
                    (values?.getOrNull(0) as? Array<*>)?.filterIsInstance<View>()?.forEach(::guardWifiActivityViews)
                    HotReloadLifecycle.afterCommit {
                        if (LspConfig.isSystemUiHideNetworkActivityIndicatorEnabledXposed()) {
                            (values?.getOrNull(4) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { pair ->
                                val binding = pair.getOrNull(0) ?: return@forEach
                                val value = pair.getOrNull(1) as? Int ?: return@forEach
                                runCatching { ModernReflect.callMethod(binding, "updateDataActivity", value) }
                                    .onFailure { HookLog.w(TAG, "Cannot rebind mobile activity", it) }
                            }
                        }
                    }
                }
            })
        val previousHookTargets = com.mi.onextbox.lsp.compat.ModernHotReloadSession.current?.previousTargets.orEmpty()
        val legacyNavigationSlot = if (previousHookTargets.any(ImmersiveNavigationHooker::isLegacyResourceTarget)) 1 else 0
        SystemUiHookActivation.installReversible(
            "systemui:international-network-display",
            setOf(LspConfig.KEY_SYSTEMUI_INTERNATIONAL_NETWORK_DISPLAY),
            LspConfig::isSystemUiInternationalNetworkDisplayEnabledXposed,
            legacyTarget = { target ->
                target.declaringClass == Resources::class.java && target.name == "getBoolean" &&
                    target.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) &&
                    previousHookTargets.count { it == target } > legacyNavigationSlot
            },
        ) {
            install("network-display") { hookInternationalNetworkDisplayResource() }
        }
        SystemUiHookActivation.installReversible(
            HIDE_MOBILE_ROAMING, setOf(LspConfig.KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR),
            LspConfig::isSystemUiHideMobileRoamingIndicatorEnabledXposed,
            legacyTarget = { it is Method && roamingTarget(it) != null },
        ) { hookHideMobileRoamingIndicator(classLoader) }
        SystemUiHookActivation.installReversible(
            "systemui:network-activity", setOf(LspConfig.KEY_SYSTEMUI_HIDE_NETWORK_ACTIVITY_INDICATOR),
            LspConfig::isSystemUiHideNetworkActivityIndicatorEnabledXposed,
            legacyTarget = { when (it.declaringClass.name) {
                OPLUS_MOBILE_BINDING_CLASS -> it.name == "updateDataActivity"
                OPLUS_STACKED_MOBILE_ICON_VIEW_MODEL_CLASS ->
                    it.name == "getActivityContainerVisible" || it.name == "getActivityIndicatorIconResId"
                WIFI_VIEW_BINDER_CLASS, OPLUS_WIFI_SIGNAL_EX_IMPL_CLASS -> it.name == "bind" || it.name == "bindEx"
                else -> false
            } },
        ) { late ->
            checkNotNull(HookActivationScope.current).own(::releaseActivityViews)
            hookHideNetworkActivityIndicator(classLoader)
            if (late && classLoader != null) SystemUiWindowViews.find(classLoader) {
                it.javaClass.simpleName == "ModernStatusBarWifiView"
            }.forEach(::guardWifiActivityViews)
        }
        SystemUiHookActivation.installReversible(
            "systemui:power-menu", setOf(LspConfig.KEY_SYSTEMUI_NATIVE_POWER_MENU),
            LspConfig::isSystemUiNativePowerMenuEnabledXposed,
            legacyTarget = { it.declaringClass.name == GLOBAL_ACTIONS_IMPL_CLASS ||
                it.declaringClass.name == GLOBAL_ACTIONS_DIALOG_LITE_CLASS ||
                it.declaringClass.name in NATIVE_POWER_MENU_PROVIDER_HOLDER_CLASSES },
        ) { hookNativePowerMenu(classLoader) }
        SystemUiHookActivation.installReversible(
            "systemui:notification-style", setOf(LspConfig.KEY_SYSTEMUI_INTERNATIONAL_NOTIFICATION_STYLE),
            LspConfig::isSystemUiInternationalNotificationStyleEnabledXposed,
            legacyTarget = { it.declaringClass.name == NOTIFICATION_SORT_EX_IMPL_CLASS ||
                it.declaringClass.name == OPLUS_NODE_SPEC_BUILDER_EX_IMPL_CLASS ||
                (it.declaringClass.name == FEATURE_OPTION_CLASS && it.name == "isExpRegion") },
        ) { hookInternationalNotificationStyle(classLoader) }
        SystemUiHookActivation.installReversible(
            "systemui:tonal-spot", setOf(LspConfig.KEY_SYSTEMUI_FORCE_TONAL_SPOT),
            LspConfig::isSystemUiForceTonalSpotEnabledXposed,
            legacyTarget = { it.declaringClass.name == THEME_OVERLAY_CONTROLLER_CLASS &&
                it.name == "fetchThemeStyleFromSetting" },
        ) { hookForceTonalSpotStyle(classLoader) }
        SystemUiHookActivation.installReversible(
            "systemui:monet-spec", setOf(LspConfig.KEY_SYSTEMUI_MONET_COLOR_SPEC_MODE),
            { LspConfig.getSystemUiMonetColorSpecModeXposed() != LspConfig.SYSTEMUI_MONET_COLOR_SPEC_OFF },
            legacyTarget = { it.declaringClass.name == MONET_DYNAMIC_SCHEME_CLASS && it.parameterCount == 12 },
        ) { hookForceMonetColorSpec(classLoader) }

        SystemUiControlCenterHooks.hook(classLoader)
        SystemUiHookActivation.installReversible(
            "systemui:clipboard-overlay", setOf(LspConfig.KEY_SYSTEMUI_FORCE_NATIVE_CLIPBOARD_OVERLAY),
            LspConfig::isSystemUiForceNativeClipboardOverlayEnabledXposed,
            legacyTarget = { it.declaringClass.name == FEATURE_OPTION_CLASS && it.name == "isExpRegion" },
        ) { hookForceNativeClipboardOverlay(classLoader) }
        SystemUiHookActivation.installReversible(
            "systemui:notification-icons", setOf(LspConfig.KEY_NATIVE_NOTIFY_ICON),
            LspConfig::isNativeNotifyIconEnabledXposed, legacyTarget = SystemUiNotificationIconHooker::legacyTarget,
        ) { SystemUiNotificationIconHooker.hook(classLoader, packageName) }
        install("aod") { SystemUiAodHooker.hook(classLoader, packageName) }
        log("SystemUI hooked in $packageName")
    }

/** Dynamic palette style override, preserving the selected seed colour. */
    private fun hookForceTonalSpotStyle(classLoader: ClassLoader?) {
        val controllerClass = ModernReflect.findClassIfExists(
            THEME_OVERLAY_CONTROLLER_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Tonal Spot hook unavailable: ThemeOverlayController missing")
            return
        }
        val tonalSpotValue = runCatching {
            val styleClass = ModernReflect.findClass(
                FRAMEWORK_THEME_STYLE_CLASS,
                classLoader,
            )
            ModernReflect.callStaticMethod(styleClass, "valueOf", "TONAL_SPOT") as Int
        }.getOrElse {
            // ColorOS 17's framework ThemeStyle maps TONAL_SPOT to 1.
            1
        }
        val methods = controllerClass.declaredMethods.filter { method ->
            method.name == "fetchThemeStyleFromSetting" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == Integer.TYPE
        }
        methods.forEach { method ->
            val key = "systemui:force-tonal-spot:${method.toGenericString()}"
            ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker {
                if (tonalSpotStyleApplied.compareAndSet(false, true)) {
                    log("SystemUI dynamic palette style forced to TONAL_SPOT ($tonalSpotValue)")
                }
                tonalSpotValue
            })
        }
        log("SystemUI Tonal Spot palette hooks: ${methods.size}")
    }

    /** Read the current choice on each host scheme creation, including 2021 to 2025 switches. */
    private fun hookForceMonetColorSpec(classLoader: ClassLoader?) {
        val dynamicSchemeClass = ModernReflect.findClassIfExists(
            MONET_DYNAMIC_SCHEME_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Monet spec hook unavailable: DynamicScheme missing")
            return
        }
        val specVersionClass = ModernReflect.findClassIfExists(
            MONET_SPEC_VERSION_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Monet spec hook unavailable: SpecVersion missing")
            return
        }
        fun spec(name: String) = runCatching {
            specVersionClass.getDeclaredField(name).apply { isAccessible = true }.get(null)
        }.getOrNull()
        val spec2021 = spec("SPEC_2021")
        val spec2025 = spec("SPEC_2025")
        val constructors = dynamicSchemeClass.declaredConstructors.filter { constructor ->
            constructor.parameterCount == 12 &&
                constructor.parameterTypes.getOrNull(5)?.name == MONET_SPEC_VERSION_CLASS
        }
        constructors.forEach { constructor ->
            val key = "systemui:force-monet-spec:${constructor.toGenericString()}"
            ModernHookRegistry.installFastMigrating(key, constructor, 0, XposedInterface.Hooker { chain ->
                val forced = when (LspConfig.getSystemUiMonetColorSpecModeXposed()) {
                    LspConfig.SYSTEMUI_MONET_COLOR_SPEC_2021 -> spec2021
                    LspConfig.SYSTEMUI_MONET_COLOR_SPEC_2025 -> spec2025
                    else -> null
                } ?: return@Hooker chain.proceed()
                if (monetColorSpecApplied.compareAndSet(false, true)) log("SystemUI Monet spec forced to $forced")
                chain.proceed(chain.args.toTypedArray().also { it[5] = forced })
            })
        }
    }

    /** Equivalent to setting always_show_data_rat_icon_bool=false in SystemUI resources. */
    private fun hookInternationalNetworkDisplayResource() {
        val targetIds = WeakHashMap<AssetManager, Int>()
        val methods = Resources::class.java.declaredMethods.filter { method ->
            method.name == "getBoolean" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Integer.TYPE &&
                method.returnType == java.lang.Boolean.TYPE
        }
        methods.forEach { method ->
            ModernHookRegistry.installFast(
                key = "systemui:international-network-display:${method.toGenericString()}",
                executable = method,
                hooker = XposedInterface.Hooker { chain ->
                    if (!LspConfig.isSystemUiInternationalNetworkDisplayEnabledXposed()) return@Hooker chain.proceed()
                    val resourceId = chain.getArg(0) as? Int ?: return@Hooker chain.proceed()
                    if (resourceId == 0) return@Hooker chain.proceed()
                    val resources = chain.thisObject as? Resources ?: return@Hooker chain.proceed()
                    // Resolve the one target per asset table so inflating unrelated layouts
                    // doesn't send every Boolean resource through native name resolution.
                    val targetId = synchronized(targetIds) {
                        targetIds.getOrPut(resources.assets) {
                            resources.getIdentifier(ALWAYS_SHOW_DATA_RAT_ICON_RESOURCE, "bool", SYSTEM_UI_RESOURCE_PACKAGE)
                        }
                    }
                    if (resourceId != targetId) {
                        return@Hooker chain.proceed()
                    }

                    if (internationalNetworkDisplayApplied.compareAndSet(false, true)) {
                        log("SystemUI resource override: $ALWAYS_SHOW_DATA_RAT_ICON_RESOURCE=false")
                    }
                    false
                },
            )
        }
        log("SystemUI international network display hook: ${methods.size}")
    }

    private fun roamingTarget(method: Method): String? {
        val args = method.parameterTypes
        return when (method.declaringClass.name) {
            TextView::class.java.name -> "text-draw".takeIf {
                method.name == "onDraw" && args.contentEquals(arrayOf(Canvas::class.java)) && method.returnType == Void.TYPE
            }
            STACKED_MOBILE_ICON_VIEW_MODEL_CLASS -> "stacked-state".takeIf {
                method.name == "getRoaming" && args.isEmpty() && method.returnType == Boolean::class.javaPrimitiveType
            }
            OS17_MOBILE_BINDING_CLASS -> "os17".takeIf {
                method.name == "bindRoamingText" && args.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
            }
            LEGACY_OS16_MOBILE_BINDING_CLASS -> "legacy".takeIf {
                method.name == "bindRoamingIcon" && args.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            }
            BIG_TYPE_MOBILE_BINDER_LEGACY_CLASS -> "big-type".takeIf {
                method.name == "bindCustEx\$updateMobileRoaming" && args.lastOrNull() == Int::class.javaPrimitiveType
            }
            else -> null
        }
    }

    /** Suppress only the rendered indicator and retain native inputs for live disable. */
    private fun hookHideMobileRoamingIndicator(classLoader: ClassLoader?) {
        val saved = HotReloadLifecycle.restoredState(HIDE_MOBILE_ROAMING) as? Array<*>
        val presentation = RoamingPresentation(saved)
        val hosts = listOfNotNull(
            TextView::class.java,
            ModernReflect.findClassIfExists(STACKED_MOBILE_ICON_VIEW_MODEL_CLASS, classLoader),
            ModernReflect.findClassIfExists(OS17_MOBILE_BINDING_CLASS, classLoader),
            ModernReflect.findClassIfExists(LEGACY_OS16_MOBILE_BINDING_CLASS, classLoader),
            ModernReflect.findClassIfExists(BIG_TYPE_MOBILE_BINDER_LEGACY_CLASS, classLoader),
        )
        var installed = 0
        for (host in hosts) for (method in host.declaredMethods) {
            val target = roamingTarget(method) ?: continue
            val key = "$HIDE_MOBILE_ROAMING:$target:${method.toGenericString()}"
            when (target) {
                "text-draw" -> ModernHookRegistry.installFast(key, method) { chain ->
                    val view = chain.thisObject as? TextView
                    if (view?.id != MOBILE_ROAMING_TEXT_VIEW_ID) return@installFast chain.proceed()
                    presentation.hide(view, transparent = true)
                    view.rootView.findViewById<View>(MOBILE_ROAMING_SPACE_VIEW_ID)?.let {
                        presentation.hide(it, transparent = true)
                    }
                    logMobileRoamingIndicatorHidden("ColorOS 17 roaming TextView draw")
                    null
                }
                "stacked-state" -> {
                    presentation.observeCompose(host.classLoader, saved?.getOrNull(0))
                    ModernHookRegistry.installFast(key, method) { chain ->
                        chain.proceed()
                        // Preserve the native Compose snapshot subscription as well as our flag.
                        presentation.readComposeFlag()
                        logMobileRoamingIndicatorHidden("ColorOS 17 stacked view model")
                        false
                    }
                }
                else -> ModernHookRegistry.installFast(key, method) { chain ->
                    val receiver = chain.thisObject
                    val originals = chain.args
                    val owner = receiver ?: originals.firstOrNull { it is View }
                        ?: return@installFast chain.proceed()
                    presentation.remember(owner, method, originals)
                    val hidden = originals.toTypedArray()
                    if (target == "os17") hidden[0] = false else hidden[hidden.lastIndex] = 0
                    val result = chain.proceed(hidden)
                    when (target) {
                        "os17" -> {
                            val binding = receiver ?: return@installFast result
                            (runCatching { ModernReflect.getObjectField(binding, "mobileRoamingText") }
                                .getOrNull() as? View)?.let(presentation::hide)
                            (runCatching { ModernReflect.callMethod(binding, "getRoamingSpace") }
                                .getOrNull() as? View)?.let(presentation::hide)
                            logMobileRoamingIndicatorHidden("ColorOS 17 text binding")
                        }
                        "legacy" -> logMobileRoamingIndicatorHidden("legacy icon binding")
                        "big-type" -> {
                            originals.filterIsInstance<View>().forEach(presentation::hide)
                            logMobileRoamingIndicatorHidden("large-text icon binding")
                        }
                    }
                    result
                }
            }
            installed++
        }
        HotReloadLifecycle.register(
            HIDE_MOBILE_ROAMING,
            capture = presentation::capture,
            detach = {
                // Live disable restores the native values. A staged replacement adopts them.
                if (!HotReloadLifecycle.isRetiring) presentation.restoreNative()
            },
        )
        log("SystemUI hide mobile roaming indicator hooks: $installed")
    }

    private class RoamingPresentation(saved: Array<*>?) {
        private class ViewState(var visibility: Int, var alpha: Float?)
        private class Binding(val method: Method, args: List<Any?>) {
            private val args = args.map {
                if (it == null || it is Number || it is Boolean || it is Char) it else WeakReference(it)
            }

            fun arguments(): Array<Any?>? = args.map {
                if (it is WeakReference<*>) it.get() ?: return null else it
            }.toTypedArray()

            fun restore(owner: Any) {
                val arguments = arguments() ?: return
                method.invoke(if (Modifier.isStatic(method.modifiers)) null else owner, *arguments)
            }
        }

        private class ComposeFlag(loader: ClassLoader?, previous: Any?) {
            private val snapshots = HostClassLookup.load("androidx.compose.runtime.SnapshotStateKt", false, loader)
            private val mutableState = HostClassLookup.load("androidx.compose.runtime.MutableState", false, loader)
            private val read = mutableState.getMethod("getValue")
            private val write = mutableState.getMethod("setValue", Any::class.java)
            val state = previous?.takeIf(mutableState::isInstance) ?: snapshots.getMethod(
                "mutableStateOf", Any::class.java,
                HostClassLookup.load("androidx.compose.runtime.SnapshotMutationPolicy", false, loader),
            ).invoke(null, true, snapshots.getMethod("structuralEqualityPolicy").invoke(null))

            fun subscribe() { read.invoke(state) }
            fun invalidate() { write.invoke(state, false) }
        }

        private val views = WeakHashMap<View, ViewState>()
        private val bindings = WeakHashMap<Any, Binding>()
        private var compose: ComposeFlag? = null

        init {
            (saved?.getOrNull(1) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { row ->
                val view = row.getOrNull(0) as? View ?: return@forEach
                val visibility = row.getOrNull(1) as? Int ?: return@forEach
                views[view] = ViewState(visibility, row.getOrNull(2) as? Float)
            }
            (saved?.getOrNull(2) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { row ->
                val owner = row.getOrNull(0) ?: return@forEach
                val method = row.getOrNull(1) as? Method ?: return@forEach
                val args = row.getOrNull(2) as? Array<*> ?: return@forEach
                remember(owner, method, args.toList())
            }
        }

        fun observeCompose(loader: ClassLoader?, previous: Any?) {
            compose = runCatching { ComposeFlag(loader, previous) }.getOrNull()
        }

        fun readComposeFlag() { compose?.subscribe() }

        fun remember(owner: Any, method: Method, args: List<Any?>) {
            bindings[owner] = Binding(method, args)
        }

        fun hide(view: View) = hide(view, transparent = false)

        fun hide(view: View, transparent: Boolean) {
            val state = views.getOrPut(view) { ViewState(view.visibility, null) }
            if (view.visibility != View.GONE) state.visibility = view.visibility
            if (transparent) {
                if (state.alpha == null || view.alpha != 0f) state.alpha = view.alpha
                view.alpha = 0f
            }
            view.visibility = View.GONE
        }

        fun capture(): Array<Any?> = arrayOf(
            compose?.state,
            views.map { (view, state) -> arrayOf(view, state.visibility, state.alpha) }.toTypedArray(),
            bindings.mapNotNull { (owner, call) -> call.arguments()?.let { arrayOf(owner, call.method, it) } }.toTypedArray(),
        )

        fun restoreNative() {
            views.toMap().forEach { (view, state) ->
                if (view.visibility == View.GONE) view.visibility = state.visibility
                state.alpha?.let { if (view.alpha == 0f) view.alpha = it }
            }
            bindings.toMap().forEach { (owner, call) ->
                runCatching { call.restore(owner) }.onFailure { HookLog.w(TAG, "Roaming binding could not be refreshed", it) }
            }
            compose?.invalidate()
            views.clear()
            bindings.clear()
        }
    }

    private fun logMobileRoamingIndicatorHidden(binding: String) {
        if (mobileRoamingIndicatorHidden.compareAndSet(false, true)) {
            log("SystemUI mobile roaming indicator hidden via $binding")
        }
    }

    /** Hides ColorOS' mobile-data upload/download presentation without changing connectivity. */
    private val mobileActivityBindings = Collections.synchronizedMap(WeakHashMap<Any, Int>())
    private val mobileActivityAlpha = WeakHashMap<View, Float>()

    private fun releaseActivityViews() {
        mobileActivityAlpha.forEach { (view, alpha) -> if (view.alpha == 0f) view.alpha = alpha }
        mobileActivityAlpha.clear()
        val latest = synchronized(mobileActivityBindings) {
            mobileActivityBindings.toMap().also { mobileActivityBindings.clear() }
        }
        latest.forEach { (binding, activity) ->
            runCatching { ModernReflect.callMethod(binding, "updateDataActivity", activity) }
                .onFailure { HookLog.w(TAG, "Cannot restore mobile activity", it) }
        }
        synchronized(guardedWifiActivityRoots) {
            guardedWifiActivityRoots.toMap().forEach { (view, guard) ->
                view.removeOnAttachStateChangeListener(guard.attachment)
                view.removeOnLayoutChangeListener(guard.layout)
                if (guard.observer.isAlive) guard.observer.removeOnPreDrawListener(guard.drawing)
                if (view.viewTreeObserver !== guard.observer && view.viewTreeObserver.isAlive) {
                    view.viewTreeObserver.removeOnPreDrawListener(guard.drawing)
                }
                guard.originalVisibility.forEach { (ref, visibility) ->
                    val activity = ref.get()
                    if (activity != null && activity.visibility == View.GONE) activity.visibility = visibility
                }
            }
            guardedWifiActivityRoots.clear()
        }
    }

    private fun hookHideNetworkActivityIndicator(classLoader: ClassLoader?) {
        var hookCount = 0

        ModernReflect.findClassIfExists(OPLUS_MOBILE_BINDING_CLASS, classLoader)
            ?.declaredMethods
            ?.filter { method ->
                method.name == "updateDataActivity" &&
                    method.parameterTypes.contentEquals(arrayOf(Integer.TYPE))
            }
            ?.forEach { method ->
                val key = "systemui:hide-network-activity:mobile-binding:${method.toGenericString()}"
                ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                    val binding = chain.thisObject ?: return@Hooker chain.proceed()
                    val activity = chain.getArg(0) as? Int ?: return@Hooker chain.proceed()
                    mobileActivityBindings[binding] = activity
                    val result = chain.proceed(arrayOf(0))
                    (runCatching { ModernReflect.callMethod(binding, "getDataActivity") }
                        .getOrNull() as? View)?.let { view ->
                        mobileActivityAlpha.getOrPut(view) { view.alpha }
                        view.visibility = View.GONE
                        view.alpha = 0f
                    }
                    logNetworkActivityIndicatorHidden("ColorOS mobile binding")
                    result
                })
                hookCount++
            }

        // ColorOS 17's stacked dual-SIM presentation is Compose-based and bypasses the regular
        // ImageView binder, so suppress both its visibility state and drawable resource.
        ModernReflect.findClassIfExists(OPLUS_STACKED_MOBILE_ICON_VIEW_MODEL_CLASS, classLoader)
            ?.declaredMethods
            ?.filter { method ->
                method.parameterTypes.isEmpty() &&
                    (method.name == "getActivityContainerVisible" ||
                        method.name == "getActivityIndicatorIconResId")
            }
            ?.forEach { method ->
                val key = "systemui:hide-network-activity:stacked:${method.toGenericString()}"
                ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                    logNetworkActivityIndicatorHidden("ColorOS 17 stacked view model")
                    when (method.returnType) {
                        java.lang.Boolean.TYPE -> false
                        Integer.TYPE -> 0
                        else -> chain.proceed()
                    }
                })
                hookCount++
            }

        // Identify Wi-Fi activity views by resource name, not one firmware's numeric IDs. Guard
        // only activity-only content because collectors can show the arrows again during traffic.
        arrayOf(WIFI_VIEW_BINDER_CLASS, OPLUS_WIFI_SIGNAL_EX_IMPL_CLASS).forEach { className ->
            val binderClass = ModernReflect.findClassIfExists(className, classLoader)
                ?: return@forEach
            binderClass.declaredMethods
                .filter { method ->
                    (method.name == "bind" || method.name == "bindEx") &&
                        method.parameterTypes.firstOrNull()?.let { View::class.java.isAssignableFrom(it) } == true
                }
                .forEach { method ->
                    val key = "systemui:hide-network-activity:wifi:${method.toGenericString()}"
                    ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val root = chain.args.firstOrNull() as? View ?: return@Hooker result
                        if (guardWifiActivityViews(root)) logNetworkActivityIndicatorHidden("Wi-Fi activity views")
                        result
                    })
                    hookCount++
                }
        }

        log("SystemUI hide network activity indicator hooks: $hookCount")
    }

    private fun guardWifiActivityViews(root: View): Boolean {
        if (HotReloadLifecycle.isRetiring) return false
        if (guardedWifiActivityRoots.containsKey(root)) return true
        val activityViews = WifiActivityIndicatorRules.targets(
            root = root,
            children = { view ->
                if (view is ViewGroup) List(view.childCount) { view.getChildAt(it) }
                else emptyList()
            },
            role = { view ->
                runCatching {
                    val resources = view.resources
                    WifiActivityIndicatorRules.role(
                        resourcePackage = resources.getResourcePackageName(view.id),
                        resourceType = resources.getResourceTypeName(view.id),
                        resourceName = resources.getResourceEntryName(view.id),
                        isImageView = view is ImageView,
                        isViewGroup = view is ViewGroup,
                    )
                }.getOrDefault(WifiActivityIndicatorRules.Role.OTHER)
            },
        )
        if (activityViews.isEmpty()) return false
        val originalVisibility = activityViews.map { WeakReference(it) to it.visibility }

        fun hideActivityViews() {
            originalVisibility.forEach { (ref, _) ->
                val view = ref.get() ?: return@forEach
                if (view.visibility != View.GONE) view.visibility = View.GONE
            }
        }

        hideActivityViews()
        val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!HotReloadLifecycle.isRetiring) hideActivityViews()
        }
        val drawing = ViewTreeObserver.OnPreDrawListener {
            if (!HotReloadLifecycle.isRetiring) hideActivityViews()
            true
        }
        val observer = root.viewTreeObserver
        // A window observer can outlive a detached status bar. Remove its pre-draw
        // callback immediately, while retaining support for the same view reattaching.
        val attachment = object : View.OnAttachStateChangeListener {
            override fun onViewDetachedFromWindow(v: View) {
                val tree = v.viewTreeObserver
                if (tree.isAlive) tree.removeOnPreDrawListener(drawing)
            }
            override fun onViewAttachedToWindow(v: View) {
                if (HotReloadLifecycle.isRetiring) return
                val tree = v.viewTreeObserver
                if (!tree.isAlive) return
                tree.removeOnPreDrawListener(drawing)
                tree.addOnPreDrawListener(drawing)
                hideActivityViews()
            }
        }
        guardedWifiActivityRoots[root] = WifiGuard(layout, drawing, observer, originalVisibility, attachment)
        root.addOnAttachStateChangeListener(attachment)
        root.addOnLayoutChangeListener(layout)
        observer.addOnPreDrawListener(drawing)
        return true
    }

    private fun logNetworkActivityIndicatorHidden(binding: String) {
        if (networkActivityIndicatorHidden.compareAndSet(false, true)) {
            log("SystemUI network activity indicator hidden via $binding")
        }
    }

    /** Routes the vendor power-key entry to the AOSP GlobalActionsDialogLite bundled in C17. */
    private fun hookNativePowerMenu(classLoader: ClassLoader?) {
        var hookCount = 0

        ModernReflect.findClassIfExists(GLOBAL_ACTIONS_DIALOG_LITE_CLASS, classLoader)?.let { dialogClass ->
            val key = "systemui:native-power-menu:dialog-constructors"
            dialogClass.declaredConstructors.forEach { ctor ->
                ModernHookRegistry.installFastMigrating("$key:$ctor", ctor, 0, XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    observedNativePowerMenuDialog = chain.thisObject
                    result
                })
                hookCount++
            }
        }

        NATIVE_POWER_MENU_PROVIDER_HOLDER_CLASSES.forEach { className ->
            val holderClass = ModernReflect.findClassIfExists(className, classLoader) ?: return@forEach
            holderClass.declaredConstructors.forEach { ctor ->
                ModernHookRegistry.installFastMigrating("systemui:power-provider:$ctor", ctor, 0,
                    XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val holder = chain.thisObject ?: return@Hooker result
                        runCatching { ModernReflect.getObjectField(holder, "globalActionsDialogLiteProvider") }
                            .getOrNull()?.let { nativePowerMenuProvider = it }
                        result
                    })
                hookCount++
            }
        }
        val implementationClass = ModernReflect.findClassIfExists(GLOBAL_ACTIONS_IMPL_CLASS, classLoader) ?: return
        implementationClass.declaredMethods
            .filter { method ->
                method.name == "showGlobalActions" || method.name == "showOrHideGlobalActions"
            }
            .forEach { method ->
                val key = "systemui:native-power-menu:route:${method.toGenericString()}"
                ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                    val host = chain.thisObject ?: return@Hooker chain.proceed()
                    if (method.returnType == Void.TYPE && showNativePowerMenu(host)) null else chain.proceed()
                })
                hookCount++
            }
        log("SystemUI native power menu hooks: $hookCount")
    }

    private fun showNativePowerMenu(host: Any): Boolean {
        val context = runCatching {
            ModernReflect.getObjectField(host, "mContext") as? Context
        }.getOrNull() ?: return false
        val dialog = obtainNativePowerMenuDialog() ?: return false
        return runCatching {
            val displayId = (ModernReflect.callMethod(context, "getDisplayId") as? Int) ?: 0
            ModernReflect.callMethod(dialog, "showOrHideDialog", null, displayId)
            if (nativePowerMenuShown.compareAndSet(false, true)) {
                log("SystemUI power-key menu routed to GlobalActionsDialogLite")
            }
            true
        }.getOrElse { error ->
            log("SystemUI native power menu routing failed: ${error.message}")
            synchronized(nativePowerMenuLock) {
                if (nativePowerMenuDialog === dialog) nativePowerMenuDialog = null
                if (observedNativePowerMenuDialog === dialog) observedNativePowerMenuDialog = null
            }
            false
        }
    }

    private fun obtainNativePowerMenuDialog(): Any? {
        nativePowerMenuDialog?.let { return it }
        synchronized(nativePowerMenuLock) {
            nativePowerMenuDialog?.let { return it }
            val dialog = nativePowerMenuProvider?.let { provider ->
                runCatching {
                    ModernReflect.callMethod(provider, "get")
                }.getOrElse { error ->
                    log("SystemUI native power menu provider failed: ${error.message}")
                    null
                }
            }
            if (dialog?.javaClass?.name == GLOBAL_ACTIONS_DIALOG_LITE_CLASS) {
                nativePowerMenuDialog = dialog
            }
            return nativePowerMenuDialog ?: observedNativePowerMenuDialog
        }
    }

    /** Enables SystemUI's global pinned/alerting/silent notification sections. */
    private fun hookInternationalNotificationStyle(classLoader: ClassLoader?) {
        var hookCount = 0
        val featureOptionClass = ModernReflect.findClassIfExists(
            FEATURE_OPTION_CLASS,
            classLoader
        )
        featureOptionClass?.declaredMethods
            ?.filter { method ->
                method.name == "isExpRegion" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == java.lang.Boolean.TYPE
            }
            ?.forEach { method ->
                val key = "systemui:notification-style:exp-region:${method.toGenericString()}"
                ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                    if (!isInternationalNotificationStyleScopeActive()) return@Hooker chain.proceed()
                    if (internationalNotificationStyleApplied.compareAndSet(false, true)) {
                        log("SystemUI notification pipeline switched to global sections")
                    }
                    true
                })
                hookCount++
            }

        val scopedTargets = mapOf(
            NOTIFICATION_SORT_EX_IMPL_CLASS to setOf(
                "createNotifSection",
                "getGroupChildrenComparator",
                "modifyOrderedSection"
            ),
            OPLUS_NODE_SPEC_BUILDER_EX_IMPL_CLASS to setOf("buildNodeSpec")
        )
        scopedTargets.forEach { (className, methodNames) ->
            val targetClass = ModernReflect.findClassIfExists(className, classLoader)
                ?: return@forEach
            targetClass.declaredMethods
                .filter { method -> method.name in methodNames }
                .forEach { method ->
                    val key = "systemui:notification-style:scope:${method.toGenericString()}"
                    ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                        enterInternationalNotificationStyleScope()
                        try {
                            chain.proceed()
                        } finally {
                            exitInternationalNotificationStyleScope()
                        }
                    })
                    hookCount++
                }
        }

        // Older SystemUI builds consume this provider value directly. ColorOS 17 keeps the
        // query but discards its result, so the scoped pipeline hooks above are required.
        val providerClass = ModernReflect.findClassIfExists(
            APP_FEATURE_PROVIDER_CLASS,
            classLoader
        )
        providerClass?.declaredMethods
            ?.filter { method ->
                method.returnType == java.lang.Boolean.TYPE &&
                    method.name in setOf("getBoolean", "isFeatureSupport") &&
                    method.parameterTypes.any { parameterType ->
                        parameterType == String::class.java
                    }
            }
            ?.forEach { method ->
                val key = "systemui:notification-style:legacy:${method.toGenericString()}"
                ModernHookRegistry.installFastMigrating(key, method, 0, XposedInterface.Hooker { chain ->
                    if (chain.args.any { it == ORIGIN_NOTIFICATION_BEHAVIOR_FEATURE }) true else chain.proceed()
                })
                hookCount++
            }
        log("SystemUI international notification style hooks: $hookCount")
    }

    private fun enterInternationalNotificationStyleScope() {
        internationalNotificationStyleScope.set(
            (internationalNotificationStyleScope.get() ?: 0) + 1
        )
    }

    private fun exitInternationalNotificationStyleScope() {
        val depth = (internationalNotificationStyleScope.get() ?: 1) - 1
        if (depth <= 0) {
            internationalNotificationStyleScope.remove()
        } else {
            internationalNotificationStyleScope.set(depth)
        }
    }

    private fun isInternationalNotificationStyleScopeActive(): Boolean {
        return (internationalNotificationStyleScope.get() ?: 0) > 0
    }

    private fun hookForceNativeClipboardOverlay(classLoader: ClassLoader?) {
        val featureOptionClass = ModernReflect.findClassIfExists(
            "com.oplusos.systemui.common.feature.FeatureOption",
            classLoader
        ) ?: return
        val methods = featureOptionClass.declaredMethods.filter { method ->
            method.name == "isExpRegion" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == Boolean::class.javaPrimitiveType
        }
        methods.forEach { method ->
            val previousSlot = if (com.mi.onextbox.lsp.compat.ModernHotReloadSession.current
                ?.hasPreviousPositionalSlot(method, 1) == true) 1 else 0
            val key = "force_native_clipboard_overlay|${method.declaringClass.name}|${method.name}"
            ModernHookRegistry.installFastMigrating(key, method, previousSlot, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                if (LspConfig.isSystemUiForceNativeClipboardOverlayEnabledXposed() &&
                    isClipboardPrimaryClipChangedCall()) true else result
            })
        }
        log("SystemUI force native clipboard overlay hook: ${methods.size}")
    }

    private fun isClipboardPrimaryClipChangedCall(): Boolean {
        return Thread.currentThread().stackTrace.any { frame ->
            frame.className == "com.android.systemui.clipboardoverlay.ClipboardListener" &&
                frame.methodName == "onPrimaryClipChanged"
        }
    }

    private fun log(message: String) {
        HookLog.i(TAG, message)
    }
}

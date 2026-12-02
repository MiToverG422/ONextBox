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
import com.mi.onextbox.lsp.compat.ModernHookBridge as XposedBridge
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernMethodHook as XC_MethodHook
import com.mi.onextbox.lsp.compat.ModernReflect as XposedHelpers
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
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
    private val installedHookKeys = ConcurrentHashMap.newKeySet<String>()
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
        val originalVisibility: List<Pair<View, Int>>,
    )
    private val guardedWifiActivityRoots = Collections.synchronizedMap(WeakHashMap<View, WifiGuard>())
    @Volatile private var nativePowerMenuProvider: Any? = null
    @Volatile private var nativePowerMenuDialog: Any? = null
    @Volatile private var observedNativePowerMenuDialog: Any? = null

    fun hookColorOs16(classLoader: ClassLoader) = hook(SYSTEM_UI_RESOURCE_PACKAGE, classLoader, colorOs16 = true)

    fun hook(packageName: String, classLoader: ClassLoader?, colorOs16: Boolean = false) {
        fun install(label: String, action: () -> Unit) {
            if (colorOs16) runCatching(action).onFailure {
                HookLog.w(TAG, "C16 $label unavailable; remaining features retained", it)
            } else action()
        }
        HotReloadLifecycle.register("systemui:views",
            capture = { arrayOf(synchronized(guardedWifiActivityRoots) { guardedWifiActivityRoots.keys.toTypedArray() },
                nativePowerMenuProvider, nativePowerMenuDialog, observedNativePowerMenuDialog) },
            detach = {
                synchronized(guardedWifiActivityRoots) {
                    guardedWifiActivityRoots.toMap().forEach { (view, guard) ->
                        view.removeOnLayoutChangeListener(guard.layout)
                        if (guard.observer.isAlive) guard.observer.removeOnPreDrawListener(guard.drawing)
                        if (view.viewTreeObserver !== guard.observer && view.viewTreeObserver.isAlive) {
                            view.viewTreeObserver.removeOnPreDrawListener(guard.drawing)
                        }
                        guard.originalVisibility.forEach { (activity, visibility) ->
                            if (activity.visibility == View.GONE) activity.visibility = visibility
                        }
                    }
                    guardedWifiActivityRoots.clear()
                }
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
        if (colorOs16) {
            if (LspConfig.isSystemUiHideMobileRoamingIndicatorEnabledXposed()) {
                install("roaming") { ColorOs16SignalPresentationHooks.hookRoaming(requireNotNull(classLoader)) }
            }
        } else {
            SystemUiHookActivation.installReversible(
                HIDE_MOBILE_ROAMING, setOf(LspConfig.KEY_SYSTEMUI_HIDE_MOBILE_ROAMING_INDICATOR),
                LspConfig::isSystemUiHideMobileRoamingIndicatorEnabledXposed,
                legacyTarget = { it is Method && roamingTarget(it) != null },
            ) { hookHideMobileRoamingIndicator(classLoader) }
        }
        if (LspConfig.isSystemUiHideNetworkActivityIndicatorEnabledXposed()) {
            install("network-activity") { hookHideNetworkActivityIndicator(classLoader) }
            if (colorOs16) install("mobile-activity") { ColorOs16SignalPresentationHooks.hookActivity(requireNotNull(classLoader)) }
        }
        if (LspConfig.isSystemUiNativePowerMenuEnabledXposed()) {
            install("power-menu") { hookNativePowerMenu(classLoader) }
        }
        if (LspConfig.isSystemUiInternationalNotificationStyleEnabledXposed()) {
            install("notification-style") { hookInternationalNotificationStyle(classLoader) }
        }
        if (LspConfig.isSystemUiForceTonalSpotEnabledXposed()) {
            install("tonal-spot") { hookForceTonalSpotStyle(classLoader) }
        }
        val monetColorSpecMode = LspConfig.getSystemUiMonetColorSpecModeXposed()
        if (!colorOs16 && monetColorSpecMode != LspConfig.SYSTEMUI_MONET_COLOR_SPEC_OFF) {
            hookForceMonetColorSpec(classLoader, monetColorSpecMode)
        }

        SystemUiControlCenterHooks.hook(classLoader)
        if (LspConfig.isSystemUiForceNativeClipboardOverlayEnabledXposed()) {
            install("clipboard-overlay") { hookForceNativeClipboardOverlay(classLoader) }
        }
        if (LspConfig.isNativeNotifyIconEnabledXposed()) {
            install("notification-icons") { SystemUiNotificationIconHooker.hook(classLoader, packageName) }
        }
        install("aod") { SystemUiAodHooker.hook(classLoader, packageName) }
        log("SystemUI hooked in $packageName")
    }

/** Dynamic palette style override, preserving the selected seed colour. */
    private fun hookForceTonalSpotStyle(classLoader: ClassLoader?) {
        val controllerClass = XposedHelpers.findClassIfExists(
            THEME_OVERLAY_CONTROLLER_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Tonal Spot hook unavailable: ThemeOverlayController missing")
            return
        }
        val tonalSpotValue = runCatching {
            val styleClass = XposedHelpers.findClass(
                FRAMEWORK_THEME_STYLE_CLASS,
                classLoader,
            )
            XposedHelpers.callStaticMethod(styleClass, "valueOf", "TONAL_SPOT") as Int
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
            if (!addHookKeyIfAbsent(key)) return@forEach
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = tonalSpotValue
                    if (tonalSpotStyleApplied.compareAndSet(false, true)) {
                        log("SystemUI dynamic palette style forced to TONAL_SPOT ($tonalSpotValue)")
                    }
                }
            })
        }
        log("SystemUI Tonal Spot palette hooks: ${methods.size}")
    }

/** Monet colour-spec override at the DynamicScheme constructor. */
    private fun hookForceMonetColorSpec(classLoader: ClassLoader?, mode: Int) {
        val specName = when (mode) {
            LspConfig.SYSTEMUI_MONET_COLOR_SPEC_2025 -> "SPEC_2025"
            LspConfig.SYSTEMUI_MONET_COLOR_SPEC_2021 -> "SPEC_2021"
            else -> return
        }
        val dynamicSchemeClass = XposedHelpers.findClassIfExists(
            MONET_DYNAMIC_SCHEME_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Monet spec hook unavailable: DynamicScheme missing")
            return
        }
        val specVersionClass = XposedHelpers.findClassIfExists(
            MONET_SPEC_VERSION_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI Monet spec hook unavailable: SpecVersion missing")
            return
        }
        val forcedSpec = runCatching {
            specVersionClass.getDeclaredField(specName).apply { isAccessible = true }.get(null)
        }.getOrElse { error ->
            log("SystemUI Monet spec hook unavailable: $specName missing: ${error.message}")
            return
        }
        val constructors = dynamicSchemeClass.declaredConstructors.filter { constructor ->
            constructor.parameterCount == 12 &&
                constructor.parameterTypes.getOrNull(5)?.name == MONET_SPEC_VERSION_CLASS
        }
        constructors.forEach { constructor ->
            val key = "systemui:force-monet-spec:$specName:${constructor.toGenericString()}"
            if (!addHookKeyIfAbsent(key)) return@forEach
            XposedBridge.hookMethod(constructor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.args[5] = forcedSpec
                    if (monetColorSpecApplied.compareAndSet(false, true)) {
                        log("SystemUI Monet color specification forced to $specName")
                    }
                }
            })
        }
        log("SystemUI Monet $specName constructor hooks: ${constructors.size}")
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
            XposedHelpers.findClassIfExists(STACKED_MOBILE_ICON_VIEW_MODEL_CLASS, classLoader),
            XposedHelpers.findClassIfExists(OS17_MOBILE_BINDING_CLASS, classLoader),
            XposedHelpers.findClassIfExists(LEGACY_OS16_MOBILE_BINDING_CLASS, classLoader),
            XposedHelpers.findClassIfExists(BIG_TYPE_MOBILE_BINDER_LEGACY_CLASS, classLoader),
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
                            (runCatching { XposedHelpers.getObjectField(binding, "mobileRoamingText") }
                                .getOrNull() as? View)?.let(presentation::hide)
                            (runCatching { XposedHelpers.callMethod(binding, "getRoamingSpace") }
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
    private fun hookHideNetworkActivityIndicator(classLoader: ClassLoader?) {
        var hookCount = 0

        XposedHelpers.findClassIfExists(OPLUS_MOBILE_BINDING_CLASS, classLoader)
            ?.declaredMethods
            ?.filter { method ->
                method.name == "updateDataActivity" &&
                    method.parameterTypes.contentEquals(arrayOf(Integer.TYPE))
            }
            ?.forEach { method ->
                val key = "systemui:hide-network-activity:mobile-binding:${method.toGenericString()}"
                if (!addHookKeyIfAbsent(key)) return@forEach
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.args[0] = 0
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        val binding = param.thisObject ?: return
                        (runCatching {
                            XposedHelpers.callMethod(binding, "getDataActivity")
                        }.getOrNull() as? View)?.let { activityView ->
                            activityView.visibility = View.GONE
                            activityView.alpha = 0f
                        }
                        logNetworkActivityIndicatorHidden("ColorOS mobile binding")
                    }
                })
                hookCount++
            }

        // ColorOS 17's stacked dual-SIM presentation is Compose-based and bypasses the regular
        // ImageView binder, so suppress both its visibility state and drawable resource.
        XposedHelpers.findClassIfExists(OPLUS_STACKED_MOBILE_ICON_VIEW_MODEL_CLASS, classLoader)
            ?.declaredMethods
            ?.filter { method ->
                method.parameterTypes.isEmpty() &&
                    (method.name == "getActivityContainerVisible" ||
                        method.name == "getActivityIndicatorIconResId")
            }
            ?.forEach { method ->
                val key = "systemui:hide-network-activity:stacked:${method.toGenericString()}"
                if (!addHookKeyIfAbsent(key)) return@forEach
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.result = if (method.returnType == java.lang.Boolean.TYPE) false else 0
                        logNetworkActivityIndicatorHidden("ColorOS 17 stacked view model")
                    }
                })
                hookCount++
            }

        // Identify Wi-Fi activity views by resource name, not one firmware's numeric IDs. Guard
        // only activity-only content because collectors can show the arrows again during traffic.
        arrayOf(WIFI_VIEW_BINDER_CLASS, OPLUS_WIFI_SIGNAL_EX_IMPL_CLASS).forEach { className ->
            val binderClass = XposedHelpers.findClassIfExists(className, classLoader)
                ?: return@forEach
            binderClass.declaredMethods
                .filter { method ->
                    (method.name == "bind" || method.name == "bindEx") &&
                        method.parameterTypes.firstOrNull()?.let { View::class.java.isAssignableFrom(it) } == true
                }
                .forEach { method ->
                    val key = "systemui:hide-network-activity:wifi:${method.toGenericString()}"
                    if (!addHookKeyIfAbsent(key)) return@forEach
                    XposedBridge.hookMethod(method, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val root = param.args.firstOrNull() as? View ?: return
                            if (guardWifiActivityViews(root)) {
                                logNetworkActivityIndicatorHidden("Wi-Fi activity views")
                            }
                        }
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
        val originalVisibility = activityViews.map { it to it.visibility }

        fun hideActivityViews() {
            activityViews.forEach { view ->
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
        guardedWifiActivityRoots[root] = WifiGuard(layout, drawing, observer, originalVisibility)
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

        XposedHelpers.findClassIfExists(GLOBAL_ACTIONS_DIALOG_LITE_CLASS, classLoader)?.let { dialogClass ->
            val key = "systemui:native-power-menu:dialog-constructors"
            if (addHookKeyIfAbsent(key)) {
                XposedBridge.hookAllConstructors(dialogClass, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        observedNativePowerMenuDialog = param.thisObject
                    }
                })
                hookCount += dialogClass.declaredConstructors.size
            }
        }

        NATIVE_POWER_MENU_PROVIDER_HOLDER_CLASSES.forEach { className ->
            val holderClass = XposedHelpers.findClassIfExists(className, classLoader)
                ?: return@forEach
            val key = "systemui:native-power-menu:provider:$className"
            if (!addHookKeyIfAbsent(key)) return@forEach
            XposedBridge.hookAllConstructors(holderClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val holder = param.thisObject ?: return
                    runCatching {
                        XposedHelpers.getObjectField(holder, "globalActionsDialogLiteProvider")
                    }.getOrNull()?.let { provider ->
                        nativePowerMenuProvider = provider
                    }
                }
            })
            hookCount += holderClass.declaredConstructors.size
        }

        val implementationClass = XposedHelpers.findClassIfExists(
            GLOBAL_ACTIONS_IMPL_CLASS,
            classLoader,
        ) ?: run {
            log("SystemUI native power menu unavailable: GlobalActionsImpl missing")
            return
        }
        implementationClass.declaredMethods
            .filter { method ->
                method.name == "showGlobalActions" || method.name == "showOrHideGlobalActions"
            }
            .forEach { method ->
                val key = "systemui:native-power-menu:route:${method.toGenericString()}"
                if (!addHookKeyIfAbsent(key)) return@forEach
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val host = param.thisObject ?: return
                        if (!showNativePowerMenu(host)) return
                        param.result = null
                    }
                })
                hookCount++
            }
        log("SystemUI native power menu hooks: $hookCount")
    }

    private fun showNativePowerMenu(host: Any): Boolean {
        val context = runCatching {
            XposedHelpers.getObjectField(host, "mContext") as? Context
        }.getOrNull() ?: return false
        val dialog = obtainNativePowerMenuDialog() ?: return false
        return runCatching {
            val displayId = (XposedHelpers.callMethod(context, "getDisplayId") as? Int) ?: 0
            XposedHelpers.callMethod(dialog, "showOrHideDialog", null, displayId)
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
                    XposedHelpers.callMethod(provider, "get")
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
        val featureOptionClass = XposedHelpers.findClassIfExists(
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
                if (!addHookKeyIfAbsent(key)) return@forEach
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!isInternationalNotificationStyleScopeActive()) return
                        if (internationalNotificationStyleApplied.compareAndSet(false, true)) {
                            log("SystemUI notification pipeline switched to global sections")
                        }
                        param.result = true
                    }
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
            val targetClass = XposedHelpers.findClassIfExists(className, classLoader)
                ?: return@forEach
            targetClass.declaredMethods
                .filter { method -> method.name in methodNames }
                .forEach { method ->
                    val key = "systemui:notification-style:scope:${method.toGenericString()}"
                    if (!addHookKeyIfAbsent(key)) return@forEach
                    XposedBridge.hookMethod(method, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            enterInternationalNotificationStyleScope()
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            exitInternationalNotificationStyleScope()
                        }
                    })
                    hookCount++
                }
        }

        // Older SystemUI builds consume this provider value directly. ColorOS 17 keeps the
        // query but discards its result, so the scoped pipeline hooks above are required.
        val providerClass = XposedHelpers.findClassIfExists(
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
                if (!addHookKeyIfAbsent(key)) return@forEach
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args.none { it == ORIGIN_NOTIFICATION_BEHAVIOR_FEATURE }) return
                        param.result = true
                    }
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
        val featureOptionClass = XposedHelpers.findClassIfExists(
            "com.oplusos.systemui.common.feature.FeatureOption",
            classLoader
        ) ?: return
        val methods = featureOptionClass.declaredMethods.filter { method ->
            method.name == "isExpRegion" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == Boolean::class.javaPrimitiveType
        }
        methods.forEach { method ->
            val key = "force_native_clipboard_overlay|${method.declaringClass.name}|${method.name}"
            if (!addHookKeyIfAbsent(key)) return@forEach
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (
                        LspConfig.isSystemUiForceNativeClipboardOverlayEnabledXposed() &&
                        isClipboardPrimaryClipChangedCall()
                    ) {
                        param.result = true
                    }
                }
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

    private fun addHookKeyIfAbsent(key: String): Boolean {
        return installedHookKeys.add(key)
    }
}

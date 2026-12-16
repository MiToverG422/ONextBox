package com.mi.onextbox.lsp

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.View
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.ModernReflect as Reflect
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap

internal fun fluidCloudAnimationPolicy(loader: ClassLoader): java.lang.reflect.Method {
    val scrim = Reflect.findClass("com.oplusos.systemui.common.util.ScrimUtil", loader)
    return try {
        scrim.getDeclaredMethod("isBPAnimLevel", Boolean::class.javaPrimitiveType)
    } catch (_: NoSuchMethodException) {
        scrim.getDeclaredMethod("isBPAnimLevel")
    }.apply { isAccessible = true }
}

/** Unifies card backgrounds while preserving native layout, controls and content transitions. */
internal object FluidCloudMaterialHooker {
    private const val TAG = "ONextBox-FluidMaterial"
    private const val STATE = "fluid-material:views"
    private val installed = ConcurrentHashMap.newKeySet<ClassLoader>()
    private val pluginLoaders = ConcurrentHashMap.newKeySet<ClassLoader>()
    private val diagnosed = ConcurrentHashMap.newKeySet<String>()
    private val applied = ConcurrentHashMap.newKeySet<String>()
    private lateinit var material: FluidCloudNotificationMaterial
    private lateinit var expandedMaterial: FluidCloudExpandedMaterialHooks
    @Volatile private var materialOwner: HookActivationScope? = null

    fun hook(loader: ClassLoader) {
        // The plugin factory can run before the feature is enabled. Record its loader
        // here so the first live enable can bind an already loaded plugin.
        HotReloadLifecycle.registerReplay("fluid-material:plugins",
            capture = { pluginLoaders.toTypedArray() },
            replay = { saved -> (saved as? Array<*>)?.filterIsInstance<ClassLoader>()?.forEach(::rememberPlugin) })
        watchPluginFactory(loader)
        SystemUiHookActivation.installReversible(STATE, setOf(LspConfig.KEY_FLUID_CLOUD_MATERIAL), ::enabled) {
            installMaterialHooks(loader)
        }
    }

    private fun installMaterialHooks(loader: ClassLoader) {
        material = FluidCloudNotificationMaterial(loader, ::diagnose)
        expandedMaterial = FluidCloudExpandedMaterialHooks(::enabled, ::logged, ::diagnose)
        HotReloadLifecycle.register(STATE,
            capture = { material.captureReloadState() },
            detach = { material.releaseAll() },
            restore = { material.restoreReloadState(it) })
        HotReloadLifecycle.registerReplay("fluid-material:expanded-backgrounds",
            capture = { expandedMaterial.captureReloadState() },
            replay = { expandedMaterial.restoreReloadState(it) })
        installNormalNotificationAod(loader)
        installPanelMaterial(loader)
        installFlashlightMaterial(loader)
        val owner = checkNotNull(HookActivationScope.current)
        owner.own {
            if (materialOwner === owner) {
                materialOwner = null
                installed.clear()
            }
        }
        materialOwner = owner
        pluginLoaders.forEach(::installPlugin)
    }

    private fun rememberPlugin(loader: ClassLoader) {
        pluginLoaders += loader
        // The factory callback can run long after initial activation. Its hooks must
        // belong to that activation too, or they survive every later disable.
        materialOwner?.run { installPlugin(loader) }
    }

    private fun watchPluginFactory(loader: ClassLoader) {
        runCatching {
            val factory = Reflect.findClass("com.android.systemui.shared.plugins.PluginInstance\$PluginFactory", loader)
            for (name in listOf("createClassLoader", "createPluginContext")) {
                val method = factory.getDeclaredMethod(name)
                ModernHookRegistry.installFast("$TAG:factory:$name", method, XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val info = Reflect.getObjectField(requireNotNull(chain.thisObject), "pluginAppInfo") as? ApplicationInfo
                        if (info?.packageName == FluidCloudMaterialRules.PLUGIN_PACKAGE) {
                            val pluginLoader = (result as? ClassLoader) ?: (result as? Context)?.classLoader
                            pluginLoader?.let(::rememberPlugin)
                        }
                    }.onFailure { diagnose("Plugin material hook unavailable", it) }
                    result
                })
            }
            HookLog.i(TAG, "Watching native Fluid Cloud plugin loader")
        }.onFailure { diagnose("Cannot observe Fluid Cloud plugin", it) }
    }

    private fun installNormalNotificationAod(loader: ClassLoader) = runCatching {
        val scope = FluidCloudAodColorScope()
        val color = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NormalBgAodColor", loader)
        val wrapper = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NormalBgAodWrapper", loader)
        val background = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NotificationAodBackgroundChanger", loader)
        val row = Reflect.findClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", loader)
        val update = wrapper.getDeclaredMethod("updateColor", color, Float::class.javaPrimitiveType)
        val getColor = color.getDeclaredMethod("getColor", Float::class.javaPrimitiveType)
        val getStart = color.getDeclaredMethod("getStart")
        val constants = Reflect.findClass("com.oplus.systemui.notification.aod.notification.AodBgConstants", loader)
        val empty = constants.getDeclaredMethod("getEMPTY").invoke(constants.getField("INSTANCE").get(null))
        val changeBackground = background.getDeclaredMethod("changeAodViewColor", row, Float::class.javaPrimitiveType)
        ModernHookRegistry.installFast("$TAG:normal:aodColor", getColor, XposedInterface.Hooker { chain ->
            // Returning the captured recipe also retains shader parameters without running
            // the native dark-color interpolation. CustomRowBgAodWrapper is outside this scope.
            if (scope.preservesColor(chain.thisObject)) getStart.invoke(chain.thisObject) else chain.proceed()
        })
        ModernHookRegistry.installFast("$TAG:normal:aodMask", changeBackground, XposedInterface.Hooker { chain ->
            if (!scope.preservesBackground()) return@Hooker chain.proceed()
            // Native zero-progress cleanup clears normal, overlay and animated group masks.
            // This method handles backgrounds only; text/effect progress remains unchanged.
            val args = chain.args.toTypedArray()
            args[1] = 0f
            chain.proceed(args)
        })
        ModernHookRegistry.installFast("$TAG:normal:aodUpdate", update, XposedInterface.Hooker { chain ->
            // Keep the real fraction for setAodState, dirty tracking and native stack caches.
            // EMPTY is used when no supported native renderer exists; retain its AOD fallback.
            val nativeColor = chain.getArg(0)
            val activeColor = if (enabled() && getStart.invoke(nativeColor) !== empty) nativeColor else null
            scope.duringUpdate(activeColor) { chain.proceed() }
        })
        ModernHookRuntime.requireModule().deoptimize(getColor)
        ModernHookRuntime.requireModule().deoptimize(changeBackground)
        wrapper.declaredMethods.filter { it.name == "updateColor" }.forEach {
            ModernHookRuntime.requireModule().deoptimize(it)
        }
        val changer = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NotificationDetailColorChanger", loader)
        changer.declaredMethods.filter { it.name in listOf("changeAodColor", "changeAodViewColor") }.forEach {
            ModernHookRuntime.requireModule().deoptimize(it)
        }
        logged("normal:aod", "Ordinary notification AOD preserves awake background colors with native content/effect fading")
    }.onFailure { diagnose("Ordinary notification AOD material hook unavailable", it) }

    private fun installPanelMaterial(loader: ClassLoader) {
        runCatching {
            val changer = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NotificationDetailColorChanger", loader)
            val row = Reflect.findClass("com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow", loader)
            val method = changer.getDeclaredMethod("changeAodCustomRowColor", row, Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            ModernHookRegistry.installFast("$TAG:panel:aodProgress", method, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                runCatching {
                    val view = chain.getArg(0) as? View ?: return@runCatching
                    // Removal/idle callbacks may pass zero while the global AOD is still active.
                    val fraction = (chain.getArg(1) as? Number)?.toFloat()
                    if (material.updatePanelAod(view, fraction)) logged("panel:aod", "Fluid Cloud AOD preserves unified background colors with native content/effect fading")
                }
                    .onFailure { diagnose("Cannot synchronize Fluid Cloud AOD material", it) }
                result
            })
            changer.declaredMethods.filter { it.name == "changeAodCustomRowColor" }.forEach {
                ModernHookRuntime.requireModule().deoptimize(it)
            }
            val transition = Reflect.findClass("com.oplus.systemui.notification.aod.notification.NotificationAodTransition", loader)
            transition.declaredMethods.filter { it.name in listOf("applyProgressToChildView", "onProgressChanged", "notifyDataChanged") }
                .forEach { ModernHookRuntime.requireModule().deoptimize(it) }
        }.onFailure { diagnose("Fluid Cloud AOD transition hook unavailable", it) }
        // Expanded cards do not participate in ViewBlurManager's native row refresh list.
        // Propagate resource/motion changes and animated BP tint changes without rebuilding
        // the proxy or recalculating geometry on every frame.
        for ((className, methodName, geometry) in listOf(
            Triple("com.oplus.systemui.notification.blur.ViewBlurManager", "updateResource", true),
            Triple("com.oplus.systemui.notification.blur.ViewBlurManager", "updateRowsBlur", true),
            Triple("com.oplus.systemui.notification.color.MaterialColorManager", "setCurrentMaterialColor", false),
        )) runCatching {
            val target = Reflect.findClass(className, loader)
            target.declaredMethods.filter { it.name == methodName }.forEach { method ->
                ModernHookRegistry.installFast("$TAG:style:$methodName", method, XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    if (enabled()) {
                        if (geometry) material.invalidateStyle() else material.invalidateColors()
                    }
                    result
                })
                ModernHookRuntime.requireModule().deoptimize(method)
            }
        }.onFailure { diagnose("Notification style refresh unavailable: $methodName", it) }
        // CUSTOM is the native notification row type used by Seedling/Fluid Cloud templates.
        for ((className, names) in listOf(
            "com.oplus.systemui.notification.blur.ViewBlurManager" to listOf("getMixConfig"),
            "com.oplus.systemui.notification.blur.NotificationPlatFormBlurParamsManager" to
                listOf("getGradientStrokeLineParams", "getInnerShadowParams"),
        )) runCatching {
            val target = Reflect.findClass(className, loader)
            val notification = Reflect.findClass("com.oplus.systemui.notification.blur.ViewBlurManager\$CardType", loader)
            for (name in names) {
                val method = target.declaredMethods.single { it.name == name && it.parameterCount == 2 }
                ModernHookRegistry.installFast("$TAG:panel:$name", method, XposedInterface.Hooker { chain ->
                    if (name == "getMixConfig") chain.thisObject?.let(material::observeManager)
                    val type = chain.getArg(0) as? Enum<*>
                    if (!FluidCloudMaterialRules.shouldUseNotificationMaterial(enabled(), type?.name)) return@Hooker chain.proceed()
                    val args = chain.args.toTypedArray()
                    args[0] = notification.getField(FluidCloudMaterialRules.NOTIFICATION_CARD).get(null)
                    logged("panel", "Panel Fluid Cloud cards use ordinary notification material")
                    chain.proceed(args)
                })
            }
            // These small helpers can be inlined into native proxy creation/update.
            target.declaredMethods.filter { it.name in listOf("requireBlurProxyForView", "updatePlatformBlurParams") }
                .forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
        }.onFailure { diagnose("Panel notification material hook unavailable: $className", it) }

        runCatching {
            val handler = Reflect.findClass("com.oplus.systemui.notification.row.NotificationBackgroundCustomRowHandler", loader)
            for (method in handler.declaredMethods.filter { it.name in setOf("getContentBgColor", "getGradientBgColors") }) {
                ModernHookRegistry.installFast("$TAG:panel:${method.name}", method, XposedInterface.Hooker { chain ->
                    if (enabled() && material.ready()) null else chain.proceed()
                })
            }
            // Already bound rows may retain a parsed gradient across a module reload.
            handler.declaredMethods.singleOrNull { it.name == "applyGradientColorsWithFade" }?.let { fade ->
                ModernHookRegistry.installFast("$TAG:panel:gradientFade", fade, XposedInterface.Hooker { chain ->
                    if (enabled() && material.ready()) null else chain.proceed()
                })
            }
            handler.declaredMethods.filter { it.name in listOf("parseData", "updateDrawableMetaColor", "needDrawBgColorByMetaBall") }
                .forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
        }.onFailure { diagnose("Panel template tint hook unavailable", it) }

        runCatching {
            val manager = Reflect.findClass("com.oplus.systemui.notification.blur.ViewBlurManager", loader)
            val method = manager.getDeclaredMethod("customCardPlatformMixConfig")
            ModernHookRegistry.installFast("$TAG:panel:immersiveMix", method, XposedInterface.Hooker { chain ->
                // OplusCustomRow bypasses getMixConfig during every immersive update. Returning
                // the ordinary shader also prevents its legacy BlurMixMulti color interpolation
                // from writing the dark custom recipe back into the native proxy.
                val replacement = if (enabled()) runCatching {
                    material.panelMix(requireNotNull(chain.thisObject))
                }.onFailure { diagnose("Cannot replace immersive custom mix", it) }.getOrNull() else null
                replacement ?: chain.proceed()
            })
            val row = Reflect.findClass("com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow", loader)
            val progress = row.getDeclaredMethod("setImmersiveProgress", Float::class.javaPrimitiveType)
            ModernHookRegistry.installFast("$TAG:panel:immersiveMask", progress, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                if (enabled()) runCatching {
                    val view = Reflect.getObjectField(requireNotNull(chain.thisObject), "mBackgroundNormal") as? View
                        ?: return@runCatching
                    if (!material.available(view)) return@runCatching
                    val extension = Reflect.callMethod(view, "getExt") ?: return@runCatching
                    val proxy = Reflect.callMethod(extension, "getViewBlurProxy") ?: return@runCatching
                    if (!material.isPanelMaterialActive(proxy)) return@runCatching
                    // Only remove the redundant solid immersive mask when a real notification
                    // renderer is active. Native fallback and parent/gesture alpha stay untouched.
                    val config = Reflect.callMethod(proxy, "getBlurConfig")
                    val ordinary = material.panelMix()
                    if (config != null && ordinary != null && Reflect.callMethod(config, "getPlatformMixConfig") != ordinary) {
                        Reflect.callMethod(config, "setPlatformMixConfig", ordinary)
                        Reflect.callMethod(proxy, "applyBlurConfig")
                    }
                    Reflect.callMethod(extension, "setTempDrawable", null)
                    (Reflect.callMethod(view, "getCustomBackground") as? Drawable)?.alpha = 255
                    logged("immersive", "Panel immersive updates preserve notification shader; extra dark mask removed")
                }.onFailure { diagnose("Cannot clear immersive custom mask", it) }
                result
            })
            ModernHookRuntime.requireModule().deoptimize(progress)
        }.onFailure { diagnose("Immersive card material hook unavailable", it) }

        runCatching {
            val config = Reflect.findClass("com.oplusos.systemui.common.blurability.BlurConfig", loader)
            val custom = Reflect.findClass("com.oplus.systemui.notification.blur.ViewBlurManager\$CardType", loader)
                .getField(FluidCloudMaterialRules.CUSTOM_CARD).get(null) as Enum<*>
            val setter = config.declaredMethods.single { it.name == "setPlatformMixConfig" && it.parameterCount == 1 }
            ModernHookRegistry.installFast("$TAG:panel:preserveMix", setter, XposedInterface.Hooker { chain ->
                val replacement = if (enabled()) runCatching {
                    if (Reflect.callMethod(chain.thisObject, "getCardType") != custom.ordinal) null else material.panelMix()
                }.onFailure { diagnose("Cannot preserve ordinary notification mix", it) }.getOrNull() else null
                if (replacement == null) chain.proceed() else {
                    val args = chain.args.toTypedArray()
                    args[0] = replacement
                    chain.proceed(args)
                }
            })
            Reflect.findClass("com.oplus.systemui.notification.blur.ViewBlurManager", loader).declaredMethods
                .filter { it.name == "updatePlatformBlurParams" }
                .forEach { ModernHookRuntime.requireModule().deoptimize(it) }
        }.onFailure { diagnose("Notification mix write protection unavailable", it) }

        runCatching {
            val gate = FluidCloudPanelDrawGate()
            val aodScope = FluidCloudAodDrawScope()
            val extension = Reflect.findClass("com.oplus.systemui.statusbar.notification.row.NotificationBackgroundViewExtImp", loader)
            val row = Reflect.findClass("com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow", loader)
            val draw = extension.getDeclaredMethod("draw", Canvas::class.java, Drawable::class.java)
            val policy = fluidCloudAnimationPolicy(loader)
            val aodMask = extension.getDeclaredMethod("getPanoramicAodDrawable")
            ModernHookRegistry.installFast("$TAG:panel:aodMask", aodMask, XposedInterface.Hooker { chain ->
                if (aodScope.hidesMask(chain.thisObject)) null else chain.proceed()
            })
            ModernHookRegistry.installFast("$TAG:panel:drawDispatch", policy, XposedInterface.Hooker { chain ->
                // Only the first dispatch check in this exact native draw chooses the CUSTOM
                // solid/MetaBall shortcut. Later animation, stacking and AOD checks remain native.
                if (gate.consumeCustomBackgroundBypass()) false else chain.proceed()
            })
            ModernHookRegistry.installFast("$TAG:panel:draw", draw, XposedInterface.Hooker { chain ->
                var extension: Any? = null
                var proxy: Any? = null
                val use = if (enabled()) runCatching {
                    val receiver = requireNotNull(chain.thisObject)
                    val view = Reflect.callMethod(receiver, "getBgView") as? View ?: return@runCatching false
                    if (!row.isInstance(view.parent) || !material.available(view)) return@runCatching false
                    val nativeProxy = Reflect.callMethod(receiver, "getViewBlurProxy") ?: return@runCatching false
                    if (!material.isPanelMaterialActive(nativeProxy)) return@runCatching false
                    material.preparePanel(view, nativeProxy)
                    extension = receiver
                    proxy = nativeProxy
                    true
                }.onFailure { diagnose("Cannot select panel notification draw path", it) }.getOrDefault(false) else false
                if (use) logged("draw", "Fluid Cloud panel background uses the ordinary notification draw path")
                val result = aodScope.duringDraw(if (use && material.hasPanelAodMaterial(requireNotNull(extension))) extension else null) {
                    gate.duringDraw(use) { chain.proceed() }
                }
                if (use) runCatching {
                    material.drawPanelColor(chain.getArg(0) as Canvas, requireNotNull(extension), requireNotNull(proxy))
                }.onFailure { diagnose("Cannot draw native notification material color", it) }
                result
            })
            ModernHookRuntime.requireModule().deoptimize(draw)
            ModernHookRuntime.requireModule().deoptimize(aodMask)
        }.onFailure { diagnose("Panel background dispatch hook unavailable", it) }
    }

    private fun installFlashlightMaterial(loader: ClassLoader) = runCatching {
        val flashlight = FluidCloudFlashlightMaterial(::enabled, material::flashlightMix)
        val target = Reflect.findClass("com.oplus.systemui.qs.detail.flashlight.FlashlightCardBgDrawableUtils", loader)
        val method = target.getDeclaredMethod("create", View::class.java)
        ModernHookRegistry.installFast("$TAG:qs:flashlight", method, XposedInterface.Hooker { chain ->
            val original = chain.proceed()
            val view = chain.getArg(0) as? View ?: return@Hooker original
            if (!enabled()) {
                material.release(view)
                return@Hooker original
            }
            runCatching {
                if (original is Drawable && material.available(view) &&
                    flashlight.apply(original, view.context)) {
                    logged("qs", "Flashlight native corner/launch chain retained; notification color inputs applied")
                }
            }.onFailure { diagnose("Cannot update control-center card", it) }
            // Returning a generic MaterialDrawable hides PathCornerDrawable from the
            // launch controller, causing its 53dp fallback radius and an end-frame snap.
            original
        })
        val caller = Reflect.findClass("com.oplus.systemui.qs.detail.flashlight.OplusQSFlashlightDetailView", loader)
        caller.declaredMethods.filter { it.name in listOf("inflateSecondaryLayout", "onConfigurationChanged") }
            .forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
    }.onFailure { diagnose("Control-center flashlight material hook unavailable", it) }

    private fun installPlugin(loader: ClassLoader) {
        if (HotReloadLifecycle.isRetiring) return
        if (!installed.add(loader)) return
        val prefix = "$TAG:plugin:${System.identityHashCode(loader)}"
        // Do not clear native template layers if this plugin's replacement inputs failed.
        val layout = expandedMaterial.install(loader, prefix).getOrElse {
            installed.remove(loader)
            // Older versions hooked the shared setter even when builder lookup failed.
            // Retire that orphan only if no plugin successfully rebinds it during replay.
            ModernHotReloadSession.current?.retireStableHooks(setOf(
                ModernHookRegistry.FEATURE_ID_PREFIX + "$TAG:expanded:params",
            ))
            return
        }
        installTemplates(loader, prefix, layout)
        FluidCloudTemplateMaterialHooks.install(loader, prefix, layout, material, ::enabled, ::logged, ::diagnose)
    }

    private fun installTemplates(loader: ClassLoader, prefix: String, layout: FluidCloudPluginLayout) {
        runCatching {
            val target = Reflect.findClassIfExists(FluidCloudMaterialRules.SINGLE_BACKGROUND, loader)
                ?: Reflect.findClass("${FluidCloudMaterialRules.PAGE_PACKAGE}.SingleCardPage\$bind\$1\$5\$4", loader)
            val method = target.getDeclaredMethod("invokeSuspend", Any::class.java)
            ModernHookRegistry.installFast("$prefix:single", method, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                runCatching {
                    val page = Reflect.getObjectField(requireNotNull(chain.thisObject), "this\$0")!!
                    clearTemplate(Reflect.getObjectField(page, "k") as View)
                }.onFailure { diagnose("Cannot clear single-card template background", it) }
                result
            })
        }.onFailure { diagnose("Single-card template hook unavailable", it) }
        runCatching {
            val target = Reflect.findClass(layout.miniBackground, loader)
            val method = target.declaredMethods.single { it.name == "a" && it.parameterCount == 2 }
            val branchField = if (layout.merged) "c" else "b"
            val pageField = if (layout.merged) "d" else "c"
            ModernHookRegistry.installFast("$prefix:mini", method, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                runCatching {
                    val receiver = requireNotNull(chain.thisObject)
                    val branch = (Reflect.getObjectField(receiver, branchField) as Number).toInt()
                    if (FluidCloudMaterialRules.shouldClearMiniBackground(enabled(), branch)) {
                        val page = Reflect.getObjectField(receiver, pageField)!!
                        clearTemplate(Reflect.getObjectField(page, "k") as View)
                    }
                }.onFailure { diagnose("Cannot clear mini-card template background", it) }
                result
            })
        }.onFailure { diagnose("Mini-card template hook unavailable", it) }
    }

    private fun clearTemplate(view: View) {
        if (expandedMaterial.retainBackground(view)) return
        if (enabled() && material.available(view)) material.clearTemplate(view)
    }

    @Suppress("DiscouragedApi")
    private fun dimension(context: Context, name: String, packageName: String): Float {
        val id = context.resources.getIdentifier(name, "dimen", packageName)
        require(id != 0) { "Missing native dimension $name" }
        return context.resources.getDimension(id)
    }

    private fun enabled() = !HotReloadLifecycle.isRetiring && LspConfig.isFluidCloudMaterialEnabledXposed()
    private fun logged(key: String, message: String) {
        if (applied.add(key)) HookLog.i(TAG, message)
    }
    private fun diagnose(message: String, error: Throwable) {
        if (diagnosed.add(message)) HookLog.w(TAG, message, error)
    }
}

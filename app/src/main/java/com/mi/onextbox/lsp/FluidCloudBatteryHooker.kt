package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface

// Battery percentage outside the icon while Fluid Cloud is visible.
internal object FluidCloudBatteryHooker {
    private const val TAG = "ONextBox-FluidBattery"
    private const val BATTERY_PACKAGE = "com.oplus.systemui.statusbar.pipeline.battery"

    fun hookOxygen15(loader: ClassLoader) {
        SystemUiHookActivation.installReversible("fluid-battery:o15", setOf("systemui_fluid_cloud_battery"),
            LspConfig::isFluidCloudBatteryEnabledXposed) { late ->
            install(loader)
            bindOxygen15BatteryViews(loader, late)
        }
    }

    private fun bindOxygen15BatteryViews(loader: ClassLoader, late: Boolean) {
        runCatching {
            val meter = loader.loadClass("$BATTERY_PACKAGE.ui.view.StatBatteryMeterView")
            val hiddenAreas = meter.getDeclaredField("hiddenAreas").apply { isAccessible = true }
            val onHiddenChanged = meter.getDeclaredMethod("onHiddenChanged", ArrayList::class.java)
            fun refresh() {
                SystemUiWindowViews.find(loader, meter::isInstance).forEach { view ->
                    runCatching {
                        val areas = hiddenAreas.get(view) as? List<*> ?: return@forEach
                        // The host clears its list before adding the supplied rectangles.
                        onHiddenChanged.invoke(view, ArrayList(areas))
                    }.onFailure { HookLog.w(TAG, "Battery view refresh unavailable", it) }
                }
            }
            HotReloadLifecycle.register("$TAG:o15:views", detach = ::refresh, resumeAfterRejection = ::refresh)
            if (late || HotReloadLifecycle.isStaging) HotReloadLifecycle.afterCommit(::refresh)
        }.onFailure { HookLog.w(TAG, "Battery views will refresh on the next status bar change", it) }
    }

    fun hook(classLoader: ClassLoader) {
        if (!LspConfig.isFluidCloudBatteryEnabledXposed()) return
        install(classLoader)
    }

    private fun install(classLoader: ClassLoader) {
        val key = "$TAG@${System.identityHashCode(classLoader)}:"
        runCatching {
            val modelClass = ModernReflect.findClass("$BATTERY_PACKAGE.data.model.BatteryStyleModel", classLoader)
            val viewModelClass = ModernReflect.findClass(
                "$BATTERY_PACKAGE.ui.viewmodel.LocationBasedBatteryViewModel", classLoader,
            )
            val capsuleShowing = modelClass.getDeclaredMethod("getCapsuleShowing")
            val percentStyle = modelClass.getDeclaredMethod("getPercentStyle")
            val iconStyle = modelClass.getDeclaredMethod("getIconStyle")
            val forceStyle = viewModelClass.getDeclaredMethod("setForceShowStyle", Integer.TYPE)
            val interactorField = viewModelClass.getDeclaredField("interactor").apply { isAccessible = true }

            ModernHookRegistry.installFast(
                "${key}forceStyle", forceStyle,
                XposedInterface.Hooker { chain ->
                    val requested = chain.getArg(0) as? Int ?: return@Hooker chain.proceed()
                    if (requested != 1 || !LspConfig.isFluidCloudBatteryEnabledXposed()) {
                        return@Hooker chain.proceed()
                    }
                    val replacement = runCatching {
                        val interactor = interactorField.get(chain.thisObject)
                        val styleFlow = ModernReflect.callMethod(interactor, "getBatteryStyle")
                        val style = ModernReflect.callMethod(styleFlow, "getValue")
                        FluidCloudBatteryRules.forceShowStyle(
                            requested, true,
                            percentStyle.invoke(style) as? Int,
                            iconStyle.invoke(style) as? Int,
                        )
                    }.getOrDefault(requested)
                    if (replacement == requested) chain.proceed() else chain.proceed(arrayOf(replacement))
                },
            )
            ModernHookRegistry.installFast(
                "${key}capsuleShowing", capsuleShowing,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val original = result as? Boolean ?: return@Hooker result
                    if (!original || !LspConfig.isFluidCloudBatteryEnabledXposed()) return@Hooker original
                    runCatching {
                        FluidCloudBatteryRules.capsuleShowing(
                            original, true,
                            percentStyle.invoke(chain.thisObject) as? Int,
                            iconStyle.invoke(chain.thisObject) as? Int,
                        )
                    }.getOrDefault(original)
                },
            )
            HookLog.i(TAG, "Outside battery percentage hooks installed")
        }.onFailure {
            ModernHookRegistry.unhookPrefix(key)
            HookLog.w(TAG, "Outside battery percentage hooks unavailable", it)
        }
    }
}

package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.view.View
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.QsCornerReflect as Reflect

/** Suppress the key-triggered thin animation when requested. */
internal object SideVolumeAppearanceHooker {
    private const val SEEK = "com.oplus.systemui.volume.OplusVolumeSeekBar"
    private const val TAG = "ONextBox-SideVolumeAppearance"
    private const val VIEWS = "volume:appearance-views"
    private var reported = false

    private fun diagnose(error: Throwable) {
        if (!reported) { reported = true; HookLog.w(TAG, "Volume width adapter unavailable", error) }
    }

    fun hook(loader: ClassLoader) = SystemUiHookActivation.installReversible(
        "$VIEWS:views", SideVolumeAppearanceSettings.keys, SideVolumeAppearanceSettings::enabledXposed,
    ) { late -> install(loader, late) }

    private fun install(loader: ClassLoader, late: Boolean) {
        val seekType = Reflect.findClassIfExists(SEEK, loader) ?: return
        val observers = QsCornerViewObservers(VIEWS,
            configurationToken = { SideVolumeAppearanceSettings.configurationTokenXposed() },
            settingsKeys = SideVolumeAppearanceSettings.keys,
        ) { view ->
            if (SideVolumeAppearanceSettings.enabledXposed() &&
                ((Reflect.getObjectField(view, "mThickType") as Number).toInt() != 0 ||
                    Reflect.callMethod(view, "getHasEnlarge") == true)) {
                Reflect.callMethod(view, "resetSeekBar")
            }
            true
        }
        seekType.declaredConstructors.forEach { constructor ->
            // Percentage and width both observed this constructor on older generations.
            val slot = if (ModernHotReloadSession.current?.hasPreviousPositionalSlot(constructor, 1) == true) 1 else 0
            ModernHookRegistry.installFastMigrating("$TAG:observe:${constructor.toGenericString()}", constructor, slot,
                HookInterceptor(
                    after = fun(param: HookCall) {
                        if (param.throwable == null) (param.thisObject as? View)?.let(observers::watch)
                    },
                ))
        }
        val dialog = Reflect.findClassIfExists("com.oplus.systemui.volume.OplusVolumeDialogImpl", loader)
        dialog?.declaredMethods?.filter { it.name in setOf("startThickAnim", "startKeyDownTransAnim") &&
            it.parameterCount == 1 }?.forEach { method ->
            ModernHookRegistry.installFastMigrating("$TAG:keep-wide:${method.name}", method, 0) { chain ->
                if (SideVolumeAppearanceSettings.enabledXposed() && chain.getArg(0) == true) null else chain.proceed()
            }
            runCatching { ModernHookRuntime.requireModule().deoptimize(method) }.onFailure(::diagnose)
        }
        if (late) SystemUiWindowViews.find(loader, seekType::isInstance).forEach(observers::watch)
    }
}

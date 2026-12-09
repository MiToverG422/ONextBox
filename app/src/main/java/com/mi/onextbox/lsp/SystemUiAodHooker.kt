package com.mi.onextbox.lsp

import android.view.MotionEvent
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

/** API 102-native AOD hooks kept outside the main SystemUI feature dispatcher. */
internal object SystemUiAodHooker {
    private const val TAG = "ONextBox-LSP"
    private const val INIT_DARK_THRESHOLD = 40
    private const val BLACK_SCREEN_GESTURE_EVENT =
        "com.android.systemui.keyguard.OplusBlackScreenGestureEvent"
    private const val BRIGHTNESS_MIN = 0
    private const val BRIGHTNESS_MAX = 255
    private const val DOZE_SENSOR_SINGLE_TAP = 9
    private const val DOZE_SERVICE = "com.oplus.systemui.aod.OplusDozeServiceExImpl"
    private const val DISPLAY_UTIL = "com.oplus.systemui.aod.display.BaseDisplayUtil"
    private const val SMOOTH_CONTROLLER = "com.oplus.systemui.aod.display.SmoothTransitionController"
    private const val DOUBLE_CLICK_SLEEP = "com.oplus.systemui.keyguard.gesture.OplusDoubleClickSleep"
    private const val POWER_INTERACTOR = "com.android.systemui.power.domain.interactor.PowerInteractor"
    private const val DOZE_TRIGGERS = "com.android.systemui.doze.DozeTriggers"
    private const val PANORAMIC_OWNER = "aod:panoramic-support"

    private val brightnessArgs = ThreadLocal.withInitial<Array<Any?>> { arrayOfNulls(2) }
    private val singleClickCallbackClassNames = listOf(
        "com.oplus.systemui.aod.scene.AodViewSingleClickWakeUpHolder\$AodSingleClickWakeUpCallback",
        // ColorOS 16 panoramic AOD path.
        "com.oplus.systemui.aod.scene.PanoramicAodSingleClickWakeUpController\$PanoramicAodSingleClickWakeUpCallback",
        // ColorOS 17 moved panoramic gestures into a shared gesture controller.
        "com.oplus.systemui.aod.scene.PanoramicAodGestureController\$PanoramicAodGestureCallback",
        // ColorOS 17 normal AOD also routes single-tap wake through this controller.
        "com.oplus.systemui.aod.display.OplusWakeUpController\$AodSingleClickWakeUpCallback",
    )

    fun hookOxygen15(loader: ClassLoader) {
        SystemUiHookActivation.installReversible("aod:brightness", setOf("aod_enhance_enabled"), LspConfig::isAodEnhanceEnabledXposed) {
            val sensor = loader.loadClass("com.oplus.systemui.aod.sensor.OplusDozeLightController")
            val dark = sensor.getDeclaredField("isDarkEnv").apply { isAccessible = true }
            val ambient = sensor.getDeclaredMethod("setAodBrightness", Integer.TYPE)
            ModernHookRegistry.installFastMigrating("aod:o15:ambient", ambient, 0) { chain ->
                val configured = if (dark.getBoolean(chain.thisObject)) LspConfig.getAodInitDarkBrightnessXposed()
                    else LspConfig.getAodInitBrightBrightnessXposed()
                val original = chain.getArg(0) as Int
                if (original !in 0..255 || configured < 0) chain.proceed()
                else chain.proceed(arrayOf(FeatureSliderRules.initBrightness(original, configured)))
            }
            val output = loader.loadClass(DOZE_SERVICE).getDeclaredMethod("setDozeScreenBrightness", Integer.TYPE)
            ModernHookRegistry.installFastMigrating("aod:o15:running", output, 0) { chain ->
                val original = chain.getArg(0) as Int
                val multiplier = LspConfig.getAodRunningBrightnessMultiplierXposed()
                if (original !in 0..255 || multiplier <= 0f) chain.proceed()
                else chain.proceed(arrayOf((original * multiplier).toInt().coerceIn(0, 255)))
            }
        }
        SystemUiHookActivation.installReversible("aod:single-tap", setOf("aod_single_click_block"), LspConfig::isAodSingleClickBlockEnabledXposed) {
            report("com.android.systemui", "single-tap", installSingleTapBlock(loader))
        }
    }

    fun hook(classLoader: ClassLoader?, packageName: String) {
        SystemUiHookActivation.installReversible(
            "aod:brightness", setOf("aod_enhance_enabled"), LspConfig::isAodEnhanceEnabledXposed,
            legacyTarget = ::legacyBrightnessTarget,
        ) {
            report(packageName, "brightness", installBrightness(classLoader))
        }
        SystemUiHookActivation.installReversible(
            PANORAMIC_OWNER, setOf("aod_panoramic_support", "aod_settings_switch"),
            LspConfig::isAodAllDayUnlockEnabledXposed, legacyTarget = ::legacyPanoramicTarget,
        ) {
            report(packageName, "panoramic", installPanoramicSupport(classLoader))
        }
        SystemUiHookActivation.installReversible(
            "aod:single-tap", setOf("aod_single_click_block"), LspConfig::isAodSingleClickBlockEnabledXposed,
            legacyTarget = ::legacySingleTapTarget,
        ) {
            report(packageName, "single-tap", installSingleTapBlock(classLoader))
        }
    }

    private fun installBrightness(classLoader: ClassLoader?): Int {
        var installed = 0
        val dozeServiceClass = ModernReflect.findClassIfExists(
            DOZE_SERVICE,
            classLoader,
        )
        val dozeServiceMethods = dozeServiceClass
            ?.declaredMethods
            ?.filter { method ->
                method.name == "setBrightnessBeforeDozing" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == Integer.TYPE
            }
            .orEmpty()
        dozeServiceMethods.forEach { method ->
            val key = "aod:init:${method.declaringClass.name}#${method.name}"
            ModernHookRegistry.installFastMigrating(
                key,
                method,
                0,
                XposedInterface.Hooker { chain ->
                    val originalResult = chain.proceed()
                    if (!LspConfig.isAodEnhanceEnabledXposed()) {
                        originalResult
                    } else {
                        val brightness = originalResult as? Int
                        when {
                            brightness == null -> originalResult
                            // ColorOS 17 returns -1 for panoramic AOD to tell DozeService not to
                            // replace the panel-controlled brightness. Treating it as a dark
                            // ambient value breaks the panoramic transition.
                            brightness < BRIGHTNESS_MIN -> originalResult
                            else -> FeatureSliderRules.initBrightness(
                                brightness,
                                if (brightness < INIT_DARK_THRESHOLD) LspConfig.getAodInitDarkBrightnessXposed()
                                else LspConfig.getAodInitBrightBrightnessXposed(),
                            )
                        }
                    }
                },
            )
            installed++
        }

        val displayUtilClass = ModernReflect.findClassIfExists(
            DISPLAY_UTIL,
            classLoader,
        )
        val runningMethods = displayUtilClass
            ?.declaredMethods
            ?.filter { method ->
                method.name == "setDozeScreenBrightness" &&
                    method.parameterTypes.contentEquals(
                        arrayOf(java.lang.Float.TYPE, Integer.TYPE),
                    )
            }
            .orEmpty()
        runningMethods.forEach { method ->
            val key = "aod:running:${method.declaringClass.name}#${method.name}"
            ModernHookRegistry.installFastMigrating(
                key,
                method,
                0,
                XposedInterface.Hooker { chain ->
                    if (!LspConfig.isAodEnhanceEnabledXposed()) {
                        chain.proceed()
                    } else {
                        val originalNit = chain.getArg(0) as? Float
                        val originalBrightness = chain.getArg(1) as? Int
                        if (
                            originalNit == null ||
                            originalBrightness == null ||
                            originalBrightness < BRIGHTNESS_MIN ||
                            !originalNit.isFinite()
                        ) {
                            chain.proceed()
                        } else {
                            val multiplier = LspConfig.getAodRunningBrightnessMultiplierXposed()
                            if (multiplier == FeatureSliderRules.SYSTEM_DEFAULT_MULTIPLIER) return@Hooker chain.proceed()
                            val args = brightnessArgs.get()!!
                            args[0] = originalNit * multiplier
                            args[1] = (originalBrightness * multiplier)
                                .toInt()
                                .coerceIn(BRIGHTNESS_MIN, BRIGHTNESS_MAX)
                            try {
                                chain.proceed(args)
                            } finally {
                                args[0] = null
                                args[1] = null
                            }
                        }
                    }
                },
            )
            installed++
        }

        return installed
    }

    private fun installPanoramicSupport(classLoader: ClassLoader?): Int {
        var installed = 0
        val smoothController = ModernReflect.findClassIfExists(SMOOTH_CONTROLLER, classLoader) ?: return 0
        val allDaySupport = AodAllDaySupport(smoothController) { message -> HookLog.i(TAG, message) }
        HotReloadLifecycle.register(PANORAMIC_OWNER,
            capture = allDaySupport::capture,
            detach = allDaySupport::restoreStock,
            restore = { saved ->
                if (LspConfig.isAodAllDayUnlockEnabledXposed()) {
                    (saved as? Array<*>)?.forEach {
                        if (smoothController.isInstance(it)) allDaySupport.apply(it, enabled = true)
                    }
                }
            },
        )
        val smoothControllerCompanion = ModernReflect.findClassIfExists(
            "$SMOOTH_CONTROLLER\$Companion",
            classLoader,
        )
        val panoramicMethods = smoothControllerCompanion
            ?.declaredMethods
            ?.filter { method -> method.name == "getInstance" && method.returnType == smoothController }
            .orEmpty()
        panoramicMethods.forEach { method ->
            val key = "aod:panoramic:${method.declaringClass.name}#${method.name}"
            ModernHookRegistry.installFastMigrating(
                key,
                method,
                0,
                XposedInterface.Hooker { chain ->
                    val instance = chain.proceed()
                    allDaySupport.apply(instance, LspConfig.isAodAllDayUnlockEnabledXposed())
                    instance
                },
            )
            installed++
        }

        // getInstance precedes native initialization. Reapply after the native panel
        // capability calculation, and on subsequent lookups if the system resets it.
        val panoramicInitMethods = smoothController.declaredMethods.filter {
            it.name == "initSmoothTransitionState" && it.parameterTypes.isEmpty() &&
                it.returnType == java.lang.Void.TYPE
        }
        panoramicInitMethods.forEach { method ->
            runCatching {
                ModernHookRegistry.installFastMigrating(
                    "aod:panoramic-init:${method.declaringClass.name}#${method.name}", method, 0,
                    XposedInterface.Hooker { chain ->
                        // Give each native capability recomputation the original inputs.
                        allDaySupport.restoreStock(chain.thisObject)
                        val result = chain.proceed()
                        allDaySupport.apply(chain.thisObject, LspConfig.isAodAllDayUnlockEnabledXposed())
                        result
                    },
                )
                installed++
            }.onFailure { HookLog.i(TAG, "AOD all-day initialization hook failed: $it") }
        }
        if (panoramicInitMethods.isEmpty()) {
            HookLog.i(TAG, "AOD all-day initialization hook not matched; using controller lookup fallback")
        }

        return installed
    }

    private fun installSingleTapBlock(classLoader: ClassLoader?): Int {
        var installed = 0
        val singleClickCallbackClasses = singleClickCallbackClassNames.mapNotNull { className ->
            ModernReflect.findClassIfExists(className, classLoader)
        }
        singleClickCallbackClasses.forEach { callbackClass ->
            callbackClass.declaredMethods
                .filter { method ->
                    method.name == "onClick" &&
                        method.parameterTypes.size == 1 &&
                        method.parameterTypes[0].name == BLACK_SCREEN_GESTURE_EVENT &&
                        method.returnType == java.lang.Void.TYPE
                }
                .forEach { method ->
                    val key = "aod:single-click-action:${method.declaringClass.name}#${method.name}"
                    ModernHookRegistry.installFastMigrating(
                        key,
                        method,
                        0,
                        XposedInterface.Hooker { chain ->
                            // Gesture 16 must remain supported: the native dispatcher combines
                            // two single-tap events into gesture 1 before dispatching double-tap.
                            if (LspConfig.isAodSingleClickBlockEnabledXposed()) null
                            else chain.proceed()
                        },
                    )
                    installed++
                }
        }

        // Panoramic AOD normally wakes on the first tap and may not opt into double-tap
        // compatibility. When that wake action is blocked, let the native dispatcher route
        // the second tap to its existing double-tap callback, respecting the user's setting.
        val doubleTapCompatibilityMethods = singleClickCallbackClasses.mapNotNull { callbackClass ->
            runCatching { callbackClass.getMethod("isDoubleTapCompatible") }.getOrNull()
                ?.takeIf { method ->
                    method.parameterTypes.isEmpty() && method.returnType == java.lang.Boolean.TYPE
                }
        }.distinct()
        doubleTapCompatibilityMethods.forEach { method ->
            val key = "aod:double-tap-compat:${method.declaringClass.name}#${method.name}"
            ModernHookRegistry.installFastMigrating(
                key,
                method,
                0,
                XposedInterface.Hooker { chain ->
                    if (
                        LspConfig.isAodSingleClickBlockEnabledXposed() &&
                        singleClickCallbackClasses.any { it.isInstance(chain.thisObject) }
                    ) true else chain.proceed()
                },
            )
            installed++
        }

        return installed + hookSingleTapWakePaths(classLoader)
    }

    private fun report(packageName: String, group: String, count: Int) {
        HookLog.i(TAG, "SystemUI AOD $group: $count compatible hooks in $packageName")
    }

    private fun legacyBrightnessTarget(target: Executable): Boolean =
        target is Method && (
            target.matches(DOZE_SERVICE, "setBrightnessBeforeDozing", Integer.TYPE) ||
            target.matches(DISPLAY_UTIL, "setDozeScreenBrightness", target.returnType, java.lang.Float.TYPE, Integer.TYPE)
        )

    private fun legacyPanoramicTarget(target: Executable): Boolean =
        target is Method && (
            target.declaringClass.name == "$SMOOTH_CONTROLLER\$Companion" &&
                target.name == "getInstance" && target.returnType.name == SMOOTH_CONTROLLER ||
            target.matches(SMOOTH_CONTROLLER, "initSmoothTransitionState", Void.TYPE)
        )

    private fun legacySingleTapTarget(target: Executable): Boolean =
        target is Method && (
            target.declaringClass.name in singleClickCallbackClassNames && target.name == "onClick" &&
                target.returnType == Void.TYPE && target.parameterTypes.singleOrNull()?.name == BLACK_SCREEN_GESTURE_EVENT ||
            // The compatibility method can be inherited from the stock gesture callback base.
            target.name == "isDoubleTapCompatible" && target.parameterCount == 0 && target.returnType == java.lang.Boolean.TYPE ||
            target.matches("$DOUBLE_CLICK_SLEEP\$OnDoubleClickListener", "onSingleTapConfirmed", java.lang.Boolean.TYPE, MotionEvent::class.java) ||
            target.matches(POWER_INTERACTOR, "wakeUpIfDozing", Void.TYPE, String::class.java, Integer.TYPE) ||
            target.matches(DOZE_TRIGGERS, "gentleWakeUp", Void.TYPE, Integer.TYPE)
        )

    private fun Method.matches(owner: String, name: String, result: Class<*>, vararg arguments: Class<*>): Boolean =
        declaringClass.name == owner && this.name == name && returnType == result && parameterTypes.contentEquals(arguments)

    private fun hookSingleTapWakePaths(loader: ClassLoader?): Int {
        var count = 0
        fun install(owner: String, name: String, result: Class<*>, vararg args: Class<*>, hook: XposedInterface.Hooker) {
            val type = ModernReflect.findClassIfExists(owner, loader) ?: return
            val method = type.declaredMethods.firstOrNull {
                it.name == name && it.returnType == result && it.parameterTypes.contentEquals(args)
            } ?: return
            runCatching { ModernHookRegistry.installFastMigrating("aod:tap:$owner#$name", method, 0, hook) }
                .onSuccess { count++ }
                .onFailure { HookLog.w(TAG, "Cannot hook $owner#$name", it) }
        }

        val gesture = DOUBLE_CLICK_SLEEP
        val noninteractive = ModernReflect.findClassIfExists(gesture, loader)?.declaredMethods?.firstOrNull {
            it.name == "isNoninteractive" && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType &&
                java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        if (noninteractive != null) {
            install("$gesture\$OnDoubleClickListener", "onSingleTapConfirmed", java.lang.Boolean.TYPE, MotionEvent::class.java) { chain ->
                val event = chain.getArg(0) as? MotionEvent
                if (event != null && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
                    LspConfig.isAodSingleClickBlockEnabledXposed() &&
                    runCatching { noninteractive.invoke(null) == true }.getOrDefault(false)
                ) true else chain.proceed()
            }
        }
        install(POWER_INTERACTOR, "wakeUpIfDozing", Void.TYPE,
            String::class.java, Integer.TYPE) { chain ->
            if (chain.getArg(0) == "PULSING_SINGLE_TAP" && LspConfig.isAodSingleClickBlockEnabledXposed()) null
            else chain.proceed()
        }
        install(DOZE_TRIGGERS, "gentleWakeUp", Void.TYPE, Integer.TYPE) { chain ->
            if (chain.getArg(0) == DOZE_SENSOR_SINGLE_TAP && LspConfig.isAodSingleClickBlockEnabledXposed()) null
            else chain.proceed()
        }
        return count
    }
}

package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import io.github.libxposed.api.XposedInterface
import android.content.Context
import android.view.View
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** ColorOS launcher-only hooks. */
object LauncherHooker {
    private const val TAG = "ONextBox-Launcher"
    private const val LAUNCHER_CARD_VIEW_CLASS = "com.android.launcher3.card.LauncherCardView"
    private const val TITLE_CARD_VIEW_CLASS = "com.android.launcher3.card.TitleCardView"
    private const val GROUP_CARD_VIEW_CLASS =
        "com.android.launcher3.card.groupcard.GroupCardView"
    private const val BUBBLE_TEXT_VIEW_CLASS = "com.android.launcher3.BubbleTextView"
    private const val OPLUS_BUBBLE_TEXT_VIEW_CLASS = "com.android.launcher3.OplusBubbleTextView"
    private const val APP_WIDGET_HOST_VIEW_CLASS = "com.android.launcher3.widget.LauncherAppWidgetHostView"
    private const val CUSTOM_APP_WIDGET_HOST_VIEW_CLASS = "com.android.launcher3.widget.CustomLauncherAppWidgetHostView"
    private const val EXPORT_BOTTOM_SEARCH_CLASS =
        "com.android.launcher.bottomsearch.ExportBottomSearch"
    private const val DOMESTIC_BOTTOM_SEARCH_CLASS =
        "com.android.launcher.bottomsearch.DomesticBottomSearch"
    private const val APP_FEATURE_UTILS_CLASS = "com.android.common.util.AppFeatureUtils"
    private const val FEATURE_OPTION_CLASS = "com.android.common.config.FeatureOption"
    private const val LAUNCHER_SETTINGS_FRAGMENT_CLASS =
        "com.android.launcher.settings.LauncherSettingsFragment"
    private const val SETTINGS_COMPAT_RUNNABLE_CLASS = "com.android.launcher.c0"
    private const val TASKBAR_UTILS_CLASS = "com.android.launcher3.taskbar.TaskbarUtils"

    private val installedHookKeys = ConcurrentHashMap.newKeySet<String>()
    private data class HiddenLabel(val listener: View.OnLayoutChangeListener, val visibility: Int, val alpha: Float)
    private val guardedCardLabels = Collections.synchronizedMap(WeakHashMap<View, HiddenLabel>())
    private val titleOwnerClasses = ConcurrentHashMap<Class<*>, Boolean>()

    fun hook(classLoader: ClassLoader?) {
        if (classLoader != null) {
            runCatching { LauncherIndicatorTap.install(classLoader) }
                .onFailure { HookLog.w(TAG, "Page indicator tap target unavailable", it) }
        }
        SystemUiHookActivation.installReversible(
            "launcher:widget-labels", setOf("launcher_hide_widget_labels"),
            enabled = LspConfig::isLauncherHideWidgetLabelsEnabledXposed,
            legacyTarget = { it.declaringClass.name == LAUNCHER_CARD_VIEW_CLASS &&
                (it.name == "setTextVisibility" || it.name == "setTextAlpha") },
        ) { hookWidgetLabels(classLoader) }
        val searchBarMode = LspConfig.getLauncherSearchBarModeXposed()
        if (searchBarMode != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF) hookSearchBarMode(classLoader, searchBarMode)
    }

    private fun hookWidgetLabels(classLoader: ClassLoader?) {
        HotReloadLifecycle.register("launcher:widget-labels",
            capture = { synchronized(guardedCardLabels) { guardedCardLabels.keys.toTypedArray() } },
            detach = {
                synchronized(guardedCardLabels) {
                    guardedCardLabels.forEach { (view, saved) ->
                        view.removeOnLayoutChangeListener(saved.listener)
                        view.visibility = saved.visibility
                        view.alpha = saved.alpha
                    }
                    guardedCardLabels.clear()
                }
            },
            restore = { saved ->
                if (LspConfig.isLauncherHideWidgetLabelsEnabledXposed()) {
                    (saved as? Array<*>)?.filterIsInstance<View>()?.forEach(::keepCardLabelHidden)
                }
            })
        var hookCount = 0
        hookCount += hookCardArgumentMethod(
            className = LAUNCHER_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "hideOrShowItemTitle",
            argument = true,
        )
        hookCount += hookCardArgumentMethod(
            className = LAUNCHER_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "notifyTextVisible",
            argument = false,
        )
        hookCount += hookCardArgumentMethod(
            className = LAUNCHER_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextVisible",
            argument = false,
        )
        hookCount += hookCardArgumentMethod(
            className = LAUNCHER_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextAlpha",
            argument = 0f,
        )
        hookCount += hookCardClass(
            className = TITLE_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodNames = listOf(
                "onAttachedToWindow",
                "handleGetViewCallback",
                "setCardName",
                "setCardNameAndUpdateDb",
                "setCardModel",
                "setTag",
            ),
        )
        hookCount += hookCardArgumentMethod(
            className = TITLE_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextVisible",
            argument = false,
        )
        hookCount += hookCardArgumentMethod(
            className = TITLE_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextAlpha",
            argument = 0f,
        )
        hookCount += hookCardClass(
            className = GROUP_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodNames = listOf(
                "onAttachedToWindow",
                "handleGetViewCallback",
                "setCardName",
                "setCardNameAndUpdateDb",
                "setCardModel",
                "setTag",
            ),
        )
        hookCount += hookCardArgumentMethod(
            className = GROUP_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextVisible",
            argument = false,
        )
        hookCount += hookCardArgumentMethod(
            className = GROUP_CARD_VIEW_CLASS,
            classLoader = classLoader,
            methodName = "setTextAlpha",
            argument = 0f,
        )
        hookCount += hookNativeWidgetLabels(classLoader)
        hookCount += hookWidgetLabelMethods(
            classLoader, BUBBLE_TEXT_VIEW_CLASS,
            listOf("setTextVisibility" to false, "setTextAlpha" to 0f),
        )
        hookCount += hookWidgetLabelMethods(
            classLoader, OPLUS_BUBBLE_TEXT_VIEW_CLASS,
            listOf("setVisibility" to View.GONE, "setAlpha" to 0f, "setAlphaInner" to 0f),
        )

        HookLog.i(TAG, "Widget label hook installed: $hookCount methods")

        if (classLoader != null) HotReloadLifecycle.afterCommit {
            if (LspConfig.isLauncherHideWidgetLabelsEnabledXposed())
                SystemUiWindowViews.find(classLoader, ::isCardLabel).forEach(::keepCardLabelHidden)
        }
    }

    private fun hookSearchBarMode(classLoader: ClassLoader?, mode: Int) {
        if (classLoader != null) {
            runCatching { LauncherSearchWidth.install(classLoader, mode) }
                .onFailure { HookLog.w(TAG, "Dock search width unavailable", it) }
        }
        val inlined = classLoader?.let(LauncherDockSearch17::resolve)
        if (inlined != null) {
            val installed = runCatching { LauncherDockSearch17.install(inlined, mode) }
                .onFailure { HookLog.w(TAG, "Dock search adapter unavailable, using the generic adapter", it) }
                .isSuccess
            if (installed) {
                // The inlined adapter replaces the proxy but never opened the product gates,
                // so the launcher still refused to add the bar on non-matching firmware.
                val gates = hookProductGates(classLoader, mode, domesticSupport = null)
                HookLog.i(TAG, "Inlined search-bar adapter mode $mode installed, product gates: $gates")
                return
            }
            // Fall through: a partially failed adapter previously left the feature dead.
        }
        val targets = LauncherSearchTargets.ColorOs17
        val managerClass = ModernReflect.findClassIfExists(
            targets.manager,
            classLoader,
        )
        val implementationClass = ModernReflect.findClassIfExists(
            targets.implementation,
            classLoader,
        )
        val selectedImplementationName = when (mode) {
            LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA -> DOMESTIC_BOTTOM_SEARCH_CLASS
            LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL -> EXPORT_BOTTOM_SEARCH_CLASS
            else -> return
        }
        val selectedImplementationClass = ModernReflect.findClassIfExists(
            selectedImplementationName,
            classLoader,
        )
        if (managerClass == null ||
            implementationClass == null ||
            selectedImplementationClass == null
        ) {
            HookLog.w(TAG, "Search-bar implementation is unavailable: ${targets.manager}")
            return
        }

        val implementationField = targets.resolveProxyField(managerClass, implementationClass) ?: run {
            HookLog.w(TAG, "Bottom-search manager implementation field is unavailable: ${targets.manager}")
            return
        }
        implementationField.isAccessible = true

        val selectImplementation = {
            val current = implementationField.get(null)
            if (!selectedImplementationClass.isInstance(current)) {
                implementationField.set(
                    null,
                    ModernReflect.newInstance(selectedImplementationClass),
                )
                HookLog.i(
                    TAG,
                    "Selected search-bar implementation (C17): " +
                        selectedImplementationClass.simpleName,
                )
            }
        }

        // The injector can run before PackageReady on some launcher builds. Apply the selection
        // immediately as well as after the injector so switching CN/Global never leaves the
        // implementation chosen from the firmware region.
        runCatching(selectImplementation)
            .onFailure { error ->
                HookLog.w(TAG, "Failed to select the bottom-search implementation", error)
            }

        var hookCount = 0
        val injectorKey = "${targets.injector}#${targets.injectorMethod}"
        if (installedHookKeys.add(injectorKey)) {
            runCatching {
                ModernReflect.findAndHookMethod(
                    targets.injector,
                    classLoader,
                    targets.injectorMethod,
                    Context::class.java,
                    String::class.java,
                    HookInterceptor(
                        after = fun(param: HookCall) {
                            selectImplementation()
                        },
                    ),
                )
            }.onSuccess {
                hookCount++
            }.onFailure { error ->
                installedHookKeys.remove(injectorKey)
                HookLog.w(TAG, "Failed to replace the bottom-search implementation", error)
            }
        }

        hookCount += hookSettingsEntries(classLoader, mode, targets)
        hookCount += hookProductGates(classLoader, mode, targets.domesticSupport to targets.domesticSupportMethod)
        if (mode == LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL) {
            hookCount += hookInternationalSwitchState(classLoader, targets)
            hookCount += hookInternationalSwitchRefresh(
                classLoader = classLoader,
                implementationField = implementationField,
                targets = targets,
            )
        }
        if (LspConfig.isLauncherSearchCompatibilityEnabledXposed()) {
            hookCount += LauncherSearchDeviceCompat.install(
                classLoader,
                selectedImplementationClass,
                implementationField,
            )
        }
        HookLog.i(TAG, "C17 search-bar entry mode $mode installed: $hookCount methods")
    }

    /**
     * DomesticBottomSearch has a launcher feature flag and an A/K-series allowlist; the Google
     * bar has the QSB-at-bottom feature flag. Open only the gates of the selected edition and
     * leave the native switch and provider checks in charge of showing the bar.
     */
    private fun hookProductGates(
        classLoader: ClassLoader?,
        mode: Int,
        domesticSupport: Pair<String, String>?,
    ): Int {
        var count = 0
        if (mode == LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA) {
            count += forceBooleanResult(APP_FEATURE_UTILS_CLASS, "isBottomSearchBoxEnable", classLoader)
            if (domesticSupport != null) {
                count += forceBooleanResult(domesticSupport.first, domesticSupport.second, classLoader)
            }
        } else if (mode == LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL) {
            count += forceBooleanResult(FEATURE_OPTION_CLASS, "getHasQsbAtBottomFeature", classLoader)
        }
        return count
    }

    private fun hookSettingsEntries(classLoader: ClassLoader?, mode: Int, targets: LauncherSearchTargets): Int {
        val settingsClass = ModernReflect.findClassIfExists(
            LAUNCHER_SETTINGS_FRAGMENT_CLASS,
            classLoader,
        ) ?: run {
            HookLog.w(TAG, "Launcher settings fragment is unavailable")
            return 0
        }
        var count = listOf("initPreferences", "onResume").sumOf { methodName ->
            val key = "$LAUNCHER_SETTINGS_FRAGMENT_CLASS#$methodName#searchBarEntry"
            if (!installedHookKeys.add(key)) return@sumOf 0
            val handles = runCatching {
                ModernHookBridge.hookAllMethods(
                    settingsClass,
                    methodName,
                    HookInterceptor(
                        after = fun(param: HookCall) {
                            applySettingsEntryMode(param.thisObject, mode, targets)
                        },
                    ),
                )
            }.onFailure { error ->
                installedHookKeys.remove(key)
                HookLog.w(TAG, "Failed to hook $key", error)
            }.getOrDefault(emptySet())
            if (handles.isEmpty()) installedHookKeys.remove(key)
            handles.size
        }

        val runnableClass = ModernReflect.findClassIfExists(
            SETTINGS_COMPAT_RUNNABLE_CLASS,
            classLoader,
        )
        if (runnableClass != null) {
            val callbackName = "run"
            val key = "${runnableClass.name}#$callbackName#searchBarEntry"
            if (installedHookKeys.add(key)) {
                val handles = runCatching {
                    ModernHookBridge.hookAllMethods(
                        runnableClass,
                        callbackName,
                        HookInterceptor(
                            after = fun(param: HookCall) {
                                val fragment = param.thisObject?.javaClass?.declaredFields
                                    ?.asSequence()
                                    ?.mapNotNull { field ->
                                        runCatching {
                                            field.isAccessible = true
                                            field.get(param.thisObject)
                                        }.getOrNull()
                                    }
                                    ?.firstOrNull {
                                        settingsClass.isInstance(it)
                                    }
                                if (fragment != null) applySettingsEntryMode(fragment, mode, targets)
                            },
                        ),
                    )
                }.onFailure { error ->
                    installedHookKeys.remove(key)
                    HookLog.w(TAG, "Failed to hook $key", error)
                }.getOrDefault(emptySet())
                if (handles.isEmpty()) installedHookKeys.remove(key)
                count += handles.size
            }
        }
        return count
    }

    private fun applySettingsEntryMode(fragment: Any?, mode: Int, targets: LauncherSearchTargets) {
        if (fragment == null) return
        val category = runCatching {
            ModernReflect.getObjectField(fragment, "mLauncherCategory")
        }.getOrNull() ?: return
        val domesticEntry = runCatching {
            ModernReflect.getObjectField(fragment, "mOpenBottomSearchBoxEntry")
        }.getOrNull()
        val internationalEntry = runCatching {
            ModernReflect.getObjectField(fragment, "mDockSearchBoxForQSB")
        }.getOrNull()

        listOfNotNull(domesticEntry, internationalEntry).forEach { entry ->
            runCatching { ModernReflect.callMethod(category, targets.removePreference, entry) }
        }
        val selectedEntry = when (mode) {
            LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA -> domesticEntry
            LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL -> internationalEntry
            else -> null
        } ?: return
        runCatching { ModernReflect.callMethod(category, targets.addPreference, selectedEntry) }
            .onFailure { error ->
                HookLog.w(TAG, "Failed to expose the selected launcher search entry", error)
            }
        // Enable after re-adding: addPreference re-evaluates dependencies and could lock it again.
        LauncherSearchEntryGuard.keepEnabled(selectedEntry, fragment.javaClass.classLoader)
    }

    private fun hookInternationalSwitchState(classLoader: ClassLoader?, targets: LauncherSearchTargets): Int {
        val managerClass = ModernReflect.findClassIfExists(
            targets.manager,
            classLoader,
        ) ?: return 0
        val utilsClass = ModernReflect.findClassIfExists(
            targets.utils,
            classLoader,
        ) ?: return 0
        val key = "${targets.manager}#${targets.enabledMethod}#actualSwitch"
        if (!installedHookKeys.add(key)) return 0
        val handles = runCatching {
            ModernHookBridge.hookAllMethods(
                managerClass,
                targets.enabledMethod,
                HookInterceptor(
                    after = fun(param: HookCall) {
                        val context = param.argOrNull(0) ?: return
                        param.result = ModernReflect.callStaticMethod(utilsClass, targets.switchOnMethod, context)
                    },
                ),
            )
        }.onFailure { error ->
            installedHookKeys.remove(key)
            HookLog.w(TAG, "Failed to hook $key", error)
        }.getOrDefault(emptySet())
        if (handles.isEmpty()) installedHookKeys.remove(key)
        return handles.size
    }

    private fun hookInternationalSwitchRefresh(
        classLoader: ClassLoader?,
        implementationField: java.lang.reflect.Field,
        targets: LauncherSearchTargets,
    ): Int {
        val utilsClass = ModernReflect.findClassIfExists(
            targets.utils,
            classLoader,
        ) ?: return 0
        val taskbarUtilsClass = ModernReflect.findClassIfExists(
            TASKBAR_UTILS_CLASS,
            classLoader,
        ) ?: return 0
        val key = "${targets.utils}#${targets.saveSwitchMethod}#internationalRefresh"
        if (!installedHookKeys.add(key)) return 0
        val handles = runCatching {
            ModernHookBridge.hookAllMethods(
                utilsClass,
                targets.saveSwitchMethod,
                HookInterceptor(
                    after = fun(param: HookCall) {
                        if (param.argCount != 3 || param[2] != true) return
                        val launcher = ModernReflect.callStaticMethod(
                            taskbarUtilsClass,
                            "getOplusLauncher",
                        ) ?: return
                        val implementation = implementationField.get(null) ?: return
                        ModernReflect.callMethod(implementation, targets.refreshMethod, launcher, false)
                    },
                ),
            )
        }.onFailure { error ->
            installedHookKeys.remove(key)
            HookLog.w(TAG, "Failed to hook $key", error)
        }.getOrDefault(emptySet())
        if (handles.isEmpty()) installedHookKeys.remove(key)
        return handles.size
    }

    private fun forceBooleanResult(
        className: String,
        methodName: String,
        classLoader: ClassLoader?,
    ): Int {
        val targetClass = ModernReflect.findClassIfExists(className, classLoader) ?: run {
            HookLog.w(TAG, "Taskbar search target missing: $className")
            return 0
        }
        val key = "$className#$methodName"
        if (!installedHookKeys.add(key)) return 0

        val handles = runCatching {
            ModernHookBridge.hookAllMethods(
                targetClass,
                methodName,
                HookInterceptor(
                    after = fun(param: HookCall) {
                        param.result = true
                    },
                ),
            )
        }.onFailure { error ->
            installedHookKeys.remove(key)
            HookLog.w(TAG, "Failed to hook $key", error)
        }.getOrDefault(emptySet())

        if (handles.isEmpty()) installedHookKeys.remove(key)
        return handles.size
    }

    private fun hookWidgetMethods(key: String, target: Class<*>, name: String,
        callback: XposedInterface.Hooker): Set<XposedInterface.HookHandle> {
        val scope = checkNotNull(HookActivationScope.current)
        scope.own { installedHookKeys.remove(key) }
        return target.declaredMethods.filter { it.name == name }.mapTo(mutableSetOf()) {
            ModernHookRegistry.installFast("launcher:widget:$key:${it.toGenericString()}", it, callback)
        }
    }

    private fun hookCardClass(
        className: String,
        classLoader: ClassLoader?,
        methodNames: List<String>,
    ): Int {
        val targetClass = ModernReflect.findClassIfExists(className, classLoader) ?: run {
            HookLog.w(TAG, "Widget label target missing: $className")
            return 0
        }

        return methodNames.sumOf { methodName ->
            val key = "$className#$methodName"
            if (!installedHookKeys.add(key)) return@sumOf 0

            val handles = runCatching {
                hookWidgetMethods(key,
                    targetClass,
                    methodName,
                    HookInterceptor(
                        after = fun(param: HookCall) {
                            hideCardLabel(param.thisObject)
                        },
                    ),
                )
            }.onFailure { error ->
                installedHookKeys.remove(key)
                HookLog.w(TAG, "Failed to hook $key", error)
            }.getOrDefault(emptySet())

            if (handles.isEmpty()) {
                installedHookKeys.remove(key)
            }
            handles.size
        }
    }

    private fun hookCardArgumentMethod(
        className: String,
        classLoader: ClassLoader?,
        methodName: String,
        argument: Any,
    ): Int {
        val targetClass = ModernReflect.findClassIfExists(className, classLoader) ?: run {
            HookLog.w(TAG, "Widget label target missing: $className")
            return 0
        }
        val key = "$className#$methodName#hideWidgetLabel"
        if (!installedHookKeys.add(key)) return 0

        val handles = runCatching {
            hookWidgetMethods(key,
                targetClass,
                methodName,
                HookInterceptor(
                    before = fun(param: HookCall) {
                        if (LspConfig.isLauncherHideWidgetLabelsEnabledXposed() && param.argCount != 0) param[0] = argument
                    },
                    after = fun(param: HookCall) {
                        hideCardLabel(param.thisObject)
                    },
                ),
            )
        }.onFailure { error ->
            installedHookKeys.remove(key)
            HookLog.w(TAG, "Failed to hook $key", error)
        }.getOrDefault(emptySet())

        if (handles.isEmpty()) installedHookKeys.remove(key)
        return handles.size
    }

    private fun hookNativeWidgetLabels(classLoader: ClassLoader?): Int {
        var count = hookCardClass(
            className = APP_WIDGET_HOST_VIEW_CLASS,
            classLoader = classLoader,
            methodNames = listOf("onAttachedToWindow", "setAppWidget", "endDrag"),
        )
        for ((methodName, argument) in listOf(
            "hideOrShowItemTitle" to true,
            "setSelfTitleVisible" to false,
            "setTitleVisible" to false,
        )) {
            count += hookCardArgumentMethod(APP_WIDGET_HOST_VIEW_CLASS, classLoader, methodName, argument)
        }
        count += hookCardArgumentMethod(
            LauncherWidgetLabelRules.BASE_WIDGET_HOST, classLoader, "titleFadeIn", 0f,
        )
        count += hookCardArgumentMethod(
            CUSTOM_APP_WIDGET_HOST_VIEW_CLASS, classLoader, "notifyTextVisible", false,
        )
        count += hookCardClass(
            className = CUSTOM_APP_WIDGET_HOST_VIEW_CLASS,
            classLoader = classLoader,
            methodNames = listOf("updateTitleText"),
        )
        return count
    }

    private fun hookWidgetLabelMethods(
        classLoader: ClassLoader?,
        className: String,
        methods: List<Pair<String, Any>>,
    ): Int {
        val labelClass = ModernReflect.findClassIfExists(className, classLoader)
            ?: run {
                HookLog.w(TAG, "Widget label target missing: $className")
                return 0
            }
        return methods.sumOf { (methodName, hiddenValue) ->
            val key = "$className#$methodName#widgetLabelOnly"
            if (!installedHookKeys.add(key)) return@sumOf 0
            val handles = runCatching {
                hookWidgetMethods(key,
                    labelClass,
                    methodName,
                    HookInterceptor(
                        before = fun(param: HookCall) {
                            val label = param.thisObject as? View ?: return
                            if (!LspConfig.isLauncherHideWidgetLabelsEnabledXposed() || !isCardLabel(label)) return
                            rememberCardLabel(label)
                            if (param.argCount != 0) param[0] = hiddenValue
                        },
                        after = fun(param: HookCall) {
                            val label = param.thisObject as? View ?: return
                            if (isCardLabel(label)) keepCardLabelHidden(label)
                        },
                    ),
                )
            }.onFailure { error ->
                installedHookKeys.remove(key)
                HookLog.w(TAG, "Failed to hook $key", error)
            }.getOrDefault(emptySet())

            if (handles.isEmpty()) installedHookKeys.remove(key)
            handles.size
        }
    }

    private fun hideCardLabel(cardView: Any?) {
        if (cardView == null) return
        sequenceOf("getLauncherCardName", "getSelfTitle")
            .mapNotNull { methodName ->
                runCatching {
                    ModernReflect.callMethod(cardView, methodName) as? View
                }.getOrNull()
            }
            .distinct()
            .forEach(::keepCardLabelHidden)
    }

    private fun isCardLabel(label: View): Boolean {
        if (guardedCardLabels.containsKey(label)) return true
        var ancestor = label.parent
        while (ancestor is View) {
            val isTitleOwner = titleOwnerClasses.computeIfAbsent(ancestor.javaClass) { targetClass ->
                val classNames = generateSequence<Class<*>>(targetClass) { it.superclass }.map { it.name }
                LauncherWidgetLabelRules.isTitleOwner(classNames)
            }
            if (isTitleOwner) {
                val ownsLabel = sequenceOf("getLauncherCardName", "getSelfTitle").any { methodName ->
                    runCatching {
                        ModernReflect.callMethod(ancestor, methodName) === label
                    }.getOrDefault(false)
                }
                if (ownsLabel) return true
            }
            ancestor = ancestor.parent
        }
        return false
    }

    private fun rememberCardLabel(label: View) {
        synchronized(guardedCardLabels) {
            if (!guardedCardLabels.containsKey(label)) {
                val listener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    if (!HotReloadLifecycle.isRetiring && guardedCardLabels.containsKey(view)) keepCardLabelHidden(view)
                }
                // Both setters can synchronously re-enter label hooks. Save the native
                // values and publish the listener before writing either field.
                guardedCardLabels[label] = HiddenLabel(listener, label.visibility, label.alpha)
                label.addOnLayoutChangeListener(listener)
            }
        }
    }

    private fun keepCardLabelHidden(label: View) {
        if (HotReloadLifecycle.isRetiring || !LspConfig.isLauncherHideWidgetLabelsEnabledXposed()) return
        rememberCardLabel(label)
        if (label.visibility != View.GONE) label.visibility = View.GONE
        if (label.alpha != 0f) label.alpha = 0f
    }
}

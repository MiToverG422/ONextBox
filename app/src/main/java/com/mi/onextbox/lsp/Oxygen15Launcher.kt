package com.mi.onextbox.lsp

import android.content.Context
import android.util.Pair
import android.view.View
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import java.lang.reflect.Executable
import java.util.stream.Stream
import kotlin.math.roundToInt

internal object Oxygen15Launcher {
    const val OWNERSHIP_STATE = "o15:launcher-feature-ownership"

    val features = setOf(LauncherFeature.RecentMemory, LauncherFeature.DisablePreviousTaskAutoFocus, LauncherFeature.RecentIconAppDetails,
        LauncherFeature.OldClearButton, LauncherFeature.HideClearButton, LauncherFeature.HideShortcutBadge, LauncherFeature.HideWorkBadge,
        LauncherFeature.HideCloneBadge, LauncherFeature.HideUpdateDot, LauncherFeature.UnlimitedFolderInput,
        LauncherFeature.FolderReturnHome, LauncherFeature.HideFolderBackground, LauncherFeature.HideFolderIndicator,
        LauncherFeature.BlockFolderIndicatorTouch, LauncherFeature.ColorfulNotificationDot,
        LauncherFeature.NotificationDotShadow, LauncherFeature.AllNumberBadge)
    val keys = features.map { it.key }.toSet() + setOf("launcher_hide_widget_labels",
        HideRecentAppsSettings.ENABLED, HideRecentAppsSettings.PACKAGES, LauncherGestureSettings.TOP, LauncherGestureSettings.WIDTH,
        "recent_task_radius_enabled", "recent_task_radius_dp", LauncherGridSettings.CONFIG, LauncherGestureSettings.SPACING_ENABLED, LauncherGestureSettings.SPACING_OFFSET,
        LauncherGestureSettings.WIDGETS, SystemCustomizationSettings.Feature.DesktopIconSize.key,
        SystemCustomizationSettings.Feature.FolderIconSize.key, SystemCustomizationSettings.iconAdjustment.key,
        SystemCustomizationSettings.Feature.FolderLayout.key, SystemCustomizationSettings.folderColumns.key,
        SystemCustomizationSettings.folderRows.key, SystemCustomizationSettings.folderIconPercent.key, "launcher_icon_size_percent")

    private fun enabled(feature: LauncherFeature) = LspConfig.isLauncherFeatureEnabledXposed(feature)
    private fun activate(
        name: String,
        keys: Set<String>,
        enabled: () -> Boolean,
        legacy: (Executable) -> Boolean,
        install: () -> Unit,
    ) = SystemUiHookActivation.installReversible("o15:launcher:$name", keys, enabled, legacyTarget = legacy) {
        install()
    }

    private fun activate(
        feature: LauncherFeature, legacy: (Executable) -> Boolean, install: () -> Unit,
    ) = activate(feature.key, setOf(feature.key), { enabled(feature) }, legacy, install)

    fun hook(loader: ClassLoader, apkPath: String) {
        HotReloadLifecycle.register(OWNERSHIP_STATE, capture = { true })
        ModernHotReloadSession.current?.let { plan ->
            plan.acceptEmptyHookSet()
            for (state in listOf("systemui:activation:o15:launcher:launcher_folder_follow_icon_corners",
                "o15:folder-background-clip", "o15:folder-shape-refresh")) {
                if (HotReloadLifecycle.hasRestoredState(state)) HotReloadLifecycle.discardRestoredState(state)
            }
            // Retire old folder-rendering hooks, including versions skipped during an upgrade.
            plan.retireStableHooks(setOf(
                "strip-folder-frame-radius", "strip-folder-drag", "strip-folder-resize-frame",
                "vertical-folder-inset", "round-strip-background", "folder-bind-background",
                "folder-transition-corners", "folder-shape-change", "folder-icon-corners",
                "strip-folder-drag-content", "folder-resize-target", "folder-resize-end",
                "folder-frame:FolderIcon", "folder-frame:FlexibleFolderIcon", "folder-frame:OplusDragView",
            ).mapTo(mutableSetOf()) { "onextbox.systemui.v1:o15:$it" })
            // Older OOS 15 builds clipped the preview before its ImageView bound the new material.
            // This exact host hook is obsolete even if the user subsequently disabled folder corners.
            if (!HotReloadLifecycle.hasRestoredState(OWNERSHIP_STATE)) {
                plan.previousTargets.filter {
                    it.declaringClass.name == "com.android.launcher3.folder.OplusPreviewBackground" &&
                        it.name == "setBackground" &&
                        it.parameterTypes.singleOrNull()?.name == "com.android.launcher3.stack.view.IGroupView"
                }.forEach(plan::retireLegacyFirstSlot)
            }
        }
        LauncherRecentInteractionHooker.whenOxygen15Ready(loader) {
            activate(LauncherFeature.DisablePreviousTaskAutoFocus, { it.name == "isSupportAutoFocusToNextPageInOverviewState" }) {
                LauncherDexResolver.bind(loader, apkPath)
                LauncherRecentInteractionHooker.hookAutoFocus(loader)
            }
            activate(LauncherFeature.RecentIconAppDetails, { it.declaringClass.simpleName == "TaskView" && it.name == "dispatchTouchEvent" }) {
                LauncherRecentInteractionHooker.hookAppDetails(loader)
            }
        }
        activate("hide-recent-apps", setOf(HideRecentAppsSettings.ENABLED, HideRecentAppsSettings.PACKAGES),
            { HideRecentAppsSettings.hiddenXposed().isNotEmpty() }, { it.declaringClass.simpleName.contains("RecentTasksList") }) {
            HideRecentAppsHooker.hook(loader)
        }
        activate(LauncherFeature.RecentMemory, { it.declaringClass.simpleName == "MemoryInfoManager" }) { Oxygen15Recents.memory(loader) }
        activate("clear-button", setOf(LauncherFeature.OldClearButton.key, LauncherFeature.HideClearButton.key),
            { enabled(LauncherFeature.OldClearButton) || enabled(LauncherFeature.HideClearButton) },
            { it.declaringClass.simpleName == "OplusClearAllPanelView" }) { Oxygen15Recents.clearButton(loader) }
        activate("task-corners", setOf("recent_task_radius_enabled"), LspConfig::isRecentTaskRadiusEnabledXposed,
            { it.name == "getTaskViewRadius" }) { Oxygen15Recents.corners(loader) }
        activate("top-gesture", setOf(LauncherGestureSettings.TOP), LauncherGestureSettings::topXposed,
            { it.declaringClass.simpleName == "DoubleTriggerPanelView" }) { Oxygen15Recents.topGesture(loader) }
        activate("widget-labels", setOf("launcher_hide_widget_labels"), LspConfig::isLauncherHideWidgetLabelsEnabledXposed,
            { it.declaringClass.name.startsWith("com.android.launcher3.card.") || it.declaringClass.name.contains("WidgetHostView") }) {
            LauncherHooker.hook(loader, widgetLabelsOnly = true)
        }
        activate("grid", setOf(LauncherGridSettings.CONFIG), { LauncherGridSettings.stateXposed().enabled },
            { it.name == "getSupportLayout" }) { grid(loader) }
        val customization = listOf(SystemCustomizationSettings.Feature.FolderLayout, SystemCustomizationSettings.Feature.DesktopIconSize,
            SystemCustomizationSettings.Feature.FolderIconSize)
        activate("layout", customization.map { it.key }.toSet(), { customization.any(SystemCustomizationSettings::active) },
            { it.declaringClass.simpleName == "FolderPagedView" }) { LauncherCustomizationHooker.hook(loader) }
        activate(LauncherFeature.ColorfulNotificationDot, { it.declaringClass.simpleName == "ShortcutContainer" && it.name == "dispatchDraw" }) {
            LauncherNotificationDotColorHooker.hook(loader)
        }
        activate(LauncherFeature.NotificationDotShadow, { it.declaringClass.simpleName == "OplusDotRenderer" }) {
            LauncherNotificationDotShadowHooker.hook(loader)
        }
        activate(LauncherFeature.AllNumberBadge, { it.declaringClass.simpleName == "OplusDotInfo" }) { LauncherNumberBadgeHooker.hookLauncher(loader) }
        activate(LauncherFeature.FolderReturnHome, { it.name == "startActivitySafely" }) { LauncherFolderOptions.hookReturn(loader) }
        activate(LauncherFeature.HideFolderIndicator, { it.name == "dispatchDraw" && it.declaringClass.simpleName.contains("Indicator") }) {
            LauncherFolderOptions.hookExpandedIndicator(loader)
        }
        activate("folder-appearance", setOf(LauncherFeature.HideFolderIndicator.key, LauncherFeature.HideFolderBackground.key),
            { enabled(LauncherFeature.HideFolderIndicator) || enabled(LauncherFeature.HideFolderBackground) },
            { it.name == "drawBackground" || (it.name == "dispatchDraw" && it.declaringClass.simpleName == "FolderIcon") }) {
            LauncherFolderOptions.hookAppearance(loader)
        }
        val badges = listOf(LauncherFeature.HideShortcutBadge, LauncherFeature.HideWorkBadge, LauncherFeature.HideCloneBadge)
        activate("badges", badges.map { it.key }.toSet(), { badges.any(::enabled) },
            { it.declaringClass.simpleName == "FastBitmapConstantState" || it.name == "setIconToVisibleForFIView" }) {
            LauncherFeaturesHooker.hookBadges(loader)
        }
        activate(LauncherFeature.UnlimitedFolderInput, { it.declaringClass == android.widget.TextView::class.java && it.name == "setFilters" }) {
            LauncherFeaturesHooker.hookFolderInput(loader)
        }
        activate(LauncherFeature.HideUpdateDot, { it.name == "drawNewUpdateDotIfNecessary" }) {
            val bubble = loader.loadClass("com.android.launcher3.BubbleTextView")
            val draw = bubble.getDeclaredMethod("drawNewUpdateDotIfNecessary", android.graphics.Canvas::class.java, Boolean::class.javaPrimitiveType)
            ModernHookRegistry.installFast("o15:update-dot", draw) {
                if (enabled(LauncherFeature.HideUpdateDot)) null else it.proceed()
            }
        }
        activate("label-spacing", setOf(LauncherGestureSettings.SPACING_ENABLED), LauncherGestureSettings::iconLabelSpacingEnabledXposed,
            { it.name == "getRegularCompoundDrawablePadding" }) {
            val bubble = loader.loadClass("com.android.launcher3.BubbleTextView")
            val display = bubble.getDeclaredField("mDisplay").apply { isAccessible = true }
            val type = loader.loadClass("com.android.launcher3.OplusBubbleTextView")
            val padding = type.getDeclaredMethod("getRegularCompoundDrawablePadding")
            ModernHookRegistry.installFast("o15:label-spacing", padding) { chain ->
                val native = chain.proceed() as Int
                val view = chain.thisObject as View
                if (display.getInt(view) in setOf(0, 1, 2, 11) && LauncherGestureSettings.iconLabelSpacingEnabledXposed())
                    native + (LauncherGestureSettings.iconLabelSpacingOffsetXposed() * view.resources.displayMetrics.density).roundToInt()
                else native
            }
        }
        activate("widgets-shortcut", setOf(LauncherGestureSettings.WIDGETS), LauncherGestureSettings::widgetsXposed,
            { it.name == "getSupportedShortcuts" }) {
            val factory = loader.loadClass("com.android.launcher3.popup.SystemShortcut").getField("WIDGETS").get(null)
            val method = loader.loadClass("com.android.launcher.Launcher").getDeclaredMethod("getSupportedShortcuts")
            ModernHookRegistry.installFast("o15:widgets", method) { chain ->
                val native = chain.proceed() as Stream<*>
                if (LauncherGestureSettings.widgetsXposed()) native.use { LauncherWidgetMenuRules.appendFactory(it.toArray().toList(), requireNotNull(factory)).stream() }
                else native
            }
        }
        val workspaceKeys = setOf("launcher_hide_widget_labels", LauncherGestureSettings.SPACING_ENABLED, LauncherGestureSettings.SPACING_OFFSET,
            SystemCustomizationSettings.iconAdjustment.key, SystemCustomizationSettings.folderIconPercent.key,
            SystemCustomizationSettings.folderColumns.key, SystemCustomizationSettings.folderRows.key, "launcher_icon_size_percent") +
            customization.map { it.key } + badges.map { it.key } + listOf(
                LauncherFeature.HideFolderBackground, LauncherFeature.HideFolderIndicator, LauncherFeature.HideUpdateDot,
                LauncherFeature.ColorfulNotificationDot, LauncherFeature.NotificationDotShadow, LauncherFeature.AllNumberBadge).map { it.key }
        HostPagePreferenceRefresh("o15:workspace", workspaceKeys, afterHookChangesOnly = true) {
            // The OEM model can bind its current data again without restarting Launcher or clearing its database.
            val appState = loader.loadClass("com.android.launcher3.LauncherAppState")
            val existing = appState.getMethod("getInstanceNoCreate").invoke(null)
            if (existing != null) {
                val model = appState.getMethod("getModel").invoke(existing)
                model.javaClass.getMethod("rebindCallbacks").invoke(model)
            }
        }.install()
    }

    private fun grid(loader: ClassLoader) {
        val config = loader.loadClass("com.android.launcher.UiConfig")
        val adapter = loader.loadClass("com.android.launcher.togglebar.adapter.ToggleBarLayoutAdapter")
        val item = loader.loadClass("com.android.launcher.togglebar.item.ToggleBarLayoutConfigItem")
        val list = adapter.getDeclaredField("mLayoutConfigs").apply { isAccessible = true }
        val index = adapter.getDeclaredField("mSelectedPos").apply { isAccessible = true }
        val activity = adapter.getDeclaredField("mLauncher").apply { isAccessible = true }
        val current = config.getDeclaredMethod("getCurrentLayoutSettings", Context::class.java)
        val column = item.getDeclaredField("mColumn").apply { isAccessible = true }
        val row = item.getDeclaredField("mRow").apply { isAccessible = true }
        val selected = item.getDeclaredField("mSelected").apply { isAccessible = true }
        val create = item.getDeclaredConstructor()
        val support = config.getDeclaredMethod("getSupportLayout")
        val init = adapter.getDeclaredMethod("initToggleBarLayoutConfigs")
        ModernHookRegistry.installFast("o15:grid-supported", support) { chain ->
            val native = chain.proceed() as List<*>
            val state = LauncherGridSettings.stateXposed()
            if (!state.enabled) native else native + LauncherGridRules.combinations(state.grid)
                .map { Pair(it.columns, it.textRows) }.filterNot(native::contains)
        }
        ModernHookRegistry.installFast("o15:grid-menu", init) { chain ->
            val result = chain.proceed()
            val state = LauncherGridSettings.stateXposed()
            if (state.enabled) {
                val owner = chain.thisObject
                @Suppress("UNCHECKED_CAST")
                val entries = list.get(owner) as MutableList<Any>
                val existing = entries.map { LauncherGrid(column.getInt(it), row.getInt(it)) }.toSet()
                val active = current.invoke(null, activity.get(owner)) as IntArray
                for (option in LauncherGridRules.combinations(state.grid)) {
                    if (option.grid(false) in existing) continue
                    val added = create.newInstance()
                    column.setInt(added, option.columns)
                    row.setInt(added, option.textRows)
                    if (active.contentEquals(intArrayOf(option.columns, option.textRows))) {
                        entries.forEach { selected.setBoolean(it, false) }
                        selected.setBoolean(added, true)
                        index.setInt(owner, entries.size)
                    }
                    entries.add(added)
                }
            }
            result
        }
    }
}

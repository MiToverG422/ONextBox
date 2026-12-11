package com.mi.onextbox.lsp

import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.widget.ImageView
import android.content.Context
import android.util.Pair
import android.view.View
import android.view.ViewOutlineProvider
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import java.lang.reflect.Executable
import java.util.WeakHashMap
import java.util.stream.Stream
import kotlin.math.roundToInt

internal object Oxygen15Launcher {
    const val OWNERSHIP_STATE = "o15:launcher-feature-ownership"

    val features = setOf(LauncherFeature.RecentMemory, LauncherFeature.DisablePreviousTaskAutoFocus, LauncherFeature.RecentIconAppDetails,
        LauncherFeature.OldClearButton, LauncherFeature.HideClearButton, LauncherFeature.HideShortcutBadge, LauncherFeature.HideWorkBadge,
        LauncherFeature.HideCloneBadge, LauncherFeature.HideUpdateDot, LauncherFeature.UnlimitedFolderInput,
        LauncherFeature.FolderFollowIconCorners, LauncherFeature.FolderReturnHome, LauncherFeature.HideFolderBackground, LauncherFeature.HideFolderIndicator,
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
    private fun folderCorners(loader: ClassLoader) {
        val background = loader.loadClass("com.android.launcher3.folder.OplusPreviewBackground")
        val folder = loader.loadClass("com.android.launcher3.folder.FolderIcon")
        val setup = background.declaredMethods.single { it.name == "updateParamsBeforeSetup" && it.parameterCount == 8 }
        val radius = background.getDeclaredField("mRadius").apply { isAccessible = true }
        val profile = setup.parameterTypes[1].getMethod("getDeviceProfile")
        val icon = profile.returnType.getMethod("icon")
        val size = icon.returnType.getMethod("getIconSizePx")
        val config = loader.loadClass("com.android.launcher.theme.LauncherIconConfig")
        val instance = config.getMethod("getInstance")
        val iconRadius = config.getMethod("getIconRadius", Float::class.javaPrimitiveType)
        fun cornersFor(pixels: Float): Float? {
            if (!pixels.isFinite() || pixels <= 0) return null
            val corners = iconRadius.invoke(instance.invoke(null), pixels) as Float
            return corners.takeIf { it.isFinite() && it >= 0 }?.coerceAtMost(pixels / 2)
        }
        val folderInfo = folder.getMethod("getFolderInfo")
        val spanX = folderInfo.returnType.getField("spanX")
        val spanY = folderInfo.returnType.getField("spanY")
        val previewWidth = background.getField("mPreviewSizeX")
        val previewHeight = background.getField("mPreviewSizeY")
        fun isSingleRowOrColumn(view: Any?, pendingSpan: IntArray? = null): Boolean? {
            val info = folderInfo.invoke(view)
            val x = info?.let { spanX.getInt(it) } ?: pendingSpan?.getOrNull(0) ?: return null
            val y = info?.let { spanY.getInt(it) } ?: pendingSpan?.getOrNull(1) ?: return null
            if (x < 1 || y < 1) return null
            return x == 1 || y == 1
        }
        val image = loader.loadClass("com.android.launcher3.folder.FolderRoundImageView")
        val bind = image.getDeclaredMethod("setImageDrawable", Drawable::class.java)
        val blur = loader.loadClass("com.android.launcher3.uioverrides.states.blurdrawable.LayerBlurDrawable")
        val setBlurCorners = blur.getMethod("setCornerRadius", Float::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        val blurRadius = blur.getMethod("getMRadius")
        data class Material(val drawable: Drawable, val originalRadius: Float, val appliedRadius: Float)
        val originalMaterials = WeakHashMap<View, List<Material>>()
        fun restoreMaterial(layer: View) {
            originalMaterials.remove(layer)?.forEach { (drawable, original, applied) ->
                if (blur.isInstance(drawable)) {
                    if (blurRadius.invoke(drawable) == applied) setBlurCorners.invoke(drawable, original, true)
                } else if (drawable is GradientDrawable && drawable.cornerRadius == 0f) {
                    drawable.cornerRadius = original
                }
            }
        }
        fun useCapsuleMaterial(layer: ImageView, owner: Any?) {
            val info = folderInfo.invoke(owner) ?: return
            if (spanX.getInt(info) == spanY.getInt(info)) return
            val drawable = layer.drawable ?: return
            val width = layer.layoutParams.width
            val height = layer.layoutParams.height
            if (width <= 0 || height <= 0) return
            val changes = mutableListOf<Material>()
            if (blur.isInstance(drawable)) {
                val original = blurRadius.invoke(drawable) as Float
                val half = minOf(width, height) / 2f
                changes += Material(drawable, original, half)
                setBlurCorners.invoke(drawable, half, false)
            }
            // OOS 15's stock XML enables smooth-weight even on a gradient with a capsule radius.
            // Let the view outline shape solid fills so they reach the semicircular ends.
            fun fillToOutline(fill: Drawable) {
                if (fill is GradientDrawable && fill.cornerRadius > 0f && fill.cornerRadii == null) {
                    changes += Material(fill, fill.cornerRadius, 0f)
                    fill.cornerRadius = 0f
                }
            }
            if (drawable is LayerDrawable) {
                for (index in 0 until drawable.numberOfLayers) fillToOutline(drawable.getDrawable(index))
            } else fillToOutline(drawable)
            if (changes.isNotEmpty()) originalMaterials[layer] = changes
        }
        val originalClip = WeakHashMap<View, kotlin.Pair<ViewOutlineProvider?, Boolean>>()
        val capsule = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, minOf(view.width, view.height) / 2f)
            }
        }
        fun releaseClip(view: View) {
            restoreMaterial(view)
            val original = originalClip.remove(view) ?: return
            if (view.outlineProvider === capsule) {
                view.outlineProvider = original.first
                view.clipToOutline = original.second
                view.invalidateOutline()
            }
        }
        fun updateClip(layer: View, owner: Any?) {
            if (!enabled(LauncherFeature.FolderFollowIconCorners) || !folder.isInstance(owner) ||
                isSingleRowOrColumn(owner) != true) {
                releaseClip(layer)
                return
            }
            if (layer.outlineProvider !== capsule) {
                originalClip[layer] = layer.outlineProvider to layer.clipToOutline
                layer.outlineProvider = capsule
            }
            restoreMaterial(layer)
            if (layer is ImageView) useCapsuleMaterial(layer, owner)
            layer.clipToOutline = true
            layer.invalidateOutline()
        }
        val nativeRadii = WeakHashMap<Any, kotlin.Pair<Float, Float>>()
        val preview = folder.getMethod("getPreviewBackground")
        val context = folder.getField("mActivity")
        val setRadius = background.getMethod("setRadius", Float::class.javaPrimitiveType)
        fun applyRadius(owner: Any, view: Any, activity: Any, span: IntArray?, bound: Boolean) {
            val target = when (isSingleRowOrColumn(view, span)) {
                true -> minOf(previewWidth.getInt(owner), previewHeight.getInt(owner)).takeIf { it > 0 }?.let { it / 2f }
                false -> cornersFor((size.invoke(icon.invoke(profile.invoke(activity))) as Number).toFloat())
                null -> null
            } ?: return
            val current = radius.getFloat(owner)
            val previous = nativeRadii[owner]
            val native = if (previous != null && previous.second == current) previous.first else current
            nativeRadii[owner] = native to target
            if (bound) setRadius.invoke(owner, target) else radius.setFloat(owner, target)
        }
        fun refreshFolders() {
            if (!enabled(LauncherFeature.FolderFollowIconCorners)) return
            SystemUiWindowViews.find(loader, folder::isInstance).forEach { view ->
                val owner = preview.invoke(view)
                val activity = context.get(view)
                if (owner != null && activity != null && background.isInstance(owner)) {
                    applyRadius(owner, view, activity, null, bound = true)
                    view.invalidate()
                }
            }
            SystemUiWindowViews.find(loader, image::isInstance).forEach { updateClip(it, it.parent) }
        }
        HotReloadLifecycle.afterCommit(::refreshFolders)
        HotReloadLifecycle.register("o15:folder-background-clip", capture = { originalClip.keys.toList() },
            detach = {
                originalClip.keys.toList().forEach(::releaseClip)
                nativeRadii.forEach { (owner, values) ->
                    if (radius.getFloat(owner) == values.second) setRadius.invoke(owner, values.first)
                }
                nativeRadii.clear()
            },
            restore = { state -> (state as? List<*>)?.filterIsInstance<View>()?.forEach { updateClip(it, it.parent) } })
        ModernHookRegistry.installFast("o15:folder-bind-background", bind) { chain ->
            val result = chain.proceed()
            val layer = chain.thisObject as ImageView
            updateClip(layer, layer.parent)
            result
        }
        val transitionRadius = loader.loadClass("com.android.common.util.IconUtils").getDeclaredMethod(
            "getIconOrFolderRadius", Context::class.java, Float::class.javaPrimitiveType, View::class.java)
        ModernHookRegistry.installFast("o15:folder-transition-corners", transitionRadius) { chain ->
            val view = chain.getArg(2)
            if (!folder.isInstance(view) || !enabled(LauncherFeature.FolderFollowIconCorners)) return@installFast chain.proceed()
            val pixels = chain.getArg(1) as Float
            when (isSingleRowOrColumn(view)) {
                true -> if (pixels.isFinite() && pixels > 0) pixels / 2 else chain.proceed()
                false -> cornersFor(pixels) ?: chain.proceed()
                null -> chain.proceed()
            }
        }
        runCatching { installStripFrame(loader, folderInfo.returnType, spanX, spanY) }
            .onFailure { HookLog.w("Oxygen15Launcher", "Folder resize frame unavailable", it) }
        ModernHookRegistry.installFast("o15:folder-icon-corners", setup) { chain ->
            val result = chain.proceed()
            val view = chain.getArg(2)
            if (folder.isInstance(view) && enabled(LauncherFeature.FolderFollowIconCorners)) {
                val owner = chain.thisObject
                val activity = chain.getArg(1)
                if (owner != null && view != null && activity != null) {
                    applyRadius(owner, view, activity, chain.getArg(7) as? IntArray, bound = false)
                }
            }
            result
        }
    }

    private fun installStripFrame(loader: ClassLoader, folderInfo: Class<*>, spanX: java.lang.reflect.Field, spanY: java.lang.reflect.Field) {
        val drag = loader.loadClass("com.android.launcher3.dragndrop.OplusDragView")
        val canvasType = android.graphics.Canvas::class.java
        val getItem = drag.getMethod("getItemInfo")
        val dragBase = loader.loadClass("com.android.launcher3.dragndrop.DragView")
        val origin = dragBase.getDeclaredField("mOriginView").apply { isAccessible = true }
        val folder = loader.loadClass("com.android.launcher3.folder.FolderIcon")
        val getFolder = folder.getMethod("getFolderInfo")
        fun strip(info: Any?): Boolean {
            if (!folderInfo.isInstance(info)) return false
            val x = spanX.getInt(info)
            val y = spanY.getInt(info)
            return x == 1 && y > 1 || y == 1 && x > 1
        }
        val clip = android.graphics.Path()
        // Clip the preview content only. OplusDragView paints its resize handle after super.draw.
        ModernHookRegistry.installFast("o15:strip-folder-drag", dragBase.getDeclaredMethod("draw", canvasType)) { chain ->
            val view = chain.thisObject as? View ?: return@installFast chain.proceed()
            if (!drag.isInstance(view) || !enabled(LauncherFeature.FolderFollowIconCorners)) return@installFast chain.proceed()
            val info = getItem.invoke(view) ?: origin.get(view)?.takeIf(folder::isInstance)?.let { getFolder.invoke(it) }
            if (!strip(info) || view.width <= 0 || view.height <= 0) return@installFast chain.proceed()
            val radius = minOf(view.width, view.height) / 2f
            clip.rewind()
            clip.addRoundRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), radius, radius, android.graphics.Path.Direction.CW)
            val canvas = chain.getArg(0) as android.graphics.Canvas
            val save = canvas.save()
            try {
                canvas.clipPath(clip)
                chain.proceed()
            } finally {
                canvas.restoreToCount(save)
            }
        }
        val runtime = com.mi.onextbox.lsp.compat.ModernHookRuntime.requireModule()
        val flexible = loader.loadClass("com.android.launcher3.folder.FlexibleFolderIcon")
        for (caller in listOf(folder.getDeclaredMethod("dispatchDraw", canvasType),
            flexible.getDeclaredMethod("dispatchDraw", canvasType), drag.getDeclaredMethod("draw", canvasType))) {
            runCatching { runtime.deoptimize(caller) }
        }
        val painter = loader.loadClass("com.android.launcher.layout.IResizeFramePainter")
        val drawFrame = painter.declaredMethods.single { it.name == "drawResizeFrame" }
        val bounds = painter.getMethod("getResizeFrameBounds")
        // Some launcher drawing paths call the folder radius directly instead of the shared painter.
        ModernHookRegistry.installFast("o15:strip-folder-frame-radius", folder.getDeclaredMethod("getResizeFrameRadius")) { chain ->
            val view = chain.thisObject
            if (!enabled(LauncherFeature.FolderFollowIconCorners) || !strip(getFolder.invoke(view)))
                return@installFast chain.proceed()
            val rect = bounds.invoke(view) as android.graphics.Rect
            val shortSide = minOf(rect.width(), rect.height())
            if (shortSide > 0) shortSide / 2f else chain.proceed()
        }
        val stroke = painter.getMethod("getStrokeManager")
        val frameWidth = stroke.returnType.getMethod("getMFrameStrokeWidth")
        val handleWidth = stroke.returnType.getMethod("getMHandleStrokeWidth")
        val opacity = stroke.returnType.getMethod("getMStrokeAlpha")
        val host = stroke.returnType.getMethod("getHostView")
        val visible = painter.getMethod("shouldDrawResizeFrame")
        val frameColor = painter.getDeclaredMethod("getItemFrameColor", Context::class.java).apply { isAccessible = true }
        val handleColor = painter.getDeclaredMethod("getHandleColor", Context::class.java).apply { isAccessible = true }
        val infoType = drawFrame.parameterTypes[2]
        val launcherType = drawFrame.parameterTypes[1]
        val supported = loader.loadClass("com.android.launcher.layout.ItemResizeFrame")
            .getMethod("isSupportReSizeItemIcon", Context::class.java, infoType)
        val handleRadius = loader.loadClass("com.android.launcher.layout.resizeframeanim.ItemResizeFrameAnimUtils")
            .getMethod("getHandleRadius", launcherType, infoType)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
        ModernHookRegistry.installFast("o15:strip-folder-resize-frame", drawFrame) { chain ->
            val info = chain.getArg(2)
            if (!enabled(LauncherFeature.FolderFollowIconCorners) || !folderInfo.isInstance(info))
                return@installFast chain.proceed()
            val x = spanX.getInt(info)
            val y = spanY.getInt(info)
            if (!(x == 1 && y > 1 || y == 1 && x > 1)) return@installFast chain.proceed()
            val launcher = chain.getArg(1) as Context
            val self = chain.thisObject
            val manager = stroke.invoke(self) ?: return@installFast chain.proceed()
            if (visible.invoke(self) != true || supported.invoke(null, launcher, info) != true) return@installFast chain.proceed()
            val view = host.invoke(manager) as View
            val rect = android.graphics.RectF(bounds.invoke(self) as android.graphics.Rect)
            if (rect.isEmpty) return@installFast chain.proceed()
            val rtl = launcher.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            if (rtl) rect.offset(view.width - rect.right - rect.left, 0f)
            val width = frameWidth.invoke(manager) as Float
            rect.inset(-width / 2, -width / 2)
            val radius = minOf(rect.width(), rect.height()) / 2
            val alpha = (opacity.invoke(manager) as Float).coerceIn(0f, 1f)
            val canvas = chain.getArg(0) as android.graphics.Canvas
            paint.strokeWidth = width
            paint.color = frameColor.invoke(self, launcher) as Int
            paint.alpha = (paint.alpha * alpha).roundToInt()
            canvas.drawRoundRect(rect, radius, radius, paint)
            val arc = android.graphics.RectF(rect)
            if (rtl) arc.right = arc.left + 2 * radius else arc.left = arc.right - 2 * radius
            arc.top = arc.bottom - 2 * radius
            val sweep = (90f * (handleRadius.invoke(null, launcher, info) as Number).toFloat() / radius).coerceIn(0f, 90f)
            paint.color = handleColor.invoke(self, launcher) as Int
            paint.alpha = (255 * alpha).roundToInt()
            paint.strokeWidth = handleWidth.invoke(manager) as Float
            paint.strokeCap = android.graphics.Paint.Cap.ROUND
            canvas.drawArc(arc, (if (rtl) 135f else 45f) - sweep / 2, sweep, false, paint)
            null
        }
    }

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
        activate(LauncherFeature.FolderFollowIconCorners, { it.name == "updateParamsBeforeSetup" ||
            HotReloadLifecycle.hasRestoredState("o15:folder-background-clip") }) { folderCorners(loader) }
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
            customization.map { it.key } + badges.map { it.key } + listOf(LauncherFeature.FolderFollowIconCorners,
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

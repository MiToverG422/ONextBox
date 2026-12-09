package com.mi.onextbox.lsp

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernMethodHook
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Modifier

// ColorOS paints every notification badge — the plain dot and the number pill — with one fixed
// red (#ffeb3b2f). This hooker tints the shared dot drawable and the number pill gradient with the
// host icon's dominant color for the duration of each draw, restoring the stock red afterwards.
//
// The dominant color is restored at the source. Workspace icons carry color=0 because
// OplusLauncherActivityCachingLogic.loadIcon() builds the BitmapInfo via BitmapInfo.fromBitmap()
// (hard-codes color=0), and IconCache later clones/repaints that BitmapInfo (copying color=0) before
// the drawable is made. So the only reliable restore point is BitmapInfo.newIcon(), the sole creator
// of the drawable: it reads this.color into the new FastBitmapDrawable. We fill this.color there
// (before the constructor consumes it) using ColorOS's own ColorExtractor over the icon bitmap.
internal object LauncherNotificationDotColorHooker {
    private val oxygen15 get() = SystemAdaptationDetector.current() == SystemAdaptationVersion.OxygenOs15
    private const val TAG = "ONextBox-LauncherDotColor"
    private const val OPLUS_DOT_RENDERER = "com.android.launcher3.icons.OplusDotRenderer"
    private const val BITMAP_INFO = "com.android.launcher3.icons.BitmapInfo"
    private const val COLOR_EXTRACTOR = "com.android.launcher3.icons.ColorExtractor"
    private const val BIG_FOLDER_PREVIEW = "com.android.launcher3.folder.big.BigFolderPreviewItemManager"
    private const val BIG_FOLDER_NUM_BADGE = "com.android.launcher3.folder.big.BigFolderNumBadgeRender"
    private const val FOLDER_ICON = "com.android.launcher3.folder.FlexibleFolderIcon"
    private const val SHORTCUT_CONTAINER = "com.android.launcher3.viewcontainer.ShortcutContainer"

    @Volatile
    private var dotDrawable: Drawable? = null
    private var readDotDrawable: (() -> Drawable?)? = null

    @Volatile
    private var extractor: Any? = null

    @Volatile
    private var launcherClassLoader: ClassLoader? = null

    // Carries the color from BigFolderPreviewItemManager.drawDotIfNecessary to BigFolderNumBadgeRender.draw.
    private val pendingFolderDotColor = ThreadLocal<Int>()

    fun hook(loader: ClassLoader) {
        launcherClassLoader = loader
        runCatching { installRestoreColor(loader) }.onSuccess {
            HookLog.i(TAG, "Icon color restoration installed")
        }.onFailure {
            HookLog.w(TAG, "Icon color restoration unavailable, stock color retained", it)
        }
        runCatching { installDot(loader) }.onSuccess {
            HookLog.i(TAG, "Dot color gate installed")
        }.onFailure {
            HookLog.w(TAG, "Dot color unavailable, stock color retained", it)
        }
        runCatching { installNumber(loader) }.onSuccess {
            HookLog.i(TAG, "Number badge color gate installed")
        }.onFailure {
            HookLog.w(TAG, "Number badge color unavailable, stock color retained", it)
        }
        runCatching { installBigFolder(loader) }.onSuccess {
            HookLog.i(TAG, "Big folder badge color gate installed")
        }.onFailure {
            HookLog.w(TAG, "Big folder badge color unavailable, stock color retained", it)
        }
        runCatching { installFolderIcon(loader) }.onSuccess {
            HookLog.i(TAG, "Folder icon badge color gate installed")
        }.onFailure {
            HookLog.w(TAG, "Folder icon badge color unavailable, stock color retained", it)
        }
        runCatching { installShortcutContainer(loader) }.onSuccess {
            HookLog.i(TAG, "Shortcut container badge color gate installed")
        }.onFailure {
            HookLog.w(TAG, "Shortcut container badge color unavailable", it)
        }
        // Animated icon nodes also record badges through this caller. Invalidate
        // compiled copies of the draw methods so they cannot bypass the tint hooks.
        runCatching {
            ModernReflect.findClass("com.android.launcher3.iconrender.impl.IconNotificationDotRenderer", loader)
                .declaredMethods.filter {
                    it.name.startsWith("drawDotIfNecessary") &&
                        it.parameterTypes.contentEquals(arrayOf(android.graphics.Canvas::class.java))
                }.forEach { ModernHookRuntime.requireModule().deoptimize(it) }
        }.onFailure { HookLog.w(TAG, "Animated badge caller unavailable", it) }
    }

    private fun installShortcutContainer(loader: ClassLoader) {
        val type = ModernReflect.findClass(SHORTCUT_CONTAINER, loader)
        val render = type.declaredMethods.single {
            it.name == "dispatchDraw" &&
                it.parameterTypes.contentEquals(arrayOf(android.graphics.Canvas::class.java))
        }
        // The return animation draws its badge from a container rather than the
        // workspace BubbleTextView. Its DrawParams do not carry an icon color.
        ModernHookRegistry.installCompat("$TAG:shortcut-container", render, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                val host = param.thisObject ?: return
                val color = iconColor(host) ?: return
                val renderer = ModernReflect.getObjectField(host, "mDotRenderer")
                    ?: return
                tint(param, resolveDotDrawable(loader), color)
                tint(param, numberPill(renderer), color)
                textColor(param, renderer, color)
            }
        })
    }

    // Recompute the icon's dominant color at drawable creation when newIcon() is about to read a
    // color that is still unset (0). BitmapInfo.color is final, but we mutate it before the
    // constructor consumes it; this is the one point where the value reliably reaches the drawable.
    private fun installRestoreColor(loader: ClassLoader) {
        val info = ModernReflect.findClass(BITMAP_INFO, loader)
        val newIcon = info.declaredMethods.single {
            it.name == "newIcon" && it.parameterTypes.size == 2 && it.returnType.name == "com.android.launcher3.icons.FastBitmapDrawable"
        }
        runCatching { ModernHookRuntime.requireModule().deoptimize(newIcon) }
        ModernHookRegistry.installCompat("$TAG:restore-color", newIcon, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                restoreColor(param.thisObject ?: return)
            }
        })
    }

    private fun installDot(loader: ClassLoader) {
        val renderer = ModernReflect.findClass(OPLUS_DOT_RENDERER, loader)
        val draw = renderer.declaredMethods.single { it.name == "draw" && it.parameterCount == (if (oxygen15) 2 else 3) }
        dotDrawable = null
        readDotDrawable = null
        if (!oxygen15 && SystemAdaptationDetector.current() != SystemAdaptationVersion.ColorOs16) {
            val holder by lazy {
                runCatching {
                    val field = LauncherDexResolver.field(loader, "notification-dot-drawable") { dex ->
                        requireNotNull(dex.getMethodData(draw)).usingFields.map { it.field }.distinctBy { it.descriptor }.single { data ->
                            val member = data.getFieldInstance(loader)
                            Modifier.isStatic(member.modifiers) && member.type.methods.any { it.name == "getValue" && it.parameterCount == 0 }
                        }
                    }
                    field to field.type.getMethod("getValue")
                }.onFailure { HookLog.w(TAG, "Unable to resolve the notification dot drawable", it) }.getOrNull()
            }
            readDotDrawable = { holder?.let { (field, getter) -> getter.invoke(field.get(null)) as? Drawable } }
        }
        runCatching { ModernHookRuntime.requireModule().deoptimize(draw) }
        ModernHookRegistry.installCompat("$TAG:dot", draw, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                // The renderer pipeline calls setDrawDotView(hostView) right before draw(), so the
                // host BubbleTextView is available here even though draw() has no host parameter.
                val host = if (oxygen15) null else ModernReflect.getObjectField(param.thisObject ?: return, "drawDotView")
                val color = iconColor(host) ?: drawParamsColor(param.args[1]) ?: return
                val drawable = resolveDotDrawable(loader) ?: return
                tint(param, drawable, color)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                super.afterHookedMethod(param)
            }
        })
    }

    private fun installNumber(loader: ClassLoader) {
        val renderer = ModernReflect.findClass(OPLUS_DOT_RENDERER, loader)
        val drawNumber = renderer.declaredMethods.single { it.name == "drawNumber" && it.parameterCount == (if (oxygen15) 4 else 5) }
        runCatching { ModernHookRuntime.requireModule().deoptimize(drawNumber) }
        ModernHookRegistry.installCompat("$TAG:number", drawNumber, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                // drawNumber(Canvas, int count, DrawParams, Boolean, View host) — the last arg is
                // the host BubbleTextView.
                val color = iconColor(param.args.getOrNull(4)) ?: drawParamsColor(param.args[2]) ?: return
                val pill = numberPill(param.thisObject) ?: return
                tint(param, pill, color)
                textColor(param, param.thisObject, color)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                super.afterHookedMethod(param)
            }
        })
    }

    // Big folders paint a notification dot per previewed app via BigFolderNumBadgeRender, which    // builds its own DotRenderer$DrawParams (no host view) and never sees the app's icon color. We
    // compute the color in drawDotIfNecessary (which has the WorkspaceItemInfo) and hand it to the
    // badge renderer through a thread-local; both the plain dot and the number pill read it.
    private fun installBigFolder(loader: ClassLoader) {
        val manager = ModernReflect.findClass(BIG_FOLDER_PREVIEW, loader)
        val drawDot = manager.declaredMethods.single {
            it.name == "drawDotIfNecessary" && it.parameterTypes.size == 2 &&
                it.parameterTypes[1].name.endsWith("PreviewItemDrawingParams")
        }
        runCatching { ModernHookRuntime.requireModule().deoptimize(drawDot) }
        ModernHookRegistry.installCompat("$TAG:big-folder-dot-color", drawDot, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                val params = param.args[1] ?: return
                val item = ModernReflect.getObjectField(params, "item") ?: return
                val info = ModernReflect.getObjectField(item, "bitmap") ?: return
                val color = ModernReflect.getIntField(info, "color")
                if (color == 0 || color == -0x1000000) return
                pendingFolderDotColor.set(scrim(color))
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                pendingFolderDotColor.remove()
            }
        })

        val render = ModernReflect.findClass(BIG_FOLDER_NUM_BADGE, loader)
        val draw = render.declaredMethods.single { it.name == "draw" && it.parameterCount == (if (oxygen15) 3 else 4) }
        val drawNumber = render.declaredMethods.single {
            it.name == "drawNumberForBigFolderItem" && it.parameterCount == (if (oxygen15) 4 else 6)
        }
        runCatching { ModernHookRuntime.requireModule().deoptimize(draw) }
        runCatching { ModernHookRuntime.requireModule().deoptimize(drawNumber) }
        ModernHookRegistry.installCompat("$TAG:big-folder-dot", draw, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                val color = pendingFolderDotColor.get() ?: return
                val drawable = resolveDotDrawable(loader) ?: return
                tint(param, drawable, color)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                super.afterHookedMethod(param)
            }
        })
        ModernHookRegistry.installCompat("$TAG:big-folder-number", drawNumber, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                val color = pendingFolderDotColor.get() ?: return
                val pill = numberPill(param.thisObject) ?: return
                tint(param, pill, color)
                textColor(param, param.thisObject, color)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                super.afterHookedMethod(param)
            }
        })
    }

    // A folder icon aggregates several apps; its notification dot belongs to whichever app inside
    // actually has a notification. FlexibleFolderIcon.drawDot() (the desktop folder icon) draws via
    // mDotRenderer without setting drawDotView first, so the regular installDot hook never sees a
    // host. Hook drawDot directly, resolve the first notified item in the folder's contents, and
    // tint the shared dot drawable with that app's dominant color for the duration of the draw.
    private fun installFolderIcon(loader: ClassLoader) {
        val folderIcon = ModernReflect.findClass(FOLDER_ICON, loader)
        val drawDot = folderIcon.declaredMethods.single { it.name == "drawDot" && it.parameterTypes.size == 1 }
        runCatching { ModernHookRuntime.requireModule().deoptimize(drawDot) }
        ModernHookRegistry.installCompat("$TAG:folder-icon-dot", drawDot, object : ScopedTintHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!enabled()) return
                val host = param.thisObject ?: return
                val color = folderDotColor(host) ?: return
                // Both the plain dot (draw) and the number pill (drawNumber) read from the renderer,
                // so tint both for the duration of the draw.
                val drawable = resolveDotDrawable(loader)
                tint(param, drawable, color)
                val pill = numberPill(ModernReflect.getObjectField(host, "mDotRenderer"))
                tint(param, pill, color)
                val renderer = ModernReflect.getObjectField(host, "mDotRenderer")
                textColor(param, renderer, color)
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                super.afterHookedMethod(param)
            }
        })
    }

    // Restore only state changed by this invocation, including nested folder draws and failures.
    private abstract class ScopedTintHook : ModernMethodHook() {
        private val restores = java.util.Collections.synchronizedMap(
            java.util.IdentityHashMap<MethodHookParam, MutableList<() -> Unit>>()
        )

        protected fun tint(param: MethodHookParam, drawable: Drawable?, color: Int) {
            drawable ?: return
            val original = drawable.colorFilter
            restores.getOrPut(param) { mutableListOf() }.add { drawable.colorFilter = original }
            drawable.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }

        protected fun textColor(param: MethodHookParam, renderer: Any?, color: Int) {
            renderer ?: return
            val original = ModernReflect.getIntField(renderer, "mBadgeNumTextColor")
            restores.getOrPut(param) { mutableListOf() }.add {
                ModernReflect.setIntField(renderer, "mBadgeNumTextColor", original)
            }
            setTextColorForBg(renderer, color)
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            restores.remove(param)?.asReversed()?.forEach { restore -> runCatching { restore() } }
        }
    }

    // Resolve the first notified app inside the folder, then return its (scrimmed) dominant color.
    private fun folderDotColor(folderIcon: Any): Int? {
        val folderInfo = ModernReflect.getObjectField(folderIcon, "mInfo") ?: return null
        val contents = ModernReflect.getObjectField(folderInfo, "contents") as? List<*> ?: return null
        val activity = ModernReflect.getObjectField(folderIcon, "mActivity") ?: return null
        for (item in contents) {
            if (item == null) continue
            val dotInfo = runCatching {
                ModernReflect.callMethod(activity, "getDotInfoForItem", item)
            }.getOrNull() ?: continue
            // A non-null DotInfo is not enough; it must actually show a badge (number type 1 or dot
            // type 2), matching OplusFolderDotInfo.extractDotInfoFromItems().
            val hasNumber = runCatching { ModernReflect.callMethod(dotInfo, "getBadgeType") as? Number }
                .getOrNull()?.toInt() == 1
            val hasDot = runCatching { ModernReflect.callMethod(dotInfo, "canShowDot") as? Boolean }
                .getOrNull() == true
            if (!hasNumber && !hasDot) continue
            val info = ModernReflect.getObjectField(item, "bitmap") ?: continue
            val color = ModernReflect.getIntField(info, "color")
            if (color != 0 && color != -0x1000000) return scrim(color)
            val bitmap = ModernReflect.getObjectField(info, "icon") as? Bitmap ?: continue
            val extracted = dominantColor(bitmap) ?: continue
            return scrim(extracted)
        }
        return null
    }

    // Runs ColorOS's own ColorExtractor over the icon bitmap when color is unset (0 or opaque
    // black, the extractor's "no dominant color" fallback). Workspace icons are HARDWARE-config
    // bitmaps whose getPixel() throws, so copy to ARGB_8888 first.
    private fun restoreColor(info: Any) {
        val before = ModernReflect.getIntField(info, "color")
        val bitmap = ModernReflect.getObjectField(info, "icon") as? Bitmap
        // 0 (unset) and 0xFF000000 (extractor's black fallback) both mean "no real color".
        if (before != 0 && before != -0x1000000) return
        if (bitmap == null) return
        val value = dominantColor(bitmap) ?: return
        runCatching { ModernReflect.setIntField(info, "color", value) }
    }

    // Extract the dominant color via ColorOS's own ColorExtractor. Returns null when the icon has
    // no usable color. Workspace icons are HARDWARE-config bitmaps whose getPixel() throws, so copy
    // to ARGB_8888 first.
    private fun dominantColor(bitmap: Bitmap): Int? {
        val ex = extractor() ?: return null
        val software = if (bitmap.config == Bitmap.Config.HARDWARE) {
            runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
        } else {
            bitmap
        }
        val value = try {
            runCatching { ModernReflect.callMethod(ex, "findDominantColorByHue", software) as? Number }
                .getOrNull()?.toInt() ?: 0
        } finally {
            if (software !== bitmap) software.recycle()
        }
        return if (value == 0 || value == -0x1000000) null else value
    }

    // AOSP IconPalette.getMutedColor(color, 0.54f): composite white at alpha 138 over the color.
    private fun scrim(color: Int): Int {
        val r = (Color.red(color) * (255 - 138) + 255 * 138) / 255
        val g = (Color.green(color) * (255 - 138) + 255 * 138) / 255
        val b = (Color.blue(color) * (255 - 138) + 255 * 138) / 255
        return Color.rgb(r, g, b)
    }

    private fun extractor(): Any? {
        extractor?.let { return it }
        val loader = launcherClassLoader ?: return null
        extractor = runCatching {
            ModernReflect.newInstance(ModernReflect.findClass(COLOR_EXTRACTOR, loader))
        }.getOrNull()
        return extractor
    }

    // host -> icon drawable -> getIconColor(), which already applies the 54% white scrim. Stacked
    // category preview icons (OplusStackedBubbleTextView) carry a translucent placeholder white and
    // their tag is a list of AppInfo, so resolve the color from the first notified app instead.
    // During the category-folder open transition the icon is a temporary LayerDrawable whose
    // getIconColor() returns null, so fall back to the host's tag bitmap color.
    private fun iconColor(host: Any?): Int? {
        if (host == null) return null
        if (host.javaClass.name == SHORTCUT_CONTAINER) {
            val child = runCatching { ModernReflect.callMethod(host, "getApplicationChild") }.getOrNull()
            iconColor(child)?.let { return it }
            val info = runCatching { ModernReflect.getObjectField(host, "mInfo") }.getOrNull()
            val app = runCatching { ModernReflect.callMethod(info, "getApplicationItem") }.getOrNull()
            return itemBitmapColor(app)
        }
        val tag = runCatching { ModernReflect.callMethod(host, "getTag") }.getOrNull()
        if (tag is List<*>) {
            // Stacked category icon: pick the first app that actually has a notification.
            val activity = ModernReflect.getObjectField(host, "mActivity")
            for (app in tag) {
                if (app == null) continue
                val dotInfo = runCatching {
                    ModernReflect.callMethod(activity, "getDotInfoForItem", app)
                }.getOrNull() ?: continue
                val hasNumber = runCatching { ModernReflect.callMethod(dotInfo, "getBadgeType") as? Number }
                    .getOrNull()?.toInt() == 1
                val hasDot = runCatching { ModernReflect.callMethod(dotInfo, "canShowDot") as? Boolean }
                    .getOrNull() == true
                if (!hasNumber && !hasDot) continue
                val info = ModernReflect.getObjectField(app, "bitmap") ?: continue
                val color = ModernReflect.getIntField(info, "color")
                if (color != 0 && color != -0x1000000 && Color.alpha(color) == 0xFF) return scrim(color)
                val bitmap = ModernReflect.getObjectField(info, "icon") as? Bitmap ?: continue
                val extracted = dominantColor(bitmap) ?: continue
                return scrim(extracted)
            }
            return null
        }
        // Item data survives the temporary drawable swaps used by long-press,
        // drag and return animations; use it before the transient icon surface.
        itemBitmapColor(tag)?.let { return it }
        val icon = runCatching { ModernReflect.callMethod(host, "getIcon") }.getOrNull()
        val value = runCatching { ModernReflect.callMethod(icon, "getIconColor") as? Number }.getOrNull()?.toInt()
        if (value != null && value != 0 && Color.alpha(value) == 0xFF) return value
        // Fallback: the icon is a transient LayerDrawable (category-folder open animation) or its
        // color is unset; read the dominant color from the item's bitmap.
        return itemBitmapColor(tag)
    }

    private fun drawParamsColor(params: Any?): Int? {
        params ?: return null
        val color = runCatching { ModernReflect.getIntField(params, "appColor") }.getOrNull()
            ?: return null
        return color.takeIf { it != Color.BLACK && Color.alpha(it) == 255 }
    }

    // Read the (scrimmed) dominant color from a WorkspaceItemInfo's bitmap, extracting it if the
    // stored color is still unset.
    private fun itemBitmapColor(item: Any?): Int? {
        if (item == null) return null
        val info = runCatching { ModernReflect.getObjectField(item, "bitmap") }.getOrNull() ?: return null
        val color = ModernReflect.getIntField(info, "color")
        if (color != 0 && color != -0x1000000 && Color.alpha(color) == 0xFF) return scrim(color)
        val bitmap = ModernReflect.getObjectField(info, "icon") as? Bitmap ?: return null
        val extracted = dominantColor(bitmap) ?: return null
        return scrim(extracted)
    }

    private fun numberPill(host: Any?): GradientDrawable? =
        ModernReflect.getObjectField(host ?: return null, "mGradientNumBg") as? GradientDrawable

    // Keep the badge hue in its text, with enough contrast against the pastel fill.
    private fun setTextColorForBg(renderer: Any?, bg: Int) {
        if (renderer == null) return
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(bg, hsl)
        hsl[2] = 0.22f
        var textColor = ColorUtils.HSLToColor(hsl)
        while (ColorUtils.calculateContrast(textColor, bg) < 4.5 && hsl[2] > 0.04f) {
            hsl[2] -= 0.02f
            textColor = ColorUtils.HSLToColor(hsl)
        }
        runCatching { ModernReflect.setIntField(renderer, "mBadgeNumTextColor", textColor) }
    }

    private fun resolveDotDrawable(loader: ClassLoader): Drawable? {
        dotDrawable?.let { return it }
        dotDrawable = runCatching {
            if (oxygen15 || SystemAdaptationDetector.current() == SystemAdaptationVersion.ColorOs16) {
                val cache = ModernReflect.findClass("com.android.common.util.CacheUtils", loader)
                val instance = cache.getDeclaredField("INSTANCE").get(null)
                return@runCatching cache.getDeclaredMethod("getDotDrawable").invoke(instance) as? GradientDrawable
            }
            readDotDrawable?.invoke()
        }.getOrNull()
        return dotDrawable
    }

    private fun enabled() = LspConfig.isLauncherFeatureEnabledXposed(LauncherFeature.ColorfulNotificationDot)
}

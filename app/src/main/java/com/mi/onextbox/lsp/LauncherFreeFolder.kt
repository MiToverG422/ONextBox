package com.mi.onextbox.lsp

import android.graphics.Point
import android.view.View
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import java.lang.reflect.AccessibleObject
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Free folder: drag the resize-frame handle of a desktop folder to switch between
 * 1×1 · 1×2 · 2×1 · 2×2 · 3×1 · 4×1 · 3×2.
 *
 * Stock ItemResizeFrame only toggles folders between 1×1 and 2×2. For folders we replace
 * visualizeResizeForDelta: finger delta → wanted span → nearest allowed span, then call the
 * stock commit steps of the resize manager (space check → apply span → animate).
 * The preview rule is widened for the new sizes (stock uses 3 columns for any span ≥ 2).
 */
internal object LauncherFreeFolder {
    private const val TAG = "LauncherFreeFolder"
    private val SPANS = arrayOf(
        intArrayOf(1, 1), intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, 2),
        intArrayOf(3, 1), intArrayOf(4, 1), intArrayOf(3, 2),
    )
    private val INT = Int::class.javaPrimitiveType!!
    private val FLOAT = Float::class.javaPrimitiveType!!
    private val BOOL = Boolean::class.javaPrimitiveType!!

    /** Span at the start of the current drag, per resize frame. */
    private val dragStart = WeakHashMap<Any, IntArray>()
    /** Span we applied last, per resize frame (the manager's CellAndSpan keeps the original). */
    private val applied = WeakHashMap<Any, IntArray>()
    /** Frames whose folder changed span during the current drag. */
    private val changed = WeakHashMap<Any, Boolean>()

    fun hook(loader: ClassLoader) {
        runCatching { hookResize(loader) }.onFailure { HookLog.w(TAG, "Free folder resize unavailable", it) }
        runCatching { hookPreviewGrid(loader) }.onFailure { HookLog.w(TAG, "Free folder preview grid unavailable", it) }
    }

    private fun enabled() = HookConfigSnapshot.boolean(LauncherFeature.FreeFolder.key, false)
        ?: LspConfig.isLauncherFeatureEnabledXposed(LauncherFeature.FreeFolder)

    private fun <T : AccessibleObject> T.open(): T = apply { isAccessible = true }

    private fun hookResize(loader: ClassLoader) {
        val frame = loader.loadClass("com.android.launcher.layout.ItemResizeFrame")
        val folderIcon = loader.loadClass("com.android.launcher3.folder.FolderIcon")
        // The resize manager is obfuscated; FolderIcon.getResizeAnimManager() names its type.
        val manager = folderIcon.getDeclaredMethod("getResizeAnimManager").returnType
        val cellAndSpan = loader.loadClass("com.android.launcher3.util.CellAndSpan")
        val cellLayout = loader.loadClass("com.android.launcher3.CellLayout")

        val check = manager.declaredMethods.single {
            it.parameterTypes.contentEquals(arrayOf(INT, INT, INT, INT)) && it.returnType == BOOL
        }.open()
        val apply = manager.declaredMethods.single {
            it.parameterTypes.contentEquals(arrayOf(INT, INT, INT, INT)) && it.returnType == Void.TYPE
        }.open()
        val animate = manager.declaredMethods.single {
            it.parameterTypes.contentEquals(arrayOf(INT, INT, FLOAT, FLOAT, BOOL)) && it.returnType == Void.TYPE
        }.open()
        val spanField = manager.declaredFields.single { it.type == cellAndSpan }.open()
        val layoutField = manager.declaredFields.single { it.type == cellLayout }.open()
        // FolderIcon.getResizeAnimManager() is null while the frame owns the manager.
        val managerField = frame.declaredFields.first { it.type == manager }.open()
        val itemView = frame.getMethod("getItemView")
        val cellX = cellAndSpan.getField("cellX")
        val cellY = cellAndSpan.getField("cellY")
        val spanX = cellAndSpan.getField("spanX")
        val spanY = cellAndSpan.getField("spanY")
        val cellWidth = cellLayout.getMethod("getCellWidth")
        val cellHeight = cellLayout.getMethod("getCellHeight")
        val countX = cellLayout.getMethod("getCountX")
        val countY = cellLayout.getMethod("getCountY")
        val border = runCatching { cellLayout.getDeclaredField("mBorderSpace").open() }.getOrNull()

        val visualize = frame.getDeclaredMethod("visualizeResizeForDelta", INT, INT)
        ModernHookRegistry.installFast("$TAG:visualize", visualize) { chain ->
            if (!enabled()) return@installFast chain.proceed()
            val host = chain.thisObject ?: return@installFast chain.proceed()
            val item = itemView.invoke(host)
            if (!folderIcon.isInstance(item)) return@installFast chain.proceed()
            val mgr = managerField.get(host) ?: return@installFast chain.proceed()
            val cs = spanField.get(mgr) ?: return@installFast chain.proceed()
            val layout = layoutField.get(mgr) as? View ?: return@installFast chain.proceed()

            var dx = chain.getArg(0) as Int
            val dy = chain.getArg(1) as Int
            if (dx == 0 && dy == 0) {
                // Called once more with (0,0) on release: keep the size, next drag starts from here.
                dragStart.remove(host)
                // Stock only rebuilds the preview when the folder type changes (e.g. 1×1 → wide → big),
                // so 2×1 → 3×1 → 4×1 kept the old 3-slot layout. Rebuild once the resize animation settles.
                if (changed.remove(host) != null) rebuildPreviewLater(item as View)
                return@installFast null
            }
            val x = cellX.getInt(cs)
            val y = cellY.getInt(cs)
            val current = applied[host] ?: intArrayOf(spanX.getInt(cs), spanY.getInt(cs))
            val start = dragStart.getOrPut(host) { current.copyOf() }

            val gap = border?.get(layout) as? Point
            val pitchX = (cellWidth.invoke(layout) as Int) + (gap?.x ?: 0)
            val pitchY = (cellHeight.invoke(layout) as Int) + (gap?.y ?: 0)
            if (layout.layoutDirection == View.LAYOUT_DIRECTION_RTL) dx = -dx
            val wantX = maxOf(1, Math.round(start[0] + dx / maxOf(1f, pitchX.toFloat())))
            val wantY = maxOf(1, Math.round(start[1] + dy / maxOf(1f, pitchY.toFloat())))
            val target = nearest(wantX, wantY, (countX.invoke(layout) as Int) - x, (countY.invoke(layout) as Int) - y)
                ?: return@installFast null
            if (target.contentEquals(current)) return@installFast null
            if (check.invoke(mgr, x, y, target[0], target[1]) != true) return@installFast null
            runCatching {
                // Same flag the stock path raises before applying a new span.
                val params = item!!.javaClass.getMethod("getParams").invoke(item)
                params.javaClass.getDeclaredField("k").open().setBoolean(params, true)
            }
            apply.invoke(mgr, x, y, target[0], target[1])
            animate.invoke(mgr, target[0], target[1], 0f, 0f, false)
            applied[host] = target.copyOf()
            changed[host] = true
            null
        }
        runCatching {
            ModernHookRegistry.installFast("$TAG:attach", frame.getDeclaredMethod("onAttachedToWindow")) { chain ->
                chain.thisObject?.let { dragStart.remove(it); applied.remove(it); changed.remove(it) }
                chain.proceed()
            }
        }
    }

    /** Run the stock size-change handler once the resize animation has settled (touching it mid-animation hides icons). */
    private fun rebuildPreviewLater(icon: View) {
        icon.postDelayed({
            runCatching {
                icon.javaClass.getMethod("onItemSizeChanged").invoke(icon)
                icon.invalidate()
            }.onFailure { HookLog.w(TAG, "Folder preview rebuild failed", it) }
        }, 600)
    }

    private fun nearest(wantX: Int, wantY: Int, maxX: Int, maxY: Int): IntArray? =
        SPANS.filter { it[0] <= maxX && it[1] <= maxY }
            .minByOrNull { Math.abs(it[0] - wantX) * 10 + Math.abs(it[1] - wantY) * 11 }

    /** Preview slots for the new sizes only; stock sizes (≤ 2×2) are untouched. 1.5 slots per cell like stock 2×1. */
    private fun previewColumns(sx: Int, sy: Int): Int =
        if (sx <= 2 && sy <= 2) -1 else if (sx == 1) 1 else (sx * 1.5f).toInt()

    private fun previewRows(sx: Int, sy: Int): Int =
        if (sx <= 2 && sy <= 2) -1 else if (sy == 1) 1 else (sy * 1.5f).toInt()

    private fun hookPreviewGrid(loader: ClassLoader) {
        val folderInfo = loader.loadClass("com.android.launcher3.model.data.FolderInfo")
        val sizeConfig = loader.loadClass("com.android.launcher3.folder.big.SizeSpacingConfig")
        val getSpanX = folderInfo.getMethod("getSpanX")
        val getSpanY = folderInfo.getMethod("getSpanY")

        for ((name, column) in listOf("getPreviewColumn" to true, "getPreviewRow" to false)) {
            ModernHookRegistry.installFast("$TAG:$name", folderInfo.getDeclaredMethod(name)) { chain ->
                val result = chain.proceed()
                if (!enabled() || result !is Int || result == 2) return@installFast result // 2 = four-grid display mode
                val info = chain.thisObject ?: return@installFast result
                val sx = getSpanX.invoke(info) as Int
                val sy = getSpanY.invoke(info) as Int
                val value = if (column) previewColumns(sx, sy) else previewRows(sx, sy)
                if (value > 0) value else result
            }
        }
        for ((name, column) in listOf("getItemColumnBySpan" to true, "getItemRowBySpan" to false)) {
            ModernHookRegistry.installFast("$TAG:$name", sizeConfig.getDeclaredMethod(name, INT, INT, BOOL)) { chain ->
                val result = chain.proceed()
                if (!enabled() || chain.getArg(2) == true) return@installFast result
                val sx = chain.getArg(0) as Int
                val sy = chain.getArg(1) as Int
                val value = if (column) previewColumns(sx, sy) else previewRows(sx, sy)
                if (value > 0) value else result
            }
        }

        // Stock padding assumes a wide folder has a single row, so 3×2 rows would overlap.
        // For the new multi-row sizes, centre square slots for the widened columns × rows instead.
        val padding = sizeConfig.getDeclaredMethod("getContentPadding", android.content.Context::class.java,
            INT, INT, INT, INT, BOOL, BOOL)
        val bgHorizontal = sizeConfig.getDeclaredMethod("getBgHorizontalBySpan", android.content.Context::class.java, INT, INT).open()
        val bgTop = sizeConfig.getDeclaredMethod("getBgPaddingTopBySpan", android.content.Context::class.java, INT, INT).open()
        val bgBottom = sizeConfig.getDeclaredMethod("getBgPaddingBottomBySpan", android.content.Context::class.java, INT, INT).open()
        ModernHookRegistry.installFast("$TAG:padding", padding) { chain ->
            val result = chain.proceed()
            if (!enabled() || chain.getArg(5) == true) return@installFast result
            val cellW = chain.getArg(1) as Int
            val cellH = chain.getArg(2) as Int
            val sx = chain.getArg(3) as Int
            val sy = chain.getArg(4) as Int
            val cols = previewColumns(sx, sy)
            val rows = previewRows(sx, sy)
            if (cols <= 0 || rows <= 1 || sx == sy || result == null) return@installFast result
            runCatching {
                val pad = (result.javaClass.getMethod("c").invoke(result) as Number).toInt()
                val ctx = chain.getArg(0)
                val cfg = chain.thisObject
                val w = cellW * sx - 2f * (bgHorizontal.invoke(cfg, ctx, cellW, sx) as Int)
                val h = cellH * sy - (bgTop.invoke(cfg, ctx, cellW, cellH) as Int) - (bgBottom.invoke(cfg, ctx, cellW, cellH) as Int).toFloat()
                val slot = minOf((w - 2f * pad) / cols, (h - 2f * pad) / rows)
                if (slot <= 0f) return@installFast result
                result.javaClass.getConstructor(Any::class.java, Any::class.java)
                    .newInstance(Math.round((w - cols * slot) / 2f), Math.round((h - rows * slot) / 2f))
            }.getOrElse {
                HookLog.w(TAG, "Folder padding override failed", it)
                result
            }
        }

        // The getters are tiny and may be inlined into their callers.
        deoptimize(sizeConfig, "getContentPadding", "getContentPaddingFactor", "getContentPaddingFactorInGrid",
            "getFactor", "getItemIconSize", "getPreviewIconSize", "getBigContainerRemoveIconScale")
        deoptimize(folderInfo, "getAllTypeMaxPreviewIconWithStacked", "getMaxPreviewChildWithStacked",
            "getMaxPreviewIconWithStacked", "getMaxPreviewIconWithoutStacked")
        deoptimize(loader, "com.android.launcher3.folder.OplusClippedFolderIconLayoutRule", "init", "computePreviewItemDrawingParams")
        deoptimize(loader, "com.android.launcher3.folder.FolderGridOrganizer", "calculateGridSize")
        deoptimize(loader, "com.android.launcher3.folder.FolderIcon", "updatePreviewWithTouch")
        deoptimize(loader, "com.android.launcher3.folder.FlexibleFolderIcon", "inFallenIconsRectArea")
    }

    private fun deoptimize(loader: ClassLoader, className: String, vararg names: String) {
        runCatching { deoptimize(loader.loadClass(className), *names) }
    }

    private fun deoptimize(type: Class<*>, vararg names: String) {
        val module = runCatching { ModernHookRuntime.requireModule() }.getOrNull() ?: return
        type.declaredMethods.filter { it.name in names }.forEach { method: Method ->
            runCatching { module.deoptimize(method) }
        }
    }
}

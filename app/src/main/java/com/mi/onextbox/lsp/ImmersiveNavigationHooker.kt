package com.mi.onextbox.lsp

import android.content.res.AssetManager
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Canvas
import android.graphics.Paint
import android.util.SparseArray
import android.util.TypedValue
import android.view.View
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.util.WeakHashMap

// Gesture navigation insets, handle dimensions, and system colors.
internal object ImmersiveNavigationHooker {
    private data class ResourceName(val packageName: String, val type: String, val name: String)
    private val resourceIds = WeakHashMap<AssetManager, SparseArray<ResourceName>>()
    private val targetResources = buildList<ResourceName> {
        fun addTargets(packageName: String, type: String, vararg names: String) {
            names.forEach { add(ResourceName(packageName, type, it)) }
        }
        addTargets("android", "dimen", "navigation_bar_frame_height", "navigation_bar_height",
            "navigation_bar_height_landscape", "navigation_bar_width", "navigation_bar_gesture_height")
        addTargets("com.android.systemui", "dimen", "navigation_home_handle_width",
            *ImmersiveNavigationRules.Geometry.entries.map { it.resource }.toTypedArray())
        addTargets("oplus", "dimen", "navigation_gesture_view_width", "navigation_gesture_view_landscape_width")
        addTargets("android", "bool", "config_navBarNeedsScrim", "config_attachNavBarToAppDuringTransition",
            "config_navBarTapThrough")
        addTargets("com.android.systemui", "color", "navigation_bar_home_handle_dark_color_faded",
            "navigation_bar_home_handle_light_color_faded")
    }
    private val dimensionMethods = setOf("getDimension", "getDimensionPixelSize", "getDimensionPixelOffset")
    private val colorMethods = setOf("getColor", "getColorStateList")
    private val handleClasses = listOf(
        "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle",
        "com.android.systemui.navigationbar.gestural.NavigationHandle",
    )

    fun hookSystemUi(loader: ClassLoader, oxygen15: Boolean = false) {
        if (oxygen15) retireOxygen15ColorHooks()
        val immersive = LspConfig.KEY_IMMERSIVE_NAVIGATION
        val dimensions = LspConfig.KEY_NAVIGATION_HANDLE_CUSTOM_LENGTH
        val autoHide = LspConfig.KEY_NAVIGATION_HANDLE_AUTO_HIDE
        SystemUiHookActivation.installReversible("navigation:dimensions", setOf(immersive, dimensions),
            ::dimensionsEnabled, ::isLegacyResourceTarget) {
            installHooks("dimen")
            if (oxygen15) Oxygen15HandleDimensions.install(loader)
        }
        SystemUiHookActivation.installReversible("navigation:booleans", setOf(immersive),
            LspConfig::isImmersiveNavigationEnabledXposed, ::isLegacyResourceTarget) { installHooks("bool") }
        SystemUiHookActivation.installReversible("navigation:colors", setOf(autoHide),
            LspConfig::isNavigationHandleAutoHideEnabledXposed, ::isLegacyResourceTarget) {
            if (oxygen15) Oxygen15HandleAutoHide.install(loader) else installHooks("color")
        }
        SystemUiHookActivation.installReversible("navigation:opacity", setOf(dimensions),
            LspConfig::isNavigationHandleCustomLengthEnabledXposed,
            legacyTarget = { it.name == "onDraw" && it.declaringClass.name in handleClasses }) {
            installOpacityHooks(loader)
        }
    }

    // OOS 15 now fades the handle at draw time. A running older generation can
    // still own the previous resource hooks even after the preference is switched off.
    private fun retireOxygen15ColorHooks() {
        val plan = ModernHotReloadSession.current ?: return
        for (target in plan.previousTargets) {
            val group = retiredOxygen15ColorGroup(target) ?: continue
            plan.retireStableHook(target, "onextbox.systemui.v1:immersive-navigation:$group:${target.toGenericString()}")
        }
    }

    internal fun retiredOxygen15ColorGroup(target: Executable): String? {
        if (target.name !in colorMethods || target.parameterTypes.firstOrNull() != Integer.TYPE) return null
        val parameters = target.parameterTypes
        return when (target.declaringClass) {
            Resources::class.java -> if (parameters.size == 1 ||
                (parameters.size == 2 && parameters[1] == Resources.Theme::class.java)) "resources" else null
            TypedArray::class.java -> if ((target.name == "getColor" && parameters.contentEquals(arrayOf(Integer.TYPE, Integer.TYPE))) ||
                (target.name == "getColorStateList" && parameters.size == 1)) "typed-array" else null
            else -> null
        }
    }

    fun isLegacyResourceTarget(target: Executable) =
        target.declaringClass == TypedArray::class.java && target.name == "getLayoutDimension" &&
            target.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, String::class.java))

    fun hookOxygen15SystemServer() {
        SystemUiHookActivation.installReversible("navigation:o15-server", setOf(LspConfig.KEY_IMMERSIVE_NAVIGATION),
            LspConfig::isImmersiveNavigationEnabledXposed, ::isLegacyResourceTarget) {
            // Replay the same resource overloads as the preceding system_server generation.
            installHooks(migrateServerHooks = true)
        }
    }

    fun hook(classLoader: ClassLoader? = null) {
        if (!LspConfig.isImmersiveNavigationEnabledXposed() &&
            !LspConfig.isNavigationHandleCustomLengthEnabledXposed() &&
            !LspConfig.isNavigationHandleAutoHideEnabledXposed()
        ) return
        runCatching { installHooks() }
            .onFailure { HookLog.w("ImmersiveNavigation", "Navigation resource hooks unavailable", it) }
        if (classLoader != null && LspConfig.isNavigationHandleCustomLengthEnabledXposed()) {
            installOpacityHooks(classLoader)
        }
    }

    private fun installOpacityHooks(classLoader: ClassLoader) {
        for (className in handleClasses) {
            runCatching {
                val handleClass = HostClassLookup.load(className, false, classLoader)
                val paintField = handleClass.getDeclaredField("mPaint").apply { isAccessible = true }
                val drawMethod = handleClass.getDeclaredMethod("onDraw", Canvas::class.java)
                ModernHookRegistry.installFast(
                    key = "navigation-handle:opacity:${drawMethod.toGenericString()}",
                    executable = drawMethod,
                    hooker = XposedInterface.Hooker { chain ->
                        if (!LspConfig.isNavigationHandleCustomLengthEnabledXposed()) return@Hooker chain.proceed()
                        val opacity = LspConfig.getNavigationHandleOpacityXposed()
                        if (opacity == ImmersiveNavigationRules.SYSTEM_DEFAULT) return@Hooker chain.proceed()
                        val view = chain.thisObject as? View ?: return@Hooker chain.proceed()
                        if (!gestureNavigation(view.resources)) return@Hooker chain.proceed()
                        val paint = paintField.get(view) as? Paint ?: return@Hooker chain.proceed()
                        val originalAlpha = paint.alpha
                        val alpha = ImmersiveNavigationRules.handleAlpha(originalAlpha, opacity)
                        if (alpha == originalAlpha) return@Hooker chain.proceed()
                        paint.alpha = alpha
                        try {
                            chain.proceed()
                        } finally {
                            // Restore the paint after drawing to preserve system colors and fading.
                            paint.alpha = originalAlpha
                        }
                    },
                )
            }.onFailure { HookLog.w("ImmersiveNavigation", "Handle opacity hook unavailable: $className", it) }
        }
    }

    private fun installHooks(only: String? = null, migrateServerHooks: Boolean = false) {
        fun install(key: String, executable: Executable, hooker: XposedInterface.Hooker) {
            if (migrateServerHooks) ModernHookRegistry.installFastMigrating(key, executable, 0, hooker)
            else ModernHookRegistry.installFast(key, executable, hooker)
        }
        Resources::class.java.declaredMethods.filter { method ->
            method.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType && when {
                method.name in colorMethods -> method.parameterTypes.size == 1 ||
                    method.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, Resources.Theme::class.java))
                else -> method.parameterTypes.size == 1 && (method.name in dimensionMethods || method.name == "getBoolean")
            }
        }.forEach { method ->
            val type = when (method.name) {
                in colorMethods -> "color"
                "getBoolean" -> "bool"
                else -> "dimen"
            }
            if (only != null && type != only) return@forEach
            install(
                key = "immersive-navigation:resources:${method.toGenericString()}",
                executable = method,
                hooker = XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    if (!needsLookup(type)) return@Hooker result
                    val resources = chain.thisObject as? Resources ?: return@Hooker result
                    val id = chain.getArg(0) as? Int ?: return@Hooker result
                    replacement(type, method.name, resources, id) ?: result
                },
            )
        }
        // Handle dimensions and colors from the system theme.
        TypedArray::class.java.declaredMethods.filter { method ->
            method.name in dimensionMethods || method.name == "getLayoutDimension" || method.name in colorMethods
        }.filter { method ->
            method.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType &&
                (method.name in colorMethods || method.parameterTypes.size == 2)
        }.forEach { method ->
            val type = if (method.name in colorMethods) "color" else "dimen"
            if (only != null && type != only) return@forEach
            install(
                key = "immersive-navigation:typed-array:${method.toGenericString()}",
                executable = method,
                hooker = XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    if (!needsLookup(type)) return@Hooker result
                    val values = chain.thisObject as? TypedArray ?: return@Hooker result
                    val index = chain.getArg(0) as? Int ?: return@Hooker result
                    val id = values.getResourceId(index, 0)
                    replacement(type, method.name, values.resources, id) ?: result
                },
            )
        }
        HookLog.i("ImmersiveNavigation", "Navigation resource hooks installed")
    }

    private fun needsLookup(type: String): Boolean = when (type) {
        "color" -> LspConfig.isNavigationHandleAutoHideEnabledXposed()
        "bool" -> LspConfig.isImmersiveNavigationEnabledXposed()
        else -> dimensionsEnabled()
    }

    private fun dimensionsEnabled() = LspConfig.isImmersiveNavigationEnabledXposed() ||
        LspConfig.isNavigationHandleCustomLengthEnabledXposed()

    private fun replacement(type: String, method: String, resources: Resources, id: Int): Any? {
        val name = resourceName(resources, id) ?: return null
        if (name.type != type) return null
        return when (type) {
            "color" -> replacementColor(method, resources, name)
            "bool" -> if (ImmersiveNavigationRules.isBoolean(name.packageName, name.name)) {
                ImmersiveNavigationRules.boolean(name.packageName, name.name, gestureNavigation(resources))
            } else null
            else -> replacementDimension(method, resources, name)
        }
    }

    private fun replacementColor(method: String, resources: Resources, name: ResourceName): Any? {
        if (!ImmersiveNavigationRules.isFadedHandleColor(name.packageName, name.name)) return null
        val color = ImmersiveNavigationRules.fadedHandleColor(
            name.packageName, name.name,
            gestureNavigation = gestureNavigation(resources),
            autoHideEnabled = LspConfig.isNavigationHandleAutoHideEnabledXposed(),
        ) ?: return null
        return if (method == "getColorStateList") ColorStateList.valueOf(color) else color
    }

    private fun resourceName(resources: Resources, id: Int): ResourceName? {
        if (id == 0) return null
        val assets = resources.assets
        synchronized(resourceIds) { resourceIds[assets] }?.let { return it[id] }
        // IDs vary between ROMs. Resolve only the named navigation resources in each asset set.
        val targets = SparseArray<ResourceName>(targetResources.size)
        for (target in targetResources) {
            val targetId = runCatching { resources.getIdentifier(target.name, target.type, target.packageName) }
                .getOrDefault(0)
            if (targetId != 0) targets.put(targetId, target)
        }
        return synchronized(resourceIds) { resourceIds.getOrPut(assets) { targets } }[id]
    }

    private fun gestureNavigation(resources: Resources): Boolean {
        val id = resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        return id != 0 && resources.getInteger(id) == 2
    }

    private fun replacementDimension(method: String, resources: Resources, name: ResourceName): Any? {
        if (!ImmersiveNavigationRules.isDimension(name.packageName, name.name)) return null
        if (!gestureNavigation(resources)) return null
        val immersiveEnabled = LspConfig.isImmersiveNavigationEnabledXposed()
        val customLengthEnabled = LspConfig.isNavigationHandleCustomLengthEnabledXposed()
        if (name.packageName == "android" && name.name == "navigation_bar_frame_height") {
            if (!immersiveEnabled) return null
            val id = resources.getIdentifier("navigation_bar_frame_height_gestural", "dimen", "android")
            if (id == 0) return null
            return when (method) {
                "getDimension" -> resources.getDimension(id)
                "getDimensionPixelOffset" -> resources.getDimensionPixelOffset(id)
                else -> resources.getDimensionPixelSize(id)
            }
        }
        val dimension = ImmersiveNavigationRules.dimension(
            name.packageName,
            name.name,
            resources.configuration.smallestScreenWidthDp,
            gestureNavigation = true,
            immersiveEnabled = immersiveEnabled,
            customLengthEnabled = customLengthEnabled,
            lengthDp = if (customLengthEnabled) LspConfig.getNavigationHandleLengthDpXposed()
                else ImmersiveNavigationRules.DEFAULT_LENGTH_DP,
            geometryDp = { HookConfigSnapshot.int(it.key, ImmersiveNavigationRules.SYSTEM_DEFAULT)
                ?: ImmersiveNavigationRules.SYSTEM_DEFAULT },
        ) ?: return null
        return dimensionResult(method, dimension, resources)
    }

    private fun dimensionResult(
        method: String,
        dimension: ImmersiveNavigationRules.Dimension,
        resources: Resources,
    ): Any {
        val pixels = TypedValue.applyDimension(
            if (dimension.inPixels) TypedValue.COMPLEX_UNIT_PX else TypedValue.COMPLEX_UNIT_DIP,
            dimension.value,
            resources.displayMetrics,
        )
        return when (method) {
            "getDimension" -> pixels
            "getDimensionPixelOffset" -> pixels.toInt()
            else -> if (pixels == 0f) 0 else (pixels + 0.5f).toInt().coerceAtLeast(1)
        }
    }
}

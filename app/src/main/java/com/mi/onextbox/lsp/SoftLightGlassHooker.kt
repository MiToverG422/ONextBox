package com.mi.onextbox.lsp

import android.app.Application
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import com.mi.onextbox.diagnostics.SafeModePolicy
import com.mi.onextbox.lsp.SoftLightGlassSettings.Parameter
import com.mi.onextbox.lsp.SoftLightGlassShader.PanelProgram
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.HotReloadResourceCoordinator
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import com.mi.onextbox.lsp.compat.ModernHotReloadSession
import com.mi.onextbox.lsp.compat.ModernReflect
import com.mi.onextbox.lsp.compat.SafeModeRuntime
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

internal object SoftLightGlassHooker {
    private const val STATE = "soft-light:host-programs"
    private const val TAG = "ONextBox-SoftLight"
    private const val MATERIAL_REQUEST = "// onbMaterial\n"
    private const val KEYGUARD_REQUEST = "// onbKeyguardMaterial\n"
    private val materialLoaders = GlassDrawHookLoaders()
    private val shelfLoaders = GlassDrawHookLoaders()

    fun hook(packageName: String, processName: String, loader: ClassLoader, sourceDir: String) {
        if (processName.substringBefore(':') != packageName || packageName == "android" ||
            packageName == "com.mi.onextbox") return
        if (sourceDir.startsWith("/data/") && !isUpdatedSystemApp(packageName)) return
        if (packageName == SoftLightShelfPass.PACKAGE) {
            watchShelf(loader)
            return
        }
        materialLoaders.observe(loader) {
            val keys = setOf(SoftLightGlassSettings.ENABLED, SoftLightGlassSettings.CUSTOM, SoftLightGlassSettings.SELECTION)
            SystemUiHookActivation.installReversible(STATE, keys, enabled = {
                !SafeModeRuntime.blocked && SoftLightGlassSettings.enabledXposed() &&
                    SoftLightGlassSettings.Profile(packageName).anyScene
            }, legacyTarget = {
                it.declaringClass == RuntimeShader::class.java && it is java.lang.reflect.Constructor<*>
            }) { late ->
                val saved = HotReloadLifecycle.restoredState(STATE) as? Array<*>
                // A disabled session no longer owns live RenderNodes. Re-read attached
                // materials rather than rebinding snapshots the host may have replaced.
                val current = Session(packageName, adoptExistingShaders = late || saved?.getOrNull(15) == true)
                attach(current::capture, current::detach, current::restore)
                materialLoaders.install(late) { target, adopt ->
                    install(packageName, target, current)
                    if (adopt) HotReloadLifecycle.afterCommit { current.adoptVisibleMaterials(target) }
                }
            }
        }
    }

    private fun watchShelf(loader: ClassLoader) = shelfLoaders.observe(loader) {
        val keys = setOf(SoftLightGlassSettings.ENABLED, SoftLightGlassSettings.CUSTOM,
            SoftLightGlassSettings.SELECTION, SoftLightGlassSettings.STYLE, Parameter.STRENGTH.key)
        SystemUiHookActivation.installReversible(STATE, keys, enabled = {
            !SafeModeRuntime.blocked && SoftLightGlassSettings.enabledXposed() &&
                SoftLightShelfPass.drawsCards(SoftLightGlassSettings.Profile(SoftLightShelfPass.PACKAGE))
        }) { late ->
            val current = Session(SoftLightShelfPass.PACKAGE, adoptExistingShaders = false)
            attach(current::capture, current::detach, current::restore)
            shelfLoaders.install(late, current::installShelf)
        }
        ModernHotReloadSession.current?.acceptEmptyHookSet()
    }

    internal fun attach(
        capture: () -> Any?, detach: () -> Unit, restore: (Any?) -> Unit,
        lifecycle: HotReloadResourceCoordinator = HotReloadLifecycle,
    ) {
        lifecycle.register(STATE, capture = capture, detach = detach, restore = restore)
        // complete() restores an imported participant before afterCommit actions run.
        if (!lifecycle.hasRestoredState(STATE)) lifecycle.afterCommit { restore(null) }
    }

    private fun install(packageName: String, loader: ClassLoader, current: Session) {
        val build = materialBuilder(loader)
        val coui = runCatching { SoftLightCouiPass.findSetter(loader) }.getOrNull()
        val nativeScope = packageName in SoftLightGlassSettings.mainPackages
        if (build == null && coui == null && !nativeScope) return
        synchronized(current) {
            if (build != null) {
                current.installFramework(loader)
                current.installMaterial(build, loader)
            }
            if (packageName == "com.android.systemui") {
                current.installPanelCacheCheck()
                current.watchKeyguardPlugins(loader)
            }
            if (coui != null) current.coui.install(coui)
            if (nativeScope || (build == null && coui != null)) current.installNative(loader)
        }
    }

    private fun materialBuilder(loader: ClassLoader): Method? =
        listOf("com.oplus.posteffect.agsl.BlurDrawableShaderBaseStringKt", "com.oplus.posteffect.agsl.a").firstNotNullOfOrNull { name ->
            ModernReflect.findClassIfExists(name, loader)?.declaredMethods?.singleOrNull {
                val p = it.parameterTypes
                Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && p.size == 6 &&
                    p[0] == StringBuilder::class.java && p[1] == Integer.TYPE && p[2] == Integer.TYPE &&
                    p[4] == java.lang.Boolean.TYPE && p[5] == List::class.java &&
                    (name.endsWith("Kt") || p[3].name == "com.oplus.posteffect.params.CornerType")
            }
        }

    private fun isUpdatedSystemApp(packageName: String): Boolean = runCatching {
        val threadType = HostClassLookup.load("android.app.ActivityThread")
        val thread = threadType.getMethod("currentActivityThread").invoke(null) ?: return false
        val bound = ModernReflect.getObjectField(thread, "mBoundApplication") ?: return false
        val info = ModernReflect.getObjectField(bound, "appInfo") as? ApplicationInfo ?: return false
        info.packageName == packageName &&
            info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }.getOrDefault(false)

    private class Session(private val packageName: String, private val adoptExistingShaders: Boolean) {
        private val activation = checkNotNull(HookActivationScope.current)
        private val systemUi = packageName == "com.android.systemui"
        private val main = Handler(Looper.getMainLooper())
        private val lock = Any()
        private val programs = WeakHashMap<RuntimeShader, Boolean>()
        private val nativePrograms = WeakHashMap<RuntimeShader, Boolean>()
        private val directional = WeakHashMap<RuntimeShader, Boolean>()
        private val dimmable = WeakHashMap<RuntimeShader, Boolean>()
        private val aodPrograms = WeakHashMap<RuntimeShader, Boolean>()
        private val stylePrograms = WeakHashMap<RuntimeShader, Boolean>()
        private val pluginPrograms = WeakHashMap<RuntimeShader, Boolean>()
        private val panelModes = WeakHashMap<RuntimeShader, PanelProgram>()
        private val panelOwners = WeakHashMap<Any, Boolean>()
        private val buildingPanel = ThreadLocal<PanelProgram>()
        private val baseProgramCache = if (systemUi) QsGlassBuilderCache() else null
        private val panelGetterStates = ConcurrentHashMap.newKeySet<String>()
        @Volatile private var hasLegacyPrograms = false
            set(value) {
                if (field == value) return
                field = value
                panelGetterStates.forEach(SystemUiHookActivation::recheck)
            }
        private val cachedMaterialReaders = mutableListOf<(List<Drawable>) -> Unit>()
        private val effects = WeakHashMap<RenderEffect, RuntimeShader>()
        private val nodes = WeakHashMap<RenderNode, NodeBinding>()
        private val drawables = WeakHashMap<Drawable, Boolean>()
        private data class SourceKey(val source: String, val mode: PanelProgram?)
        private val sources = LruCache<SourceKey, GlassShaderVariant>(24)
        private val layouts = WeakHashMap<String, SoftLightGlassShader.Layout>()
        private val validating = ThreadLocal<Boolean>()
        private val reported = ConcurrentHashMap.newKeySet<String>()
        private val materialOwners = ConcurrentHashMap.newKeySet<Class<*>>()
        private val keyguardLoaders = ConcurrentHashMap.newKeySet<ClassLoader>()
        @Volatile private var frameworkMaterialAbsent = false
        private val currentApp by lazy { HostClassLookup.load("android.app.ActivityThread").getMethod("currentApplication") }
        @Volatile private var application: Application? = null
        @Volatile private var running = true
        private var preferences: SharedPreferences? = null
        private var workspaceGenerationChanged = false
        @Volatile private var profile = SoftLightGlassSettings.Profile(packageName)
        @Volatile private var followTilt = false
        @Volatile private var lastDraw = 0L
        private var tiltX = 0f
        private var tiltY = 0f
        private val tilt = SoftLightTilt(main, ::host, {
            followTilt && active() && (SystemClock.uptimeMillis()-lastDraw < 1000 ||
                synchronized(lock) { drawables.keys.any(::visibleSurface) })
        }, ::moveLight)

        private fun visibleSurface(drawable: Drawable): Boolean {
            if (!drawable.isVisible) return false
            var owner = drawable.callback
            repeat(8) {
                val callback = owner
                if (callback is View) return callback.isShown && callback.windowVisibility == View.VISIBLE
                owner = (callback as? Drawable)?.callback ?: return false
            }
            return false
        }

        private fun aim(shader: RuntimeShader) {
            val p = profile
            val gain = if (followTilt) p[Parameter.RESPONSE] else 0f
            shader.setFloatUniform("onbLampOffset", p.lampX + gain * tiltX, p.lampY + gain * tiltY)
        }

        private fun moveLight(x: Float, y: Float) {
            val bindings: List<Pair<RenderNode, NodeBinding>>
            val surfaces: List<Drawable>
            synchronized(lock) {
                tiltX = x
                tiltY = y
                if (!followTilt || !running || directional.isEmpty()) return
                directional.keys.forEach(::aim)
                bindings = nodes.mapNotNull { (node, binding) -> if (binding.program in directional) node to binding else null }
                surfaces = drawables.keys.filter { it.isVisible }
            }
            rebindAll(bindings)
            if (packageName == "com.android.launcher") runCatching { launcher.refresh(surfaces, false) }
                .onFailure { logOnce("workspace light direction", it) }
            surfaces.forEach { it.invalidateSelf() }
        }
        private val selection = SoftLightSelection {
            (profile.keepWhite || (packageName == "com.android.systemui" && profile.selected(SoftLightGlassSettings.Scene.CONTROL))) && active()
        }
        private val controlDrawLoaders = if (systemUi) GlassDrawHookLoaders() else null
        val coui = SoftLightCouiPass({ active() && profile.wholeProcess }, { profile }) { logOnce("native COUI blur and tint") }
        private val nativeBlur = SoftLightNativeBlurPass(packageName, ::active, { profile }, ::host, { logOnce(it) })
        fun installNative(loader: ClassLoader) = runCatching { nativeBlur.install(loader) }
            .onFailure { logOnce("native blur adapter unavailable", it) }
        private val shelf = if (packageName == SoftLightShelfPass.PACKAGE)
            SoftLightShelfPass(::active, { profile }, ::logOnce) else null
        fun installShelf(loader: ClassLoader, late: Boolean) = checkNotNull(shelf).install(loader, late)
        private val launcher = SoftLightLauncherPass(
            { shader -> synchronized(lock) { programs.containsKey(shader) } },
            { effect -> synchronized(lock) { effects[effect] } },
            { effect, shader -> synchronized(lock) { effects[effect] = shader } },
            { profile }, ::active, ::logOnce,
        )
        private val panels = if (packageName in setOf("com.android.systemui","com.coloros.smartsidebar",
            "com.heytap.quicksearchbox","com.oplus.aod")) SoftLightPanelPass(packageName, ::preserveControlWhite, {
                profile.keepWhite && profile.selected(SoftLightGlassSettings.Scene.VOLUME) &&
                    profile[SoftLightGlassSettings.Parameter.STRENGTH] > 0f && active()
            }, { profile.plugin != null }, ::active) { logOnce(it) } else null

        private class NodeBinding(val program: RuntimeShader, val setter: Method, val mode: Int?)

        private fun host() = application ?: (runCatching { currentApp.invoke(null) as? Application }.getOrNull())
            ?.takeIf { it.packageName == packageName && CouiDividerHooker.isSystemContext(it) }?.also { application = it }

        private fun preserveControlWhite() = profile.keepWhite && profile.selected(SoftLightGlassSettings.Scene.CONTROL) &&
            profile[Parameter.STRENGTH] > 0f && active()

        private fun active() = running && !SafeModeRuntime.blocked && SoftLightGlassSettings.enabledXposed()
        private val refresh = Runnable { if (running) refreshMaterials() }
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (!running) return@OnSharedPreferenceChangeListener
            if (key == null || key == SoftLightGlassSettings.ENABLED || key in SoftLightGlassSettings.keys || key == SafeModePolicy.MANUAL || key == SafeModePolicy.AUTOMATIC) {
                main.removeCallbacks(refresh)
                main.post(refresh)
            }
        }

        private fun logOnce(key: String, error: Throwable? = null) {
            if (!reported.add(key)) return
            if (error == null) HookLog.i(TAG, "$packageName: $key") else HookLog.w(TAG, "$packageName: $key", error)
        }

        private fun install(key: String, target: Executable, hooker: XposedInterface.Hooker) {
            ModernHookRegistry.installFast("$STATE:$key", target, hooker)
        }

        // SystemUI hook target. The application UI never invokes this hidden framework method.
        @android.annotation.SuppressLint("BlockedPrivateApi")
        fun installPanelCacheCheck() {
            if (packageName != "com.android.systemui") return
            val method = runCatching { HardwareRenderer::class.java.getDeclaredMethod("setupDiskCache", File::class.java) }
                .getOrNull() ?: return
            install("panel-disk-cache", method, XposedInterface.Hooker { chain ->
                val directory = chain.getArg(0) as? File
                if (directory?.name == "cache" && directory.parentFile?.name == packageName && active() &&
                    profile.selected(SoftLightGlassSettings.Scene.CONTROL)) runCatching {
                    val relative = "$packageName/oplus_precache_configs.json"
                    val override = File("/data/oplus/multimedia/precache", relative)
                    val config = if (override.exists()) override else File("/odm/etc/precache", relative)
                    if (config.isFile && config.length() in 1..65536) {
                        val policy = JSONObject(config.readText())
                        if (policy.optString("name") == packageName && policy.optInt("enable") == 1) {
                            android.os.Trace.beginSection("ONextBox QS pipeline cache")
                            try {
                                if (QsPipelineCache.prepare(directory, policy.optLong("maxValueSize")))
                                    logOnce("retained previous shader cache and requested a fresh Vulkan pipeline cache")
                            } finally {
                                android.os.Trace.endSection()
                            }
                        }
                    }
                }.onFailure { logOnce("panel shader cache check unavailable", it) }
                chain.proceed()
            })
        }

        fun watchKeyguardPlugins(loader: ClassLoader) {
            HotReloadLifecycle.registerReplay("$STATE:keyguard-loaders", capture = { keyguardLoaders.toTypedArray() },
                replay = { saved -> (saved as? Array<*>)?.filterIsInstance<ClassLoader>()?.forEach(::installKeyguardMaterial) })
            val plugin = ModernReflect.findClassIfExists("com.oplus.keyguard.plugin.AbstractSubPlugin", loader) ?: return
            plugin.declaredMethods.filter { method ->
                method.name == "getView" && method.parameterTypes.contentEquals(arrayOf(Integer.TYPE)) ||
                    method.parameterTypes.singleOrNull()?.name == "com.oplus.keyguard.IOplusStyleBase"
            }.forEach { method ->
                val hasStyleArgument = !method.parameterTypes[0].isPrimitive
                install("keyguard-plugin:${method.toGenericString()}", method, XposedInterface.Hooker { chain ->
                    if (hasStyleArgument) runCatching { chain.getArg(0)?.javaClass?.classLoader?.let(::installKeyguardMaterial) }
                        .onFailure { logOnce("keyguard plugin material unavailable", it) }
                    val result = chain.proceed()
                    runCatching { (result as? View)?.javaClass?.classLoader?.let(::installKeyguardMaterial) }
                        .onFailure { logOnce("keyguard view material unavailable", it) }
                    result
                })
                ModernHookRuntime.requireModule().deoptimize(method)
            }
        }

        private fun installKeyguardMaterial(loader: ClassLoader) {
            if (loader in keyguardLoaders || (frameworkMaterialAbsent && loader === View::class.java.classLoader)) return
            val build = materialBuilder(loader) ?: run {
                // The boot class path cannot acquire a newly installed plugin dex. All APK/plugin
                // loaders remain retryable when a dynamic split adds the material implementation.
                if (loader === View::class.java.classLoader) frameworkMaterialAbsent = true
                return
            }
            if (!keyguardLoaders.add(loader)) return
            activation.run {
                installFramework(loader)
                installMaterial(build, loader, lockscreen = true)
            }
        }

        private fun watchControlDraws(loader: ClassLoader) {
            val loaders = controlDrawLoaders ?: return
            loaders.observe(loader) {
                SystemUiHookActivation.installReversible("$STATE:control-selection",
                    setOf(SoftLightGlassSettings.ENABLED), enabled = ::active,
                    legacyTarget = SoftLightSelection::ownsLegacyDraw) { late ->
                    checkNotNull(HookActivationScope.current).own(selection::refresh)
                    loaders.install(late) { current, _ ->
                        runCatching { panels?.installMaterialOwners(current) }
                            .onFailure { logOnce("panel path ownership unavailable", it) }
                        runCatching { selection.installTiles(current, ::preserveControlWhite, ::logOnce) }
                            .onFailure { logOnce("tile selection metadata unavailable", it) }
                        runCatching { selection.installDeviceCards(current, ::preserveControlWhite, ::logOnce) }
                            .onFailure { logOnce("device selection metadata unavailable", it) }
                    }
                    if (late) HotReloadLifecycle.afterCommit {
                        selection.refresh()
                        SystemUiWindowViews.find(loader, SoftLightSelection::isControlView).forEach(View::invalidate)
                    }
                }
            }
        }

        fun installMaterial(build: Method, loader: ClassLoader, lockscreen: Boolean = false) {
            if (!materialOwners.add(build.declaringClass)) return
            val upgradeExistingDrawable = runCatching { installCachedShaderUpgrade(loader, lockscreen) }
                .onFailure { logOnce("cached shader adapter unavailable", it) }.getOrNull()
            watchControlDraws(loader)
            panels?.let { pass -> runCatching { pass.installSources(loader, lockscreen) }.onFailure { logOnce("surface roles", it) } }
            if (packageName == "com.android.launcher") runCatching { launcher.install(loader) }
                .onFailure { logOnce("workspace material adapter unavailable", it) }
            val id = System.identityHashCode(build.declaringClass)
            install("source:$id", build, XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                val buffer = chain.getArg(0) as StringBuilder
                if (!active() || host() == null || buffer.isEmpty()) return@Hooker result
                // Keep the host buffer compact. Unhooked consumers can render this source as-is.
                if (!buffer.startsWith(MATERIAL_REQUEST) && !buffer.startsWith(KEYGUARD_REQUEST) &&
                    !SoftLightGlassShader.isMaterial(buffer)) {
                    buffer.insert(0, if (lockscreen) KEYGUARD_REQUEST else MATERIAL_REQUEST)
                }
                result
            })
            if (lockscreen) logOnce("keyguard plugin material adapter installed")
            for (name in listOf("com.oplus.posteffect.drawable.BaseDrawable",
                "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable",
                "com.android.launcher3.uioverrides.states.blurdrawable.LayerBlurDrawable")) {
                val type = ModernReflect.findClassIfExists(name, loader) ?: continue
                val draw = runCatching { type.getDeclaredMethod("draw", Canvas::class.java) }.getOrNull() ?: continue
                val materialField = type.declaredFields.singleOrNull { it.type.name == "com.oplus.posteffect.agsl.DrawableShader" }
                    ?.apply { isAccessible = true }
                val programField = materialField?.type?.declaredFields?.singleOrNull { it.type == RuntimeShader::class.java }
                    ?.apply { isAccessible = true }
                val context = ::host
                install("drawable:$name:${System.identityHashCode(type)}", draw, XposedInterface.Hooker { chain ->
                    if (!active()) return@Hooker chain.proceed()
                    val drawable = chain.thisObject as Drawable
                    val firstDraw = synchronized(lock) { drawables.put(drawable, true) == null }
                    if (firstDraw && adoptExistingShaders && upgradeExistingDrawable != null) {
                        runCatching { upgradeExistingDrawable(drawable) }
                            .onFailure { logOnce("existing panel material refresh", it) }
                    }
                    if (followTilt && drawable.isVisible) {
                        lastDraw = SystemClock.uptimeMillis()
                        tilt.request()
                    }
                    if (materialField != null && programField != null) {
                        val tagPanel = panels != null && Looper.myLooper() == Looper.getMainLooper()
                        val tagSelection = selection.enabled()
                        if (tagPanel || tagSelection) runCatching {
                            val material = materialField.get(drawable) ?: return@runCatching
                            val shader = programField.get(material) as? RuntimeShader ?: return@runCatching
                            val customizable = synchronized(lock) { programs[shader] } ?: return@runCatching
                            refreshGlassDraw(panel = {
                                tagPanel && runCatching { panels?.tag(drawable, shader, context) == true }
                                    .onFailure { logOnce("panel material lookup", it) }.getOrDefault(false)
                            }, selection = {
                                tagSelection && customizable && selection.apply(drawable, shader)
                            }) {
                                val bound = synchronized(lock) {
                                    nodes.mapNotNull { (node, binding) -> if (binding.program === shader) node to binding else null }
                                }
                                rebindAll(bound)
                            }
                        }.onFailure { logOnce("drawable shader lookup", it) }
                    }
                    chain.proceed()
                })
            }
        }

        private fun installCachedShaderUpgrade(loader: ClassLoader, lockscreen: Boolean): ((Drawable) -> Unit)? {
            val shaderType = ModernReflect.findClassIfExists("com.oplus.posteffect.agsl.DrawableShader", loader) ?: return null
            val getters = shaderType.declaredMethods.filter { it.returnType == RuntimeShader::class.java && it.parameterCount == 0 &&
                it.name in setOf("getShaderOrNull", "getShaderDirect", "s") }
            val forceUpdate = shaderType.declaredMethods.firstOrNull { it.name in setOf("updateShaderBlendParams", "T") &&
                it.parameterTypes.contentEquals(arrayOf(java.lang.Boolean.TYPE)) && it.returnType == Void.TYPE }
            val rebuild = forceUpdate ?: shaderType.declaredMethods.firstOrNull {
                it.name == "rebuildShader" && it.parameterCount == 0 && it.returnType == Void.TYPE
            } ?: return null
            if (getters.isEmpty()) return null
            rebuild.isAccessible = true
            val shaderField = shaderType.declaredFields.singleOrNull { it.type == RuntimeShader::class.java }?.also { it.isAccessible = true } ?: return null
            val panel = systemUi && !lockscreen
            if (panel) {
                baseProgramCache?.watch(shaderType, ::logOnce)
                val wrap = XposedInterface.Hooker { chain ->
                    val previous = buildingPanel.get()
                    buildingPanel.set(profile.panelProgram)
                    try {
                        chain.proceed().also {
                            chain.thisObject?.let { owner -> synchronized(lock) { panelOwners[owner] = true } }
                        }
                    } finally {
                        if (previous == null) buildingPanel.remove() else buildingPanel.set(previous)
                    }
                }
                val entryPoints = shaderType.declaredMethods.filter {
                    it.name == "rebuildShader" && it.parameterCount == 0 && it.returnType == Void.TYPE
                } + rebuild
                for (entry in shaderType.declaredConstructors.toList() + entryPoints.distinct()) {
                    install("panel-program:${System.identityHashCode(shaderType)}:$entry", entry, wrap)
                }
            }
            val attempted = WeakHashMap<RuntimeShader, Int>()
            fun upgrade(owner: Any, result: RuntimeShader): RuntimeShader {
                val desired = profile.panelProgram
                if (!active()) return result
                if (synchronized(lock) {
                    (result in pluginPrograms && (!panel || panelModes[result] == desired)) ||
                        (!lockscreen && !adoptExistingShaders && result !in programs && result !in nativePrograms) ||
                        (!panel && !profile.needsCurrentShader && result in programs)
                }) return result
                val attempt = if (panel) desired.ordinal else -1
                synchronized(attempted) {
                    if (attempted[result] == attempt) return result
                    attempted[result] = attempt
                }
                return runCatching {
                    if (forceUpdate != null) rebuild.invoke(owner, true) else rebuild.invoke(owner)
                    val next = shaderField.get(owner) as? RuntimeShader ?: return result
                    val rebound = synchronized(lock) {
                        if (next !in pluginPrograms) return result
                        nodes.filterValues { it.program === result }.map { (node, binding) ->
                            node to NodeBinding(next, binding.setter, binding.mode)
                        }
                    }
                    if (panel) {
                        host()?.let { panels?.copyRole(result, next, it) }
                        selection.copyState(result, next)
                    }
                    rebindAll(rebound)
                    logOnce("cached native material upgraded")
                    next
                }.onFailure { logOnce("cached material refresh", it) }.getOrDefault(result)
            }
            fun installGetter(getter: Method) {
                val key = if (getter.name == "getShaderOrNull") "keyguard-existing" else "cached-material:${getter.name}"
                val id = "$key:${System.identityHashCode(shaderType)}"
                val callback = XposedInterface.Hooker { chain ->
                    val result = chain.proceed() as? RuntimeShader ?: return@Hooker null
                    if ((!hasLegacyPrograms || (!panel && !profile.needsCurrentShader)) && !lockscreen && !adoptExistingShaders)
                        return@Hooker result
                    if (panel && buildingPanel.get() != null) return@Hooker result
                    upgrade(chain.thisObject ?: return@Hooker result, result)
                }
                if (panel) ModernHookRegistry.installFastMigrating("$STATE:$id", getter, 0, callback)
                else install(id, getter, callback)
            }
            if (panel) {
                val state = "$STATE:panel-getters:${System.identityHashCode(shaderType)}"
                panelGetterStates += state
                // Steady-state rendering reads this field many times per tile. Newly built programs
                // are already registered by their constructor; only a pending upgrade needs the getter.
                SystemUiHookActivation.installReversible(state, setOf(SoftLightGlassSettings.ENABLED),
                    enabled = { active() && (hasLegacyPrograms || adoptExistingShaders) },
                    legacyTarget = { it in getters }) {
                    getters.forEach(::installGetter)
                }
            } else {
                getters.forEach(::installGetter)
            }
            if (panel) synchronized(lock) {
                cachedMaterialReaders += {
                    val owners = synchronized(lock) { panelOwners.keys.filter(shaderType::isInstance) }
                    for (owner in owners) (shaderField.get(owner) as? RuntimeShader)?.let { upgrade(owner, it) }
                }
            }
            val drawable = ModernReflect.findClassIfExists("com.oplus.posteffect.drawable.BaseDrawable", loader) ?: return null
            val material = drawable.declaredFields.singleOrNull { it.type == shaderType }?.also { it.isAccessible = true } ?: return null
            val refresh: (Drawable) -> Unit = refresh@{ surface ->
                if (!drawable.isInstance(surface)) return@refresh
                val owner = material.get(surface) ?: return@refresh
                val program = shaderField.get(owner) as? RuntimeShader ?: return@refresh
                if (upgrade(owner, program) !== program) surface.invalidateSelf()
            }
            synchronized(lock) {
                cachedMaterialReaders += { surfaces -> surfaces.forEach(refresh) }
            }
            return refresh
        }

        private fun materialMarker(source: String): String? = when {
            source.startsWith(MATERIAL_REQUEST) -> MATERIAL_REQUEST
            source.startsWith(KEYGUARD_REQUEST) -> KEYGUARD_REQUEST
            else -> null
        }

        private fun variant(source: String, marker: String): GlassShaderVariant {
            val key = SourceKey(source, if (marker == MATERIAL_REQUEST) buildingPanel.get() else null)
            return synchronized(sources) {
                sources.get(key) ?: run {
                    val original = source.substring(marker.length)
                    GlassShaderVariant(original, SoftLightGlassShader.extend(original, packageName == "com.android.launcher",
                        panels != null, marker == KEYGUARD_REQUEST, key.mode)).also { sources.put(key, it) }
                }
            }
        }

        private fun rememberNative(shader: RuntimeShader) = synchronized(lock) {
            // Keep the native effect eligible for replacement if glass is enabled in this process.
            nativePrograms[shader] = true
            hasLegacyPrograms = true
        }

        private fun validate(source: String, panelCache: QsGlassBuilderCache?) {
            validating.set(true)
            try {
                if (panelCache == null) RuntimeShader(source)
                else panelCache.forSource(source) { RuntimeShader(source) }
            } finally {
                validating.remove()
            }
        }

        fun installFramework(loader: ClassLoader) {
            val ctor = RuntimeShader::class.java.getDeclaredConstructor(String::class.java)
            install("program", ctor, XposedInterface.Hooker { chain ->
                val input = chain.getArg(0) as? String ?: return@Hooker chain.proceed()
                val marker = materialMarker(input)
                val useNative = marker != null && !active()
                val panelCache = baseProgramCache?.takeIf {
                    marker == MATERIAL_REQUEST && !useNative && buildingPanel.get() != null
                }
                val source = when {
                    marker == null -> input
                    useNative -> input.substring(marker.length)
                    else -> variant(input, marker).constructorSource({ validate(it, panelCache) }) { logOnce("unsupported material shader", it) }
                }
                val result = when {
                    source === input -> chain.proceed()
                    panelCache != null -> panelCache.forSource(source) { chain.proceed(arrayOf(source)) }
                    else -> chain.proceed(arrayOf(source))
                }
                if (useNative) (chain.thisObject as? RuntimeShader)?.let(::rememberNative)
                else if (SoftLightGlassShader.isMaterial(source) && validating.get() != true)
                    (chain.thisObject as? RuntimeShader)?.let { register(it, source) }
                result
            })
            val cache = ModernReflect.findClassIfExists("com.oplus.graphics.OplusRuntimeShader", loader)
            cache?.declaredMethods?.filter {
                it.name == "createRuntimeShader" && it.parameterTypes.firstOrNull() == String::class.java &&
                    it.returnType == RuntimeShader::class.java
            }?.forEach { method ->
                install("cached:${method.toGenericString()}", method, XposedInterface.Hooker { chain ->
                    var source = chain.getArg(0) as? String ?: return@Hooker chain.proceed()
                    val marker = materialMarker(source)
                    if (marker != null && !active()) {
                        val args = chain.args.toTypedArray()
                        args[0] = source.substring(marker.length)
                        return@Hooker chain.proceed(args).also { if (it is RuntimeShader) rememberNative(it) }
                    }
                    val result = if (marker == null) chain.proceed() else variant(source, marker).createCached({ candidate ->
                        source = candidate
                        val args = chain.args.toTypedArray()
                        args[0] = candidate
                        chain.proceed(args) as? RuntimeShader
                    }, { logOnce("unsupported cached material shader", it) })
                    if (result is RuntimeShader && SoftLightGlassShader.isMaterial(source)) register(result, source)
                    result
                })
            }
            val factory = RenderEffect::class.java.getMethod("createRuntimeShaderEffect", RuntimeShader::class.java, String::class.java)
            install("bind", factory, XposedInterface.Hooker { chain ->
                val shader = chain.getArg(0) as? RuntimeShader
                if (shader == null || chain.getArg(1) != SoftLightGlassShader.INPUT) return@Hooker chain.proceed()
                val known = synchronized(lock) { shader in programs || shader in nativePrograms }
                if (!known) return@Hooker chain.proceed()
                val result = chain.proceed()
                if (result is RenderEffect) {
                    synchronized(lock) { effects[result] = shader }
                    if (active()) logOnce("native backdrop bound")
                }
                result
            })
            RenderNode::class.java.declaredMethods.filter {
                it.name == "setBackdropRenderEffect" &&
                    (it.parameterTypes.contentEquals(arrayOf(RenderEffect::class.java)) ||
                        it.parameterTypes.contentEquals(arrayOf(RenderEffect::class.java, Integer.TYPE)))
            }.forEach { method ->
                val hasMode = method.parameterCount == 2
                install("node:${method.parameterCount}", method, XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val node = chain.thisObject as RenderNode
                    val effect = chain.getArg(0) as? RenderEffect
                    synchronized(lock) {
                        val program = effect?.let(effects::get)
                        if (program == null) nodes.remove(node)
                        else {
                            val mode = if (hasMode) chain.getArg(1) as? Int else null
                            val existing = nodes[node]
                            if (existing == null || existing.program !== program || existing.setter != method || existing.mode != mode) {
                                nodes[node] = NodeBinding(program, method, mode)
                            }
                        }
                    }
                    result
                })
            }
        }

        private fun configure(shader: RuntimeShader, enabled: Boolean, customizable: Boolean) {
            val resources = host()?.resources ?: return
            val metrics = resources.displayMetrics
            val p = profile
            val mode = synchronized(lock) { panelModes[shader] }
            shader.setFloatUniform(SoftLightGlassShader.UNIFORM, if (enabled && customizable && (mode == null || mode == p.panelProgram)) metrics.density else 0f,
                metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())
            if (!customizable) return
            val dock = packageName == "com.android.launcher" && launcher.isDock(shader)
            shader.setFloatUniform("onbScenes", if (dock) p.dockChannels else p.channels)
            shader.setFloatUniform("onbOptics", p[Parameter.STRENGTH], p[Parameter.BLUR], p[Parameter.WIDTH], p[Parameter.SHINE])
            shader.setFloatUniform("onbToneControls", p[Parameter.REFRACTION], p[Parameter.SATURATION], p[Parameter.EXPOSURE])
            shader.setFloatUniform("onbKeepWhite", if (p.keepWhite) 1f else 0f)
            synchronized(lock) {
                if (shader in stylePrograms) {
                    val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                    val supported = shader in pluginPrograms
                    if (supported) {
                        shader.setFloatUniform("onbLowPower", if (p.lowPower) 1f else 0f)
                        p.plugin?.bind(shader)
                    }
                    val style = if (!supported && p.plugin != null) 0 else p.materialStyle
                    shader.setFloatUniform(SoftLightGlassShader.STYLE_UNIFORM, style.toFloat(),
                        if (dark) 18f/255f else 250f/255f)
                    if (enabled && supported && p.plugin != null) logOnce("LiquidGlass optical material configured")
                }
                if (shader in aodPrograms) shader.setFloatUniform("onbAodScene", if (p.selected(SoftLightGlassSettings.Scene.AOD)) 1f else 0f)
                if (shader in dimmable) shader.setFloatUniform("onbDimming", p[Parameter.DIMMING])
                if (shader in directional) {
                    shader.setFloatUniform("onbTint", p[Parameter.WARMTH], p[Parameter.CONTRAST])
                    aim(shader)
                }
            }
        }

        private fun register(shader: RuntimeShader, source: String) {
            val enabled: Boolean
            val layout: SoftLightGlassShader.Layout
            synchronized(lock) {
                if (programs.containsKey(shader)) return
                enabled = active()
                layout = layouts.getOrPut(source) { SoftLightGlassShader.Layout(source) }
                layout.panelMode?.let {
                    panelModes[shader] = it
                    if (enabled) logOnce("panel shader: ${it.name}")
                }
                if (layout.style) stylePrograms[shader] = true
                if (layout.plugin) pluginPrograms[shader] = true else hasLegacyPrograms = true
                if (layout.dimmable) dimmable[shader] = true
                if (layout.directional) directional[shader] = true
                if (layout.aod) aodPrograms[shader] = true
                configure(shader, enabled, layout.customizable)
                if (layout.customizable) selection.initialize(shader)
                programs[shader] = layout.customizable
            }
            val panelPass = panels
            if (panelPass != null && layout.panelSurface) {
                runCatching { host()?.let { panelPass.created(shader, it,
                    lockscreenPlugin = layout.lockscreen, supportsAod = layout.aod) } }.onFailure { logOnce("panel material setup", it) }
            }
            if (enabled) logOnce("native material shader configured")
        }

        fun adoptVisibleMaterials(loader: ClassLoader) {
            if (!active()) return
            val workspace = packageName == "com.android.launcher"
            val surfaces = mutableListOf<Drawable>()
            val loaders = linkedSetOf<ClassLoader>()
            SystemUiWindowViews.find(loader) { view ->
                val background = view.background
                val name = background?.javaClass?.name
                if (workspace && background != null &&
                    (name == "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable" ||
                        name == "com.android.launcher3.uioverrides.states.blurdrawable.LayerBlurDrawable")) surfaces += background
                if (systemUi && view.javaClass.name.contains("keyguard", ignoreCase = true)) {
                    view.javaClass.classLoader?.takeIf { it !== loader }?.let(loaders::add)
                }
                name?.startsWith("com.oplus.posteffect.") == true ||
                    name?.startsWith("com.android.launcher3.uioverrides.states.blurdrawable.") == true ||
                    (systemUi && SoftLightSelection.isControlView(view))
            }.forEach(View::invalidate)
            loaders.forEach { plugin ->
                runCatching { installKeyguardMaterial(plugin) }.onFailure { logOnce("existing keyguard material unavailable", it) }
            }
            if (surfaces.isNotEmpty()) {
                runCatching { launcher.refresh(surfaces, newGeneration = true) }
                    .onFailure { logOnce("existing workspace material unavailable", it) }
            }
        }

        private fun refreshMaterials(rebindWorkspace: Boolean = true) {
            val enabled = active()
            val previousMode = profile.panelProgram
            profile = SoftLightGlassSettings.Profile(packageName)
            shelf?.let { it.refresh(); return }
            followTilt = enabled && profile.gyro && profile.anyScene &&
                profile[Parameter.RESPONSE] > 0f && profile[Parameter.SHINE] > 0f &&
                profile[Parameter.WIDTH] > 0f && profile[Parameter.STRENGTH] > 0f
            if (!followTilt) tilt.stop()
            if (systemUi && previousMode != profile.panelProgram) hasLegacyPrograms = true
            if (enabled && (hasLegacyPrograms || adoptExistingShaders) && (systemUi || profile.needsCurrentShader)) {
                val (readers, surfaces) = synchronized(lock) { cachedMaterialReaders.toList() to drawables.keys.toList() }
                readers.forEach { reader -> runCatching { reader(surfaces) }.onFailure { logOnce("cached drawable refresh", it) } }
                hasLegacyPrograms = synchronized(lock) {
                    nativePrograms.isNotEmpty() || programs.keys.any { it !in pluginPrograms } ||
                        panelModes.values.any { it != profile.panelProgram }
                }
            }
            val shaders: List<Pair<RuntimeShader, Boolean>>
            val bound: List<Pair<RenderNode, NodeBinding>>
            val surfaces: List<Drawable>
            synchronized(lock) {
                shaders = programs.map { it.key to it.value }
                bound = nodes.mapNotNull { (node, binding) -> if (binding.program in programs) node to binding else null }
                surfaces = drawables.keys.toList()
            }
            shaders.forEach { (shader, customizable) -> runCatching { configure(shader, enabled, customizable) }.onFailure { e -> logOnce("material uniform refresh", e) } }
            // RenderEffect snapshots uniforms. Rebind the native program through its original mode.
            rebindAll(bound)
            if (rebindWorkspace && packageName == "com.android.launcher") {
                runCatching { launcher.refresh(surfaces, workspaceGenerationChanged) }
                    .onFailure { logOnce("workspace material refresh", it) }
                workspaceGenerationChanged = false
            }
            surfaces.forEach { it.invalidateSelf() }
            selection.refresh()
            coui.refresh()
            nativeBlur.refresh()
        }

        private fun rebindAll(bindings: List<Pair<RenderNode, NodeBinding>>) = rebindGlassEffects(
            bindings, { it.second.program },
            { shader -> RenderEffect.createRuntimeShaderEffect(shader, SoftLightGlassShader.INPUT) },
            { (node, binding), effect ->
                if (binding.mode == null) binding.setter.invoke(node, effect)
                else binding.setter.invoke(node, effect, binding.mode)
            }, { logOnce("native backdrop refresh", it) },
        )

        fun capture(): Any = synchronized(lock) {
            arrayOf(programs.keys.toTypedArray(), effects.map { arrayOf(it.key, it.value) }.toTypedArray(),
                nodes.map { (node, b) -> arrayOf(node, b.program, b.setter, b.mode) }.toTypedArray(), drawables.keys.toTypedArray(),
                panels?.capture(), coui.capture(), programs.filterValues { it }.keys.toTypedArray(),
                directional.keys.toTypedArray(), dimmable.keys.toTypedArray(), aodPrograms.keys.toTypedArray(), stylePrograms.keys.toTypedArray(),
                arrayOf(LiquidGlassShader.DECLARATION, pluginPrograms.keys.toTypedArray()),
                panelModes.map { (shader, mode) -> arrayOf(shader, mode.ordinal) }.toTypedArray(), panelOwners.keys.toTypedArray(),
                nativePrograms.keys.toTypedArray(), adoptExistingShaders)
        }

        fun detach() {
            running = false
            preferences?.unregisterOnSharedPreferenceChangeListener(listener)
            preferences = null
            main.removeCallbacks(refresh)
            // Only a staged replacement has a successor to restore the launcher's snapshots.
            if (shelf != null) shelf.detach() else refreshMaterials(rebindWorkspace = !HotReloadLifecycle.isRetiring)
            sources.evictAll()
        }

        fun restore(saved: Any?) {
            running = true
            val parts = saved as? Array<*>
            if (parts != null && parts.size >= 4) synchronized(lock) {
                val customizable = (parts.getOrNull(6) as? Array<*>)?.toSet().orEmpty()
                (parts.getOrNull(7) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { directional[it] = true }
                (parts.getOrNull(8) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { dimmable[it] = true }
                (parts.getOrNull(9) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { aodPrograms[it] = true }
                (parts.getOrNull(10) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { stylePrograms[it] = true }
                val savedLens = parts.getOrNull(11) as? Array<*>
                if (savedLens?.getOrNull(0) == LiquidGlassShader.DECLARATION) {
                    (savedLens.getOrNull(1) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { pluginPrograms[it] = true }
                }
                (parts[0] as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { programs[it] = it in customizable }
                (parts.getOrNull(12) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach {
                    panelModes[it[0] as RuntimeShader] = PanelProgram.entries[it[1] as Int]
                }
                (parts.getOrNull(13) as? Array<*>)?.filterNotNull()?.forEach { panelOwners[it] = true }
                (parts.getOrNull(14) as? Array<*>)?.filterIsInstance<RuntimeShader>()?.forEach { nativePrograms[it] = true }
                hasLegacyPrograms = nativePrograms.isNotEmpty() || programs.keys.any { it !in pluginPrograms } ||
                    (systemUi && (parts.size <= 12 || panelModes.values.any { it != profile.panelProgram }))
                (parts[1] as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { effects[it[0] as RenderEffect] = it[1] as RuntimeShader }
                (parts[2] as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach {
                    nodes[it[0] as RenderNode] = NodeBinding(it[1] as RuntimeShader, it[2] as Method, it[3] as? Int)
                }
                (parts[3] as? Array<*>)?.filterIsInstance<Drawable>()?.forEach { drawables[it] = true }
                panels?.restore(parts.getOrNull(4))
                coui.restore(parts.getOrNull(5))
                workspaceGenerationChanged = true
            }
            if (preferences == null) ModernHookRuntime.remotePreferences("lsp_features")?.let {
                it.registerOnSharedPreferenceChangeListener(listener)
                preferences = it
            }
            main.removeCallbacks(refresh)
            main.post(refresh)
        }
    }
}

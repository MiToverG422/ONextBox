package com.mi.onextbox.lsp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.view.inputmethod.EditorInfo
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.AdaptationHookGate
import com.mi.onextbox.lsp.compat.HookConfigSnapshot
import java.lang.reflect.Field
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.WeakHashMap
import kotlin.math.min

internal object KeyboardAppearanceHooker {
    private const val TAG = "KeyboardAppearance"
    private val frames = ThreadLocal<Frame?>()
    private val edgeCorners = ThreadLocal<Iterator<Float>?>()
    private val drawables = IdentityHashMap<Drawable, MutableMap<String, Drawable>>()
    private val paletteIds = ConcurrentHashMap<String, Int>()
    private val renderedViews = WeakHashMap<View, Any?>()
    private val layers = KeyboardStyleLayers()
    private val renderers = WeakHashMap<TransitionDrawable, StyledDrawable>()
    private val blurOwners = WeakHashMap<Any, Boolean>()
    private val hits = ConcurrentHashMap.newKeySet<String>()
    private val toolbarControls = arrayOf("toolbar_bg_alpha", "toolbar_outline", "toolbar_no_shadow")
    private val keyControls = arrayOf("monet", "key_corner", "key_alpha", "key_no_outline", "key_no_shadow")
    private val edgeControls = arrayOf("monet", "key_corner", "key_no_outline", "key_no_shadow")
    private val textControls = arrayOf("key_font_scale", "hide_t9_marks", "hide_qwerty_marks", "center_marks")
    private val blurControls = arrayOf("blur_radius", "blur_corner")
    private val toolbarDrawControls = toolbarControls + arrayOf("toolbar_icon_alpha", "monet")
    private val functionKeys = setOf("BACK", "SHIFT", "SPACE", "SYMBOL", "LEFTSYMBOL", "CLEAR")
    private data class Frame(val marks: Set<String>, val left: Float, val right: Float, val type: String)
    private val application by lazy { HostClassLookup.load("android.app.ActivityThread").getDeclaredMethod("currentApplication") }
    @Volatile private var appContext: Context? = null
    private fun context() = appContext ?: (application.invoke(null) as? Context)?.also { appContext = it }
    private fun hit(name: String) { if (hits.add(name)) HookLog.i(TAG, "Applied $name") }
    private fun enabled(key: String) = KeyboardPictorialSettings.active("keyboard_$key")
    private fun number(key: String) = KeyboardPictorialSettings.number("keyboard_$key")
    private fun styled(original: Drawable, name: String, icon: Boolean): Drawable = synchronized(drawables) {
        if (drawables.size > 256) drawables.clear()
        drawables.getOrPut(original) { mutableMapOf() }.getOrPut("$name:$icon") { layers.wrap(original, name, icon) }
    }

    fun hook(loader: ClassLoader, apkPath: String) {
        fun install(key: String, controls: Array<String>, block: (Boolean) -> Unit) {
            val keys = controls.mapTo(mutableSetOf()) { "keyboard_$it" }
            SystemUiHookActivation.installReversible("$TAG:activation:$key", keys,
                enabled = { controls.any(::enabled) },
                legacyTarget = { it.declaringClass == TransitionDrawable::class.java && it.name == "draw" },
            ) { late ->
                ApkDexSession.withSession(apkPath) { block(late) }
            }
        }
        install("layers", toolbarDrawControls + keyControls) {
            checkNotNull(HookActivationScope.current).own {
                synchronized(drawables) { drawables.clear() }
                synchronized(renderers) { renderers.clear() }
            }
            // The first layer is also the native fallback while the hook gate is handing over.
            val drawLayer = TransitionDrawable::class.java.getDeclaredMethod("draw", Canvas::class.java)
            ModernHookRegistry.installFast("$TAG:style-layer", drawLayer) { chain ->
                val wrapper = chain.thisObject as TransitionDrawable
                if (!layers.owns(wrapper)) return@installFast chain.proceed()
                val renderer = synchronized(renderers) {
                    renderers[wrapper] ?: layers.style(wrapper)?.let { key ->
                        StyledDrawable(wrapper.getDrawable(0), key.substring(1), key.startsWith('i')).also { renderers[wrapper] = it }
                    }
                } ?: return@installFast chain.proceed()
                renderer.bounds = wrapper.bounds
                renderer.state = wrapper.state
                renderer.alpha = wrapper.getDrawable(1).alpha
                renderer.colorFilter = wrapper.getDrawable(0).colorFilter
                renderer.draw(chain.getArg(0) as Canvas)
                null
            }
        }
        install("theme", arrayOf("monet", "blur_opacity")) {
            // Theme consumers can inline the extension facade, so use its backing theme engine.
            val themes = listOf("com.oplus.keyboard.base.theme.a", "com.oplus.keyboard.base.theme.work.e",
                "com.oplus.keyboard.base.theme.work.pack.d", "com.oplus.keyboard.base.theme.work.marker.b").mapNotNull { runCatching { loader.loadClass(it) }.getOrNull() }
            themes.forEach { theme ->
            theme.declaredMethods.filter { it.returnType in setOf(Integer::class.java, Int::class.javaPrimitiveType) && String::class.java in it.parameterTypes }.forEach { method ->
                ModernHookRegistry.installFast("$TAG:color:$method", method) { chain ->
                    val original = chain.proceed()
                    val name = chain.args.firstOrNull { it is String } as? String
                    if (name == null) original else runCatching {
                        val monet = if (enabled("monet")) KeyboardAppearanceRules.monetRole(name)?.let(::systemColor) else null
                        var color = monet ?: (original as? Int) ?: return@runCatching original
                        if (name == "bgKeyboardBlur" && enabled("blur_opacity") && !enabled("monet"))
                            color = (color and 0xffffff) or ((number("blur_opacity") * 255 / 100) shl 24)
                        if (color != original) hit("theme:$name")
                        color
                    }.getOrDefault(original)
                }
            }
            theme.declaredMethods.filter { it.returnType == ColorStateList::class.java && String::class.java in it.parameterTypes }.forEach { method ->
                ModernHookRegistry.installFast("$TAG:color-list:$method", method) { chain ->
                    val original = chain.proceed() as? ColorStateList ?: return@installFast null
                    if (!enabled("monet")) return@installFast original
                    runCatching {
                        val name = chain.args.first { it is String } as String
                        val target = KeyboardAppearanceRules.monetRole(name)?.let(::systemColor) ?: return@runCatching original
                        hit("color-list:$name")
                        KeyboardMonetColors.recolor(original, target)
                    }.onFailure { if (hits.add("color-list-failure")) HookLog.w(TAG, "State color correction failed", it) }.getOrDefault(original)
                }
            }
            theme.declaredMethods.filter { Drawable::class.java.isAssignableFrom(it.returnType) && String::class.java in it.parameterTypes }.forEach { method ->
                ModernHookRegistry.installFast("$TAG:drawable:$method", method) { chain ->
                    val original = chain.proceed() as? Drawable ?: return@installFast null
                    val name = chain.args.first { it is String } as String
                    when {
                        layers.owns(original) -> original
                        enabled("monet") && (name.startsWith("bg") || name.startsWith("icon")) -> styled(original, name,
                            name.startsWith("icon") && !name.startsWith("iconHeaderToolItem"))
                        else -> original
                    }
                }
            }
            }
            val cacheKey = "$TAG:theme-consumers-v2"
            val cached = DexTargetCache.restoredState(cacheKey) as? Array<*>
            val consumers = cached?.filterIsInstance<java.lang.reflect.Executable>() ?: ApkDexSession.withSession(apkPath) { open ->
                val dex = open()
                val roots = (themes.map { it.name } + "com.oplus.keyboard.base.theme.work.a" + "com.oplus.keyboard.base.theme.work.b").flatMap { themeName ->
                    dex.findMethod { matcher { declaredClass = themeName } }
                }.filter { "java.lang.String" in it.paramTypeNames && it.returnTypeName in setOf("java.lang.Integer", "int", "android.graphics.drawable.Drawable", "android.content.res.ColorStateList") }
                val direct = roots.flatMap { it.callers }.distinctBy { it.descriptor }
                direct.distinctBy { it.descriptor }
                    .filter { it.className.startsWith("com.oplus.keyboard.") && !it.isStaticInitializer }
                    .mapNotNull { method -> runCatching {
                        if (method.isConstructor) method.getConstructorInstance(loader) else method.getMethodInstance(loader)
                    }.getOrNull() }
            }
            consumers.forEach { runCatching { com.mi.onextbox.lsp.compat.ModernHookRuntime.requireModule().deoptimize(it) } }
            HotReloadLifecycle.register(cacheKey, capture = { consumers.toTypedArray() })
            HookLog.i(TAG, "Theme render paths prepared: ${themes.size} theme backends, ${consumers.size} consumers")
        }
        install("blur", blurControls) { late ->
            val blur = loader.loadClass("com.oplus.keyboard.input.view.blur.b")
            val view = blur.getDeclaredField("a").apply { isAccessible = true }
            val manager = blur.getDeclaredField("b").apply { isAccessible = true }
            val apply = blur.getDeclaredMethod("b").apply { isAccessible = true }
            fun refreshBlur() {
                synchronized(blurOwners) { blurOwners.keys.toList() }.forEach { owner ->
                    runCatching { apply.invoke(owner) }
                }
            }
            checkNotNull(HookActivationScope.current).own {
                if (!HotReloadLifecycle.isRetiring) refreshBlur()
            }
            blur.declaredMethods.filter { it.name == "b" && it.parameterCount == 0 || it.name == "a" && it.parameterTypes.contentEquals(arrayOf(View::class.java)) }.forEach { method ->
            ModernHookRegistry.installFast("$TAG:blur:$method", method) { chain ->
                val result = chain.proceed()
                runCatching {
                    synchronized(blurOwners) { blurOwners[chain.thisObject!!] = true }
                    val target = manager.get(chain.thisObject) ?: return@runCatching
                    val owner = view.get(chain.thisObject) as? View ?: return@runCatching
                    if (enabled("blur_radius")) {
                        target.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType).invoke(target, number("blur_radius"))
                        hit("blur-radius:${number("blur_radius")}")
                    }
                    if (enabled("blur_corner")) {
                        val radius = min(owner.width, owner.height) * number("blur_corner") / 200f
                        target.javaClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
                            Float::class.javaPrimitiveType, Float::class.javaPrimitiveType).invoke(target, radius, radius, radius, radius)
                        hit("blur-corner:${number("blur_corner")}")
                    }
                }.onFailure { HookLog.d(TAG, "Material update skipped: ${it.javaClass.simpleName}") }
                result
            }
            }
            if (late) HotReloadLifecycle.afterCommit {
                // Discover existing IME-owned blur controllers only once when enabled.
                SystemUiWindowViews.find(loader) { it.javaClass.name.startsWith("com.oplus.keyboard.") }
                    .forEach { target ->
                        target.javaClass.declaredFields.filter { it.type == blur }.forEach { field ->
                            val owner = runCatching { field.apply { isAccessible = true }.get(target) }.getOrNull()
                            if (owner != null) synchronized(blurOwners) { blurOwners[owner] = true }
                        }
                    }
                refreshBlur()
            }
        }
        install("toolbar", toolbarDrawControls) { late ->
            val item = loader.loadClass("com.oplus.keyboard.input.view.head.ToolItemView")
            val icon = item.getDeclaredField("a").apply { isAccessible = true }
            val background = item.getDeclaredField("c").apply { isAccessible = true }
            val interactiveBackground = item.getDeclaredField("l").apply { isAccessible = true }
            val persistentBackground = item.getDeclaredField("m").apply { isAccessible = true }
            val backgroundSize = item.getDeclaredField("d").apply { isAccessible = true }
            fun refreshToolbar() {
                SystemUiWindowViews.find(loader, item::isInstance).forEach(View::invalidate)
            }
            if (late) HotReloadLifecycle.afterCommit(::refreshToolbar)
            checkNotNull(HookActivationScope.current).own {
                if (!HotReloadLifecycle.isRetiring) refreshToolbar()
            }
            val monetBackground = StyledDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT), "bgHeaderItem", false)
            ModernHookRegistry.installFast("$TAG:toolbar", item.getDeclaredMethod("onDraw", Canvas::class.java)) { chain ->
                val owner = chain.thisObject as View
                val oldIcon = icon.get(chain.thisObject) as? Drawable
                val oldBackground = background.get(chain.thisObject) as? StateListDrawable
                val oldInteractive = interactiveBackground.getBoolean(owner)
                val oldPersistent = persistentBackground.getBoolean(owner)
                try {
                    if (oldIcon != null && !layers.owns(oldIcon) && (enabled("toolbar_icon_alpha") || enabled("monet")))
                        icon.set(chain.thisObject, styled(oldIcon, "iconHeaderItem", true))
                    if (enabled("monet")) {
                        val width = owner.width - owner.paddingLeft - owner.paddingRight
                        val height = owner.height - owner.paddingTop - owner.paddingBottom
                        val requested = backgroundSize.getInt(owner)
                        val size = if (requested > 0) requested else min(width, height)
                        val x = owner.paddingLeft + (width - size) / 2
                        val y = owner.paddingTop + (height - size) / 2
                        if (size > 0) {
                            monetBackground.setBounds(x, y, x + size, y + size)
                            monetBackground.state = owner.drawableState
                            monetBackground.draw(chain.args[0] as Canvas)
                        }
                        interactiveBackground.setBoolean(owner, false)
                        persistentBackground.setBoolean(owner, false)
                        hit("consistent-monet-toolbar")
                    } else if (oldBackground != null && toolbarControls.any(::enabled)) {
                        val state = StateListDrawable()
                        state.addState(intArrayOf(), styled(oldBackground, "bgHeaderItem", false))
                        background.set(chain.thisObject, state)
                    }
                    chain.proceed()
                } finally {
                    icon.set(chain.thisObject, oldIcon)
                    // Let the native first draw initialize its background when it was absent.
                    if (oldBackground != null) background.set(chain.thisObject, oldBackground)
                    interactiveBackground.setBoolean(owner, oldInteractive)
                    persistentBackground.setBoolean(owner, oldPersistent)
                }
            }
        }
        install("keys", keyControls + textControls) {
            val background = KeyboardRenderTargets.background(loader, apkPath)
            val renderer = background.declaringClass
            val keyType = background.parameterTypes[0]
            val draws = KeyboardAppearanceRules.drawEntries(renderer, Canvas::class.java, keyType)
            fun field(name: String): Field = keyType.getDeclaredField(name).apply { isAccessible = true }
            val labelMaps by lazy { KeyboardRenderTargets.labelMaps(loader, apkPath, renderer) }
            val mark by lazy { field("t") }; val left by lazy { field("b") }; val right by lazy { field("c") }
            val code by lazy { field("a") }
            val top by lazy { field("d") }; val bottom by lazy { field("e") }; val eligible by lazy { field("E") }
            val codes = loader.loadClass("com.oplus.keyboard.base.enums.KeyCode").let { type ->
                val value = type.getDeclaredMethod("getValue")
                type.enumConstants.orEmpty().associate { value.invoke(it) as Int to (it as Enum<*>).name }
            }
            val keyboardType by lazy { renderer.declaredFields.single { it.type.name == "com.oplus.keyboard.base.enums.KeyboardType" }.apply { isAccessible = true } }
            install("material-key-geometry", edgeControls) {
                check(listOf(left, right, top, bottom, code).all { it.type == Int::class.javaPrimitiveType })
                check(eligible.type == Boolean::class.javaPrimitiveType)
                val effects = KeyboardRenderTargets.effects(loader, apkPath, renderer)
                val edges = effects.single(KeyboardRenderTargets::isEdge)
                val effectField = edges.declaringClass.declaredFields.single {
                    java.lang.reflect.Modifier.isStatic(it.modifiers) && Drawable::class.java.isAssignableFrom(it.type) &&
                        it.type.methods.any { method -> method.name == "setEdgeEnable" }
                }.apply { isAccessible = true }
                val effectClass = effectField.type
                val setCorner = effectClass.getMethod("setCornerRadius", Float::class.javaPrimitiveType)
                val setEdge = effectClass.getMethod("setEdgeEnable", Boolean::class.javaPrimitiveType)
                val setShadow = effectClass.getMethod("setShadowEnable", Boolean::class.javaPrimitiveType)
                fun nativeRadius() = 8f * (context()?.resources?.displayMetrics?.density ?: 1f)
                ModernHookRegistry.installFast("$TAG:material-edges", edges) { chain ->
                    if (edgeControls.none(::enabled)) return@installFast chain.proceed()
                    val nativeRadius = nativeRadius()
                    val radii = (chain.args[1] as List<*>).filterNotNull().mapNotNull { key ->
                        val width = right.getInt(key) - left.getInt(key)
                        val height = bottom.getInt(key) - top.getInt(key)
                        if (!eligible.getBoolean(key) || width <= 0 || height <= 0) null else {
                            val ratio = KeyboardAppearanceRules.keyCornerRatio(codes[code.getInt(key)].orEmpty().contains("ENTER"), enabled("monet"),
                                if (enabled("key_corner")) number("key_corner") else null)
                            if (!enabled("monet") && !enabled("key_corner")) nativeRadius else min(width, height) * ratio / 2f
                        }
                    }
                    val previous = edgeCorners.get()
                    edgeCorners.set(radii.iterator())
                    try { chain.proceed() } finally { edgeCorners.set(previous) }
                }
                ModernHookRegistry.installFast("$TAG:material-edge-shape", effectClass.getDeclaredMethod("draw", Canvas::class.java)) { chain ->
                    val iterator = edgeCorners.get()
                    if (iterator == null || !iterator.hasNext()) return@installFast chain.proceed()
                    val effect = effectField.get(null) as Drawable
                    if (chain.thisObject !== effect) return@installFast chain.proceed()
                    val nativeRadius = nativeRadius()
                    val radius = iterator.next()
                    synchronized(effect) {
                        try {
                            setCorner.invoke(effect, radius)
                            setEdge.invoke(effect, !enabled("key_no_outline"))
                            setShadow.invoke(effect, !enabled("key_no_shadow"))
                            hit("material-key-outline")
                            chain.proceed()
                        } finally {
                            // This dedicated native key effect is initialized with 8dp corners and both effects enabled.
                            setCorner.invoke(effect, nativeRadius)
                            setEdge.invoke(effect, true)
                            setShadow.invoke(effect, true)
                        }
                    }
                }
                val ambient = effects.single { !KeyboardRenderTargets.isEdge(it) }
                ModernHookRegistry.installFast("$TAG:key-ambient-shadow", ambient) { chain ->
                    if (enabled("key_no_shadow") || enabled("monet")) null else chain.proceed()
                }
            }
            install("key-text", textControls) {
                check(mark.type == String::class.java && left.type == Int::class.javaPrimitiveType && right.type == Int::class.javaPrimitiveType)
                keyboardType
                labelMaps
                draws.forEach { draw -> ModernHookRegistry.installFast("$TAG:key-draw:$draw", draw) { chain ->
                    if (textControls.none(::enabled)) return@installFast chain.proceed()
                    val old = frames.get()
                    val key = chain.args[1]
                    val rawMark = mark.get(key)?.toString().orEmpty()
                    val marks = (listOf(rawMark) + labelMaps.mapNotNull { it[rawMark] as? String }).filter { it.isNotEmpty() }.toSet()
                    frames.set(Frame(marks, left.getInt(key).toFloat(), right.getInt(key).toFloat(), keyboardType.get(chain.thisObject)?.toString().orEmpty()))
                    try { chain.proceed() } finally { frames.set(old) }
                } }
                val text = Canvas::class.java.getDeclaredMethod("drawText", String::class.java, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Paint::class.java)
                ModernHookRegistry.installFast("$TAG:key-text", text) { chain ->
                    val frame = frames.get() ?: return@installFast chain.proceed()
                    val word = chain.args[0] as String
                    val secondary = word in frame.marks
                    if (secondary && KeyboardAppearanceRules.hideMark(frame.type, enabled("hide_t9_marks"), enabled("hide_qwerty_marks"))) {
                        hit("hide-secondary:${frame.type}"); return@installFast null
                    }
                    val paint = chain.args[3] as Paint
                    val size = paint.textSize
                    try {
                        if (enabled("key_font_scale")) {
                            val scale = number("key_font_scale")
                            paint.textSize = size * scale / 100f
                            hit("key-font-scale:$scale")
                        }
                        if (secondary && enabled("center_marks")) {
                            val args = chain.args.toTypedArray()
                            args[1] = (frame.left + frame.right - paint.measureText(word)) / 2f
                            hit("center-secondary")
                            chain.proceed(args)
                        } else chain.proceed()
                    } finally { paint.textSize = size }
                }
            }
            install("key-background", keyControls) {
                check(code.type == Int::class.javaPrimitiveType)
                ModernHookRegistry.installFast("$TAG:key-background", background) { chain ->
                    val original = chain.proceed() as? Drawable ?: return@installFast null
                    if (keyControls.none(::enabled)) original
                    else {
                        val name = codes[code.getInt(chain.args[0])].orEmpty()
                        val kind = when {
                            name.contains("ENTER") -> "keyEnter"
                            name in functionKeys -> "keyFunction"
                            else -> "key"
                        }
                        hit("key-background")
                        styled(original, kind + if (chain.args[1] == true) "Pressed" else "", false)
                    }
                }
            }
            install("key-refresh", keyControls + textControls) { late ->
                val refresh = renderer.getDeclaredMethod("setDrawRefresh", Boolean::class.javaPrimitiveType).apply { isAccessible = true }
                fun refreshKeys() {
                    SystemUiWindowViews.find(loader, renderer::isInstance).forEach { view ->
                        runCatching { refresh.invoke(view, true) }
                        view.invalidate()
                    }
                }
                if (late) HotReloadLifecycle.afterCommit(::refreshKeys)
                checkNotNull(HookActivationScope.current).own {
                    synchronized(renderedViews) { renderedViews.clear() }
                    if (!HotReloadLifecycle.isRetiring) refreshKeys()
                }
                ModernHookRegistry.installFast("$TAG:cached-keys", renderer.getDeclaredMethod("onDraw", Canvas::class.java)) { chain ->
                    val owner = chain.thisObject as View
                    val token = HookConfigSnapshot.identity
                    synchronized(renderedViews) {
                        if (renderedViews.put(owner, token) !== token) refresh.invoke(owner, true)
                    }
                    chain.proceed()
                }
            }
            renderer.declaredMethods.filter {
                Canvas::class.java in it.parameterTypes
            }.forEach { runCatching { com.mi.onextbox.lsp.compat.ModernHookRuntime.requireModule().deoptimize(it) } }
            HookLog.i(TAG, "Key appearance installed: ${draws.size} native draw entries")
        }
        install("input-refresh", keyControls + textControls + blurControls) {
            val service = loader.loadClass("com.oplus.keyboard.service.ImeService")
            val start = runCatching { service.getDeclaredMethod("onStartInputView", EditorInfo::class.java, Boolean::class.javaPrimitiveType) }
                .getOrElse { android.inputmethodservice.InputMethodService::class.java.getDeclaredMethod("onStartInputView", EditorInfo::class.java, Boolean::class.javaPrimitiveType) }
            ModernHookRegistry.installFast("$TAG:input-refresh", start) { chain ->
                val result = chain.proceed()
                synchronized(renderedViews) { renderedViews.keys.toList() }.forEach { it.invalidate() }
                synchronized(blurOwners) { blurOwners.keys.toList() }.forEach { owner ->
                    runCatching { owner.javaClass.getDeclaredMethod("b").invoke(owner) }
                }
                result
            }
        }
        HotReloadLifecycle.register("$TAG:frame",
            capture = { arrayOf(layers.capture(), synchronized(renderedViews) { renderedViews.keys.toTypedArray() },
                synchronized(blurOwners) { blurOwners.keys.toTypedArray() }) },
            detach = {
                frames.remove()
                edgeCorners.remove()
                synchronized(drawables) { drawables.clear() }
                synchronized(renderers) { renderers.clear() }
                synchronized(renderedViews) { renderedViews.clear() }
                synchronized(blurOwners) { blurOwners.clear() }
            },
            restore = { saved ->
                if (saved is Array<*>) {
                    (saved.getOrNull(0) as? Array<*>)?.let(layers::restore)
                    (saved.getOrNull(1) as? Array<*>)?.filterIsInstance<View>()?.forEach { it.invalidate() }
                    synchronized(blurOwners) {
                        (saved.getOrNull(2) as? Array<*>)?.filterNotNull()?.forEach { blurOwners[it] = true }
                    }
                }
            })
    }

    private fun systemColor(role: String): Int? = runCatching {
        val res = context()?.resources ?: return@runCatching null
        val night = res.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val name = "system_${role}_${if (night) "dark" else "light"}"
        val id = paletteIds.getOrPut(name) { res.getIdentifier(name, "color", "android") }
        if (id == 0) null else res.getColor(id, null)
    }.getOrNull()

    private class StyledDrawable(private val original: Drawable, private val name: String, private val icon: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var extraAlpha = 255
        private var filter: ColorFilter? = null
        private val sampled by lazy {
            runCatching {
                val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
                val previous = Rect(original.bounds)
                try { original.setBounds(0, 0, 24, 24); original.draw(Canvas(bitmap)); bitmap.getPixel(12, 12) }
                finally { original.bounds = previous; bitmap.recycle() }
            }.getOrDefault(Color.TRANSPARENT)
        }
        override fun draw(canvas: Canvas) {
            val monet = enabled("monet")
            if (monet || icon && enabled("toolbar_icon_alpha") || name.startsWith("bgHeader") && toolbarControls.any(::enabled)) hit("drawable:$name")
            val key = name.startsWith("key")
            val toolbar = name == "bgHeaderItem"
            val themedSurface = !icon && !key && !toolbar
            val active = monet || when {
                icon -> enabled("toolbar_icon_alpha")
                key -> keyControls.any(::enabled)
                toolbar -> toolbarControls.any(::enabled)
                else -> false
            }
            if (!AdaptationHookGate.isBoundProfileActive() || HotReloadLifecycle.isRetiring || !active) {
                val previous = Rect(original.bounds)
                try { original.bounds = bounds; original.draw(canvas) } finally { original.bounds = previous }
                return
            }
            val percent = when {
                icon && name == "iconHeaderItem" && enabled("toolbar_icon_alpha") -> number("toolbar_icon_alpha")
                toolbar && enabled("toolbar_bg_alpha") -> number("toolbar_bg_alpha")
                key && enabled("key_alpha") -> number("key_alpha")
                else -> 100
            }
            val flat = !icon && (monet && (!themedSurface || KeyboardAppearanceRules.rectangularKeyboardBackground(name)) || key && (enabled("key_corner") || enabled("key_no_outline") || enabled("key_no_shadow")) || toolbar && enabled("toolbar_no_shadow"))
            // The native layer already forwards host alpha to the original when drawing it.
            val alpha = percent * (if (flat) extraAlpha else 255) / 100
            val saved = if (alpha == 255) canvas.save() else canvas.saveLayerAlpha(
                bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), alpha)
            try {
                if (flat) {
                    val selected = state.any { it == android.R.attr.state_pressed || it == android.R.attr.state_selected || it == android.R.attr.state_checked }
                    val role = when {
                        name.contains("Enter") || name.contains("Pressed") || toolbar && selected -> "primary_container"
                        name.contains("Function") -> "secondary_container"
                        toolbar -> "secondary_container"
                        key -> "surface_container_highest"
                        else -> "surface_container_low"
                    }
                    paint.color = if (monet) systemColor(role) ?: sampled else sampled
                    paint.colorFilter = filter
                    val ratio = if (themedSurface) 0f else if (toolbar) 1f else KeyboardAppearanceRules.keyCornerRatio(name.contains("Enter"), monet,
                        if (key && enabled("key_corner")) number("key_corner") else null)
                    val radius = min(bounds.width(), bounds.height()) * ratio / 2f
                    val shape = RectF(bounds)
                    val density = context()?.resources?.displayMetrics?.density ?: 1f
                    if (key && !monet && !enabled("key_no_shadow")) {
                        shape.inset(density, density)
                        paint.setShadowLayer(density * .75f, 0f, density * .5f, 0x26000000)
                    }
                    canvas.drawRoundRect(shape, radius, radius, paint)
                    paint.clearShadowLayer()
                    if (key && !monet && !enabled("key_no_outline")) {
                        paint.color = systemColor("outline_variant") ?: 0x40808080
                        paint.style = Paint.Style.STROKE; paint.strokeWidth = density * .33f
                        canvas.drawRoundRect(shape, radius, radius, paint)
                        paint.style = Paint.Style.FILL
                    }
                } else {
                    val previous = Rect(original.bounds)
                    val oldFilter = original.colorFilter
                    try {
                        original.bounds = bounds
                        original.colorFilter = filter ?: if (monet) KeyboardAppearanceRules.monetRole(name)?.let(::systemColor)?.let { PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN) } ?: oldFilter else oldFilter
                        original.draw(canvas)
                    } finally { original.bounds = previous; original.colorFilter = oldFilter }
                }
                if (toolbar && enabled("toolbar_outline")) {
                    paint.color = systemColor("outline_variant") ?: Color.GRAY
                    if (!flat) paint.alpha = paint.alpha * extraAlpha / 255
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = context()?.resources?.displayMetrics?.density ?: 1f
                    val r = min(bounds.width(), bounds.height()) * .5f
                    canvas.drawRoundRect(RectF(bounds).apply { inset(paint.strokeWidth, paint.strokeWidth) }, r, r, paint)
                    paint.style = Paint.Style.FILL
                }
            } finally { canvas.restoreToCount(saved) }
        }
        override fun setAlpha(alpha: Int) { extraAlpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun getIntrinsicWidth() = original.intrinsicWidth
        override fun getIntrinsicHeight() = original.intrinsicHeight
        override fun getPadding(padding: Rect) = original.getPadding(padding)
        override fun onStateChange(state: IntArray): Boolean = original.setState(state)
        override fun isStateful() = original.isStateful
    }
}

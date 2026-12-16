package com.mi.onextbox.lsp

import java.lang.reflect.Method

private const val R8_PACKAGE = "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.r8"
private const val ORIGIN_PACKAGE = "com.oplus.systemui.livealert"

/** Resolve one coherent set of plugin symbols per loader. Never select by ROM version. */
internal enum class FluidCloudPluginLayout(
    val builderClass: String,
    val builderMethod: String,
    val instantBind: String,
    val layoutListener: String,
    val seedling: String,
    val classic: String,
    val notification: String,
    val configMethod: String,
    val backgroundFlag: String,
    val backgroundField: String,
) {
    // SystemUIPlugin 17.000.002. The old t(int) and F now refer to lighting.
    MERGED(
        "$R8_PACKAGE.t41", "l", "v", "$R8_PACKAGE.jk",
        "$R8_PACKAGE.lc1", "$R8_PACKAGE.j00", "$R8_PACKAGE.by0", "o", "s", "G",
    ),
    ORIGINAL(
        "com.heytap.log.nx.obus.a", "b", "u", "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.capsule.g",
        "$ORIGIN_PACKAGE.seedling.origin.F", "$ORIGIN_PACKAGE.classic.origin.o",
        "$ORIGIN_PACKAGE.notification.origin.e", "p", "t", "F",
    );

    val merged get() = this == MERGED
    val wrappers = listOf(seedling, classic, notification)
    val miniBackground get() = if (merged) "$R8_PACKAGE.su0" else FluidCloudMaterialRules.MINI_BACKGROUND
    val transformClass get() = if (merged) "$R8_PACKAGE.g00" else "$ORIGIN_PACKAGE.classic.origin.g"

    fun gradientClass(separateOverlay: Boolean) = when {
        merged -> "$R8_PACKAGE.cp"
        separateOverlay -> "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.card.ui.view.f"
        else -> "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.util.d"
    }

    fun blurOwner(separateOverlay: Boolean) = when {
        merged -> "$R8_PACKAGE.b50"
        separateOverlay -> "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.util.d"
        else -> "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.util.e"
    }

    companion object {
        const val CARD_PACKAGE = "${FluidCloudMaterialRules.PLUGIN_PACKAGE}.seedling.card.ui.view"
        const val CARD_ITEM = "$R8_PACKAGE.ps1"

        fun resolve(
            view: Class<*>, root: Class<*>, overlay: Class<*>?, lookup: (String) -> Class<*>?,
        ): Pair<FluidCloudPluginLayout, Method> {
            for (layout in entries) {
                val owner = lookup(layout.builderClass) ?: continue
                val withOverlay = overlay?.let { owner.methodOrNull(layout.builderMethod, view, root, it) }
                val builder = withOverlay ?: if (!layout.merged) owner.methodOrNull(layout.builderMethod, view, root) else null
                if (builder != null && builder.returnType == Void.TYPE) return layout to builder
            }
            throw NoSuchMethodException("No expanded background builder for ${root.name}, overlay=${overlay?.name}")
        }
    }
}

private fun Class<*>.methodOrNull(name: String, vararg types: Class<*>): Method? = try {
    getDeclaredMethod(name, *types).apply { isAccessible = true }
} catch (_: NoSuchMethodException) {
    null
}

/** Newer SystemUI uses the current row's proxy to resolve in-flight heads-up progress. */
internal class FluidCloudMotionMix(manager: Class<*>, card: Class<*>, mode: Class<*>, proxy: Class<*>) {
    private val method = manager.methodOrNull("headsupCardMotionMixConfig", card, mode, proxy)
        ?: manager.methodOrNull("headsupCardMotionMixConfig", card, mode)

    fun apply(manager: Any, card: Any, mode: Any, proxy: Any?, set: (Any?) -> Unit) {
        val target = method ?: return
        // Null is a valid native result (third-party theme), distinct from a missing method.
        set(if (target.parameterCount == 3) target.invoke(manager, card, mode, proxy)
            else target.invoke(manager, card, mode))
    }
}

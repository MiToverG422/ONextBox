package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.database.MatrixCursor
import android.os.Build
import com.mi.onextbox.lsp.compat.ModernReflect

/** Exposes the bundled OnePlus red-one card without changing the official red-one switch. */
object WallpapersRedOneEntryHooker {
    private const val TAG = "ONextBox-RedOneEntry"
    private const val MORE_VIEW_MODEL =
        "com.oplus.wallpapers.business.personalize.viewmodel.MoreNewPersonalViewModel"
    private val SEARCH_PROVIDERS = arrayOf(
        "com.oplus.wallpapers.WallpapersSearchIndexablesProvider",
        "com.oplus.wallpapers.business.personalize.PersonalSearchIndexProvider",
    )

    fun hook(classLoader: ClassLoader?) {
        SystemUiHookActivation.installReversible(
            "wallpapers:red-one", setOf(LspConfig.KEY_WALLPAPERS_RED_ONE_ENTRY),
            enabled = LspConfig::isWallpapersRedOneEntryEnabledXposed,
            legacyTarget = {
                (it.declaringClass.name == MORE_VIEW_MODEL && it.name in setOf("n", "r") && it.parameterCount == 0) ||
                    (it.declaringClass.name in SEARCH_PROVIDERS && it.name == "queryRawData" && it.parameterCount == 1)
            },
        ) { install(classLoader) }
    }

    private fun install(classLoader: ClassLoader?) {
        val viewModel = ModernReflect.findClassIfExists(MORE_VIEW_MODEL, classLoader)
        if (viewModel == null) {
            HookLog.w(TAG, "More personalization view model unavailable")
            return
        }
        runCatching {
            // In ColorOS 17 this private predicate is used only to filter the
            // `oplus_red_one` item from the bundled moreParam.json card list.
            val predicate = viewModel.declaredMethods.single {
                it.name in setOf("n", "r") && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
            }
            ModernReflect.findAndHookMethod(viewModel, predicate.name, HookInterceptor(
                before = fun(param: HookCall) {
                    if (LspConfig.isWallpapersRedOneEntryEnabledXposed()) {
                        param.result = true
                    }
                },
            ))
        }.onSuccess {
            HookLog.i(TAG, "Native red-one card gate hooked")
        }.onFailure {
            HookLog.w(TAG, "Native red-one card gate unavailable", it)
        }

        SEARCH_PROVIDERS.forEach { className ->
            val provider = ModernReflect.findClassIfExists(className, classLoader)
                ?: return@forEach
            runCatching {
                val addItem = provider.getDeclaredMethod(
                    "addRedOneClockItem",
                    MatrixCursor::class.java,
                ).apply { isAccessible = true }
                ModernReflect.findAndHookMethod(
                    provider,
                    "queryRawData",
                    Array<String>::class.java,
                    HookInterceptor(
                        after = fun(param: HookCall) {
                            if (!LspConfig.isWallpapersRedOneEntryEnabledXposed()) return
                            if (Build.BRAND.equals("oneplus", ignoreCase = true)) return
                            val cursor = param.result as? MatrixCursor ?: return
                            runCatching { addItem.invoke(param.thisObject, cursor) }
                                .onFailure { HookLog.w(TAG, "Red-one search index failed", it) }
                        },
                    ),
                )
            }.onFailure { HookLog.w(TAG, "Search provider hook unavailable: $className", it) }
        }
    }
}

package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.content.Context
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Modifier
import android.widget.FrameLayout
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Method

internal object FileManagerHooker {
    private const val TAG = "ONextBox-FileManager"

    fun hook(classLoader: ClassLoader, apkPath: String) {
        SystemUiHookActivation.installReversible(
            "filemanager:picker-tip", setOf(LspConfig.KEY_FILE_MANAGER_HIDE_SECURE_ACCESS_TIP),
            LspConfig::isFileManagerHideSecureAccessTipEnabledXposed,
            legacyTarget = { it.declaringClass.name == "in.d" && it.name == "l" },
        ) { install(classLoader, apkPath) }
    }

    private fun install(classLoader: ClassLoader, apkPath: String) {
        runCatching {
            val helper = ModernReflect.findClassIfExists("in.d", classLoader)
            val card = ModernReflect.findClassIfExists("jn.d", classLoader)
            if (helper == null || card == null || !FrameLayout::class.java.isAssignableFrom(card)) {
                installInlineCard(classLoader, apkPath)
                return
            }
            val methods = helper.declaredMethods
            val predicate = methods.singleOrNull {
                FileManagerCardRules.isDisplayPredicate(it.name, it.returnType.name, it.parameterNames())
            }
            val factory = methods.singleOrNull {
                FileManagerCardRules.isCardFactory(it.name, it.returnType.name, it.parameterNames())
            }
            if (predicate == null || factory?.returnType != card) {
                installInlineCard(classLoader, apkPath)
                return
            }
            ModernHookRegistry.installFast(
                key = "$TAG@${System.identityHashCode(classLoader)}:secure-access-card",
                executable = predicate,
                hooker = HookInterceptor(
                    before = fun(param: HookCall) {
                        val context = param.argOrNull(0) as? Context ?: return
                        // The native false branch removes the card and resets its top inset.
                        if (FileManagerCardRules.shouldHide(
                                LspConfig.isFileManagerHideSecureAccessTipEnabledXposed(),
                                context.packageName,
                            )
                        ) {
                            param.result = false
                        }
                    },
                ),
            )
            HookLog.i(TAG, "Secure access card display hook installed")
        }.onFailure { HookLog.w(TAG, "Secure access card hook failed", it) }
    }

    // 17.14.2 inlines the display predicate into attachCard. Match the binder
    // rather than the shared caller-package lookup used by the picker itself.
    private fun installInlineCard(loader: ClassLoader, apkPath: String) {
        val targets = HostDexMetadata.methods(loader, apkPath, "filemanager-picker", "inline-v1") { dex ->
            val attach = dex.findMethod {
                matcher {
                    usingStrings("PickerSecureAccessHelper", "shouldShowCard=", "PickerSecureAccessCardView")
                    returnType = "void"
                    paramCount = 3
                }
            }.single().getMethodInstance(loader)
            mapOf("attach" to arrayOf(attach))
        }
        val binder = targets["attach"]?.singleOrNull() ?: return
        require(binder.returnType == Void.TYPE && binder.parameterCount == 3)
        val callback = binder.parameterTypes.last()
        val invoke = callback.getMethod("invoke", Any::class.java)
        require(FileManagerCardRules.inlineBinder(
            Modifier.isStatic(binder.modifiers), binder.parameterNames(),
            callback.isInterface, invoke.returnType.name,
        ))
        val picker = ModernReflect.findClass("com.oplus.filemanager.picker.PickerActivity", loader)
        ModernHookRegistry.installFast("$TAG:picker-attach", binder, HookInterceptor(
            before = fun(param: HookCall) {
                val container = param[0] as? ViewGroup ?: return
                val activity = param[1] as? Context ?: return
                val listener = param[2] ?: return
                if (!picker.isInstance(activity) || !FileManagerCardRules.shouldHide(
                        LspConfig.isFileManagerHideSecureAccessTipEnabledXposed(), activity.packageName,
                    )) return
                // Mirror the stock hidden path, including the zero-height callback.
                val previous = container.visibility
                container.visibility = View.GONE
                try {
                    invoke.invoke(listener, 0)
                    param.result = null
                } catch (_: ReflectiveOperationException) {
                    container.visibility = previous
                }
            },
        ))
    }

    private fun Method.parameterNames(): List<String> = parameterTypes.map { it.name }
}

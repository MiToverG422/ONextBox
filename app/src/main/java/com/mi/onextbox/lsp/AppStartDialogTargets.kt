package com.mi.onextbox.lsp

import android.content.Context
import android.content.DialogInterface
import android.os.Bundle
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** App-start presentation and preference callbacks from the Permission Manager APK. */
internal object AppStartDialogTargets {
    private const val FRAMEWORK_MANAGER = "android.content.pm.OplusPermissionManager"
    private const val MANAGER = "com.oplusos.securitypermission.permission.utils.OplusPermissionManager"
    private val builders = listOf("com.coui.appcompat.dialog.COUIAlertDialogBuilder", "com.coui.appcompat.dialog.e", "fk")
    private val managers = listOf(FRAMEWORK_MANAGER, MANAGER, "s9.d", "jb1")

    fun buttons(loader: ClassLoader): List<Method> = builders.flatMap { name ->
        val type = ModernReflect.findClassIfExists(name, loader) ?: return@flatMap emptyList()
        if (name == "fk" && !hasBuilderContext(type)) return@flatMap emptyList()
        type.declaredMethods.filter { isButton(name, it) }
    }

    fun writers(loader: ClassLoader): List<Method> = managers.flatMap { name ->
        val type = ModernReflect.findClassIfExists(name, loader) ?: return@flatMap emptyList()
        type.declaredMethods.filter { isWriter(name, it) }
    }

    fun matchesLegacy(method: Method, loader: ClassLoader): Boolean {
        val owner = method.declaringClass
        if (owner.classLoader !== loader && owner.name != FRAMEWORK_MANAGER) return false
        return isButton(owner.name, method) || isWriter(owner.name, method)
    }

    private fun hasBuilderContext(owner: Class<*>): Boolean = runCatching {
        Context::class.java.isAssignableFrom(owner.getMethod("getContext").returnType)
    }.getOrDefault(false)

    internal fun isButton(owner: String, method: Method): Boolean {
        if (owner !in builders || !method.parameterTypes.contentEquals(arrayOf(
                Int::class.javaPrimitiveType, DialogInterface.OnClickListener::class.java, Boolean::class.javaPrimitiveType,
            ))) return false
        // In 17.02.003 the same builder also defines r(int,listener,boolean) for “only once”.
        return owner != "fk" || (method.name == "o" && method.returnType == Void.TYPE && !Modifier.isStatic(method.modifiers))
    }

    private fun isWriter(owner: String, method: Method): Boolean {
        if (owner !in managers || !method.parameterTypes.contentEquals(arrayOf(Bundle::class.java))) return false
        if (owner == FRAMEWORK_MANAGER || owner == MANAGER) return method.name == "putActivityStartWhiteList"
        return isServiceWriter(owner, method.name, method.declaringClass.declaredFields.any {
            it.type.name == "android.os.ISecurityPermissionService"
        })
    }

    internal fun isServiceWriter(owner: String, name: String, hasService: Boolean): Boolean =
        hasService && ((owner == "s9.d" && name == "d") || (owner == "jb1" && name == "c"))
}

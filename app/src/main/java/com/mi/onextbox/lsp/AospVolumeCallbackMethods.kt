package com.mi.onextbox.lsp

import java.lang.reflect.Method

/** OEM versions add flags to the callback while the AOSP subscriber implements only State. */
internal object AospVolumeCallbackMethods {
    // Android ArrayMap can reuse its iterator entry. Never retain the entry in a
    // filtered list or capture it in a posted task.
    inline fun <reified H : Any> snapshot(
        entries: Iterable<Map.Entry<*, *>>,
        include: (Any) -> Boolean,
    ): List<Pair<Any, H>> = entries.mapNotNull { entry ->
        val target = entry.key ?: return@mapNotNull null
        val handler = entry.value as? H ?: return@mapNotNull null
        if (include(target)) target to handler else null
    }

    fun bridgeTargets(callbacks: Class<*>, state: Class<*>, producer: Class<*>, dispatcher: Class<*>): List<Method> =
        dispatcher.declaredMethods.filter { method ->
            val args = method.parameterTypes
            method.name == "onStateChanged" && method.returnType == Void.TYPE &&
                args.firstOrNull() == state &&
                (args.drop(1) == listOf(Int::class.javaPrimitiveType) ||
                    args.drop(1) == listOf(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)) &&
                runCatching { producer.getMethod(method.name, *args).declaringClass == callbacks }.getOrDefault(false)
        }.onEach { it.isAccessible = true }
}

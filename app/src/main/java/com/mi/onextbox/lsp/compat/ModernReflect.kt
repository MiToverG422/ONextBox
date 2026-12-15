package com.mi.onextbox.lsp.compat

import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Reflection helpers required by ONextBox hook targets, with no legacy API dependency. */
internal object ModernReflect {
    private data class FieldKey(val targetClass: Class<*>, val fieldName: String)

    private data class MethodCandidate(val method: Method, val parameters: Array<Class<*>>, val isStatic: Boolean)
    private val methodTableCache = ConcurrentHashMap<Class<*>, Map<String, List<MethodCandidate>>>()
    private val constructorTableCache = ConcurrentHashMap<Class<*>, List<Constructor<*>>>()
    private val fieldCache = ConcurrentHashMap<FieldKey, Field>()

    /** The choice depends only on the receiver type, name, static-ness and each argument's class (or null). */
    private data class BestMethodKey(
        val targetClass: Class<*>,
        val methodName: String,
        val requireStatic: Boolean,
        val argumentClasses: List<Class<*>?>,
    )
    private val bestMethodCache = ConcurrentHashMap<BestMethodKey, Method>()

    fun findClassIfExists(name: String, classLoader: ClassLoader?): Class<*>? =
        runCatching { findClass(name, classLoader) }.getOrNull()

    fun findClass(name: String, classLoader: ClassLoader?): Class<*> =
        com.mi.onextbox.lsp.HostClassLookup.load(name, false, classLoader)

    /** The given loader first, then the boot loader, then the system loader; duplicates are tried once. */
    fun hostLoaders(primary: ClassLoader?): List<ClassLoader?> =
        listOf(primary, null, ClassLoader.getSystemClassLoader()).distinct()

    fun findClassInAnyLoader(name: String, primary: ClassLoader?): Class<*>? {
        for (loader in hostLoaders(primary)) findClassIfExists(name, loader)?.let { return it }
        return null
    }

    fun getObjectField(target: Any, fieldName: String): Any? =
        findField(target.javaClass, fieldName).read(target)

    fun setObjectField(target: Any, fieldName: String, value: Any?) {
        findField(target.javaClass, fieldName).write(target, value)
    }

    fun getStaticIntField(targetClass: Class<*>, fieldName: String): Int =
        findField(targetClass, fieldName).read(null) as Int

    fun getIntField(target: Any, fieldName: String): Int =
        findField(target.javaClass, fieldName).getInt(target)

    fun setIntField(target: Any, fieldName: String, value: Int) {
        findField(target.javaClass, fieldName).setInt(target, value)
    }

    fun callMethod(target: Any?, methodName: String, vararg args: Any?): Any? {
        val receiver = requireNotNull(target) { "Receiver is null for $methodName" }
        val method = findBestMethod(receiver.javaClass, methodName, args, requireStatic = false)
        return method.invoke(receiver, *args)
    }

    fun callStaticMethod(targetClass: Class<*>, methodName: String, vararg args: Any?): Any? {
        val method = findBestMethod(targetClass, methodName, args, requireStatic = true)
        return method.invoke(null, *args)
    }

    fun newInstance(targetClass: Class<*>, vararg args: Any?): Any {
        var best: Constructor<*>? = null
        var bestScore = Int.MAX_VALUE
        for (candidate in allConstructors(targetClass)) {
            val score = compatibilityScore(candidate.parameterTypes, args) ?: continue
            if (score < bestScore) { best = candidate; bestScore = score }
        }
        val constructor = best
            ?: throw NoSuchMethodException(
                "No compatible constructor for ${targetClass.name}(${argumentTypes(args)})"
            )
        constructor.isAccessible = true
        return constructor.newInstance(*args)
    }

    fun findAndHookMethod(
        targetClass: Class<*>,
        methodName: String,
        vararg parameterTypesAndCallback: Any?,
    ): XposedInterfaceHandle {
        val request = parseHookRequest(parameterTypesAndCallback, targetClass.classLoader)
        val method = findMethodExact(targetClass, methodName, request.parameterTypes)
        return XposedInterfaceHandle(ModernHookBridge.hookMethodFast(method, request.callback))
    }

    fun findAndHookMethod(
        className: String,
        classLoader: ClassLoader?,
        methodName: String,
        vararg parameterTypesAndCallback: Any?,
    ): XposedInterfaceHandle {
        val targetClass = findClass(className, classLoader)
        val request = parseHookRequest(parameterTypesAndCallback, classLoader)
        val method = findMethodExact(targetClass, methodName, request.parameterTypes)
        return XposedInterfaceHandle(ModernHookBridge.hookMethodFast(method, request.callback))
    }

    /** Keeps the framework handle opaque to feature code. */
    internal class XposedInterfaceHandle internal constructor(internal val value: Any)

    private data class HookRequest(
        val parameterTypes: Array<Class<*>>,
        val callback: XposedInterface.Hooker,
    )

    private fun parseHookRequest(values: Array<out Any?>, loader: ClassLoader?): HookRequest {
        require(values.isNotEmpty()) { "Hook callback is missing" }
        val callback = values.last() as? XposedInterface.Hooker
            ?: throw IllegalArgumentException("Last hook argument must be XposedInterface.Hooker")
        val parameterTypes = values.dropLast(1).map { value ->
            when (value) {
                is Class<*> -> value
                is String -> findClass(value, loader)
                else -> throw IllegalArgumentException("Unsupported parameter type: $value")
            }
        }.toTypedArray()
        return HookRequest(parameterTypes, callback)
    }

    internal fun findMethodExact(
        targetClass: Class<*>,
        methodName: String,
        parameterTypes: Array<out Class<*>>,
    ): Method {
        var current: Class<*>? = targetClass
        while (current != null) {
            runCatching { current.getDeclaredMethod(methodName, *parameterTypes) }
                .getOrNull()
                ?.let { method ->
                    method.isAccessible = true
                    return method
                }
            current = current.superclass
        }
        throw NoSuchMethodException(
            "${targetClass.name}#$methodName(${parameterTypes.joinToString { it.name }})"
        )
    }

    internal fun findDeclaredMethodExact(
        targetClass: Class<*>,
        methodName: String,
        vararg parameterTypes: Class<*>,
    ): Method = targetClass.getDeclaredMethod(methodName, *parameterTypes).apply {
        isAccessible = true
    }

    private fun findBestMethod(
        targetClass: Class<*>,
        methodName: String,
        args: Array<out Any?>,
        requireStatic: Boolean,
    ): Method {
        val key = BestMethodKey(targetClass, methodName, requireStatic, args.map { it?.javaClass })
        bestMethodCache[key]?.let { return it }
        var best: Method? = null
        var bestScore = Int.MAX_VALUE
        for (candidate in allMethods(targetClass)[methodName].orEmpty()) {
            if (requireStatic && !candidate.isStatic) continue
            val score = compatibilityScore(candidate.parameters, args) ?: continue
            // Keep the original first-match ordering for equal compatibility scores.
            if (score < bestScore) { best = candidate.method; bestScore = score }
        }
        val method = best
            ?: throw NoSuchMethodException(
                "${targetClass.name}#$methodName(${argumentTypes(args)})"
            )
        method.isAccessible = true
        return bestMethodCache.putIfAbsent(key, method) ?: method
    }

    private fun allMethods(targetClass: Class<*>): Map<String, List<MethodCandidate>> {
        methodTableCache[targetClass]?.let { return it }
        val methods = LinkedHashMap<String, Method>()
        var current: Class<*>? = targetClass
        while (current != null) {
            current.declaredMethods.forEach { method ->
                val key = method.name + method.parameterTypes.joinToString(prefix = "(") { it.name }
                methods.putIfAbsent(key, method)
            }
            current = current.superclass
        }
        targetClass.interfaces.forEach { intf ->
            intf.methods.forEach { method ->
                val key = method.name + method.parameterTypes.joinToString(prefix = "(") { it.name }
                methods.putIfAbsent(key, method)
            }
        }
        val resolved = methods.values.map { method ->
            MethodCandidate(method, method.parameterTypes, Modifier.isStatic(method.modifiers))
        }.groupBy { it.method.name }
        return methodTableCache.putIfAbsent(targetClass, resolved) ?: resolved
    }

    private fun allConstructors(targetClass: Class<*>): List<Constructor<*>> {
        constructorTableCache[targetClass]?.let { return it }
        val resolved = targetClass.declaredConstructors.toList()
        return constructorTableCache.putIfAbsent(targetClass, resolved) ?: resolved
    }

    private fun findField(targetClass: Class<*>, fieldName: String): Field {
        val key = FieldKey(targetClass, fieldName)
        fieldCache[key]?.let { return it }
        var current: Class<*>? = targetClass
        while (current != null) {
            runCatching { current.getDeclaredField(fieldName) }
                .getOrNull()
                ?.let { field ->
                    field.isAccessible = true
                    return fieldCache.putIfAbsent(key, field) ?: field
                }
            current = current.superclass
        }
        throw NoSuchFieldException("${targetClass.name}#$fieldName")
    }

    // Fields come from findField, which made them accessible once when it cached them.
    private fun Field.read(receiver: Any?): Any? = get(receiver)

    private fun Field.write(receiver: Any?, value: Any?) {
        set(receiver, value)
    }

    private fun compatibilityScore(
        parameterTypes: Array<Class<*>>,
        args: Array<out Any?>,
    ): Int? {
        if (parameterTypes.size != args.size) return null
        var score = 0
        parameterTypes.forEachIndexed { index, parameterType ->
            val argument = args[index]
            if (argument == null) {
                if (parameterType.isPrimitive) return null
                score += 4
                return@forEachIndexed
            }
            val argumentClass = argument.javaClass
            val boxedParameter = parameterType.boxed()
            when {
                boxedParameter == argumentClass -> Unit
                boxedParameter.isAssignableFrom(argumentClass) -> score += inheritanceDistance(argumentClass, boxedParameter)
                else -> return null
            }
        }
        return score
    }

    private fun Class<*>.boxed(): Class<*> = when (this) {
        java.lang.Boolean.TYPE -> Boolean::class.javaObjectType
        java.lang.Byte.TYPE -> Byte::class.javaObjectType
        java.lang.Character.TYPE -> Char::class.javaObjectType
        java.lang.Short.TYPE -> Short::class.javaObjectType
        java.lang.Integer.TYPE -> Int::class.javaObjectType
        java.lang.Long.TYPE -> Long::class.javaObjectType
        java.lang.Float.TYPE -> Float::class.javaObjectType
        java.lang.Double.TYPE -> Double::class.javaObjectType
        java.lang.Void.TYPE -> java.lang.Void::class.java
        else -> this
    }

    private fun inheritanceDistance(child: Class<*>, parent: Class<*>): Int {
        if (parent.isInterface) return 1
        var distance = 0
        var current: Class<*>? = child
        while (current != null && current != parent) {
            distance++
            current = current.superclass
        }
        return distance
    }

    private fun argumentTypes(args: Array<out Any?>): String =
        args.joinToString { it?.javaClass?.name ?: "null" }
}

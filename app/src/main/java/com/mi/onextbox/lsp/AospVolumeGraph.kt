package com.mi.onextbox.lsp

import java.lang.reflect.Modifier

/** Build only a lazy dependency graph, never call SysUI init/start/inject. */
internal object AospVolumeGraph {
    private const val PREFIX = "com.android.systemui.dagger.DaggerReferenceGlobalRootComponent\$"
    private val optionalNames = listOf("setPip", "setSplitScreen", "setOneHanded", "setBubbles",
        "setTaskViewFactory", "setStartingSurface", "setDisplayAreaHelper", "setRecentTasks",
        "setBackAnimation", "setDesktopMode", "setAppZoomOut", "setAppHandles", "setScrollToTop")
    fun create(host: Any): Any {
        val graph = createGraph(host, 23, optionalNames)
        return requireNotNull(graph.javaClass.getDeclaredMethod("volumeDialogPlugin").apply { isAccessible = true }.invoke(graph))
    }

    private fun createGraph(host: Any, parameterCount: Int, optionals: List<String>): Any {
        val loader = host.javaClass.classLoader!!
        val hostRoot = requireNotNull(host.javaClass.declaredFields.single {
            it.type.name.endsWith("\$OplusReferenceGlobalRootComponentImpl")
        }.apply { isAccessible = true }.get(host))
        val rootType = HostClassLookup.load(PREFIX + "ReferenceGlobalRootComponentImpl", false, loader)
        val rootConstructor = rootType.declaredConstructors.single()
        val root = rootConstructor.apply { isAccessible = true }.newInstance(
            *rootConstructor.parameterTypes.map { argument(hostRoot, it) }.toTypedArray())
        shareProviders(hostRoot, root)
        val type = HostClassLookup.load(PREFIX + "ReferenceSysUIComponentImpl", false, loader)
        val constructor = type.declaredConstructors.single()
        // Each audited graph has ordered Optional values; never infer their positions.
        require(constructor.parameterCount == parameterCount && constructor.parameterTypes[0] == rootType)
        var optional = 0
        val args = constructor.parameterTypes.mapIndexed { index, parameter ->
            when {
                index == 0 -> root
                parameter == java.util.Optional::class.java -> field(host, optionals[optional++])
                else -> argument(host, parameter)
            }
        }.toTypedArray()
        require(optional == optionals.size)
        val graph = constructor.apply { isAccessible = true }.newInstance(*args)
        shareProviders(host, graph)
        // Hard requirement: both UIs must drive the very same native audio controller.
        require(field(graph, "volumeDialogControllerImplProvider") === field(host, "volumeDialogControllerImplProvider"))
        return graph
    }

    private fun argument(host: Any, type: Class<*>): Any {
        if (type.name == "android.content.Context") {
            val provider = field(host, "provideApplicationContextProvider")
            return requireNotNull(provider.javaClass.getMethod("get").apply { isAccessible = true }.invoke(provider))
        }
        val matches = host.javaClass.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && it.type == type
        }
        if (matches.size == 1) {
            val value = matches.single().apply { isAccessible = true }.get(host)
            if (value != null) return value
        }
        // Dagger module constructors have no service registration; never construct a
        // second service/controller as a fallback for an unknown dependency.
        require(type.name.startsWith("com.android.systemui.") && type.simpleName.endsWith("Module")) {
            "Unresolved volume graph argument: ${type.name}"
        }
        type.declaredConstructors.singleOrNull { it.parameterCount == 0 }?.let {
            return it.apply { isAccessible = true }.newInstance()
        }
        error("Missing no-argument constructor for $type")
    }

    internal fun shareableProvider(name: String): Boolean = name.endsWith("Provider") &&
        !name.startsWith("factoryProvider") && !name.startsWith("provideVolumeDialog") &&
        name != "volumeDialogComponentProvider"

    internal fun shareProviders(host: Any, target: Any) {
        val original = host.javaClass.declaredFields.associateBy { it.name }
        target.javaClass.declaredFields.filter { shareableProvider(it.name) }.forEach { to ->
            val from = original[to.name] ?: return@forEach
            if (from.type != to.type || Modifier.isStatic(from.modifiers)) return@forEach
            val value = from.apply { isAccessible = true }.get(host) ?: return@forEach
            to.apply { isAccessible = true }.set(target, value)
        }
    }

    internal fun field(instance: Any, name: String): Any = requireNotNull(instance.javaClass.getDeclaredField(name)
        .apply { isAccessible = true }.get(instance))
}

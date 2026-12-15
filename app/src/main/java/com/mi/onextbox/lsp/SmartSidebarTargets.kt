package com.mi.onextbox.lsp

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Modifier

internal object SmartSidebarTargets {
    const val SCHEMA = "smart-sidebar-apps:v3"
    const val LEGACY_SCHEMA = "smart-sidebar-apps:v2"

    // The proxy also caches the hidden package list. Only invalidate the application
    // list flag read by the load method, never another boolean on the same class.
    internal fun loadedFlag(owner: Class<*>, referenced: List<Field>): Field {
        val candidates = referenced.distinct().filter {
            it.declaringClass == owner && it.type == Boolean::class.javaPrimitiveType &&
                Modifier.isStatic(it.modifiers) && !Modifier.isFinal(it.modifiers)
        }
        return candidates.singleOrNull { it.name == "hasLoadedAllApp" } ?: candidates.single()
    }

    fun resolve(dex: DexKitBridge, loader: ClassLoader): Map<String, List<Member>> {
        val groups = linkedMapOf<String, List<Member>>(SCHEMA to emptyList())
        fun method(owner: String, name: String, result: String, vararg parameters: String): MethodData =
            dex.findMethod {
                matcher { declaredClass = owner; this.name = name; returnType = result; paramTypes(*parameters) }
            }.single()
        fun group(name: String, targets: () -> List<MethodData>) {
            runCatching {
                val selected = targets()
                val direct = selected.flatMap { it.callers }
                val callers = (direct + direct.flatMap { it.callers }).filter { it.isMethod }
                    .distinctBy { it.descriptor }.mapNotNull { runCatching { it.getMethodInstance(loader) }.getOrNull() }
                groups[name] = (selected.map { it.getMethodInstance(loader) } + callers).distinct()
            }.onFailure {
                HostDexMetadata.noteResolutionWarning()
                HookLog.w("ONextBox-Sidebar", "$name interfaces unavailable; native behavior retained", it)
            }
        }
        group("apps") {
            val owner = "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.proxies.LauncherAppProxy"
            // Optimized sidebar builds inline the hidden-package check and
            // turn the activity predicate into a static method without changing its argument.
            val predicates = dex.findMethod {
                matcher { declaredClass = owner; returnType = "boolean"; paramTypes("android.content.pm.LauncherActivityInfo") }
            }.filter { candidate ->
                candidate.invokes.any { it.className == "android.content.pm.LauncherActivityInfo" && it.methodName == "getLabel" }
            }
            val available = predicates.singleOrNull { it.name == "isActivityAvailable" } ?: predicates.single {
                it.invokes.any { call -> call.descriptor == "Ljava/util/HashSet;->contains(Ljava/lang/Object;)Z" }
            }
            val hidden = dex.findMethod {
                matcher { declaredClass = owner; name = "isHiddenFromLauncherIconList"; returnType = "boolean"; paramTypes("java.lang.String") }
            }.singleOrNull()
            if (hidden != null) require(Modifier.isStatic(hidden.getMethodInstance(loader).modifiers))
            val loaders = dex.findMethod {
                matcher { declaredClass = owner; returnType = "void"; paramTypes() }
            }
            val load = loaders.singleOrNull { it.name == "loadAllAppIfNeed" } ?: loaders.single {
                it.usingStrings.any { text -> text.startsWith("has loaded all app,size:") }
            }
            val type = load.getMethodInstance(loader).declaringClass
            val named = type.declaredFields.firstOrNull { it.name == "hasLoadedAllApp" }
            val flags = if (named != null) listOf(named) else load.usingFields.map { it.field }
                .filter { it.className == owner && it.typeName == "boolean" }
                .distinctBy { it.descriptor }.map { it.getFieldInstance(loader) }
            groups["loaded"] = listOf(loadedFlag(type, flags))
            listOfNotNull(available, load, hidden)
        }
        group("display") {
            val owner = "com.coloros.edgepanel.helpers.AppSwitchHelper"
            listOf(method(owner, "needExit", "boolean"), method(owner, "needMinimize", "boolean")).also { methods ->
                require(methods.none { Modifier.isStatic(it.getMethodInstance(loader).modifiers) })
            }
        }
        return groups
    }
}

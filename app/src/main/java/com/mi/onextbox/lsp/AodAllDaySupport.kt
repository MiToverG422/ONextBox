package com.mi.onextbox.lsp

/** Only unlock capability flags; never change the user's mode or suppress hide alarms. */
internal class AodAllDaySupport(type: Class<*>, private val report: (String) -> Unit) {
    private val changed = java.util.WeakHashMap<Any, MutableSet<java.lang.reflect.Field>>()
    private val failedWrites = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val fields = listOf("isSupportPanoramicAllDay", "isSupportPanoramicAllDayByPanelFeature")
        .mapNotNull { name ->
            try {
                type.getDeclaredField(name).apply {
                    require(this.type == java.lang.Boolean.TYPE)
                    isAccessible = true
                }
            } catch (error: Exception) {
                report("AOD all-day field unavailable: ${type.name}#$name: $error")
                null
            }
        }

    @Synchronized
    fun apply(instance: Any?, enabled: Boolean) {
        if (!enabled || instance == null) return
        fields.forEach { field ->
            try {
                if (!field.getBoolean(instance)) {
                    field.setBoolean(instance, true)
                    changed.getOrPut(instance) { linkedSetOf() }.add(field)
                }
            } catch (error: Exception) {
                if (failedWrites.add(field.name)) {
                    report("AOD all-day field update failed: ${field.name}: $error")
                }
            }
        }
    }

    @Synchronized
    fun capture(): Array<Any> = changed.keys.toTypedArray()

    @Synchronized
    fun restoreStock(instance: Any?) {
        if (instance == null) return
        val overrides = changed[instance] ?: return
        val failed = overrides.filter { field ->
            runCatching { field.setBoolean(instance, false) }.onFailure { error ->
                if (failedWrites.add("restore:" + field.name)) {
                    report("AOD all-day field restore failed: " + field.name + ": " + error)
                }
            }.isFailure
        }
        if (failed.isEmpty()) changed.remove(instance) else changed[instance] = failed.toMutableSet()
    }

    @Synchronized
    fun restoreStock() {
        changed.keys.toList().forEach(::restoreStock)
        check(changed.isEmpty()) { "Native AOD support flags were not fully restored" }
    }
}

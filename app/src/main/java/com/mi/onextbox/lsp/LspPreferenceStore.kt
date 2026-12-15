package com.mi.onextbox.lsp

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** Local preferences and read-only access to vendor properties. */
internal object LspPreferenceStore {
    // Cache vendor reads outside frequent Hook callbacks.
    private const val XPOSED_READ_CACHE_NANOS = 500_000_000L
    private data class TimedStringValue(val value: String?, val readAtNanos: Long)
    private val systemPropertyReadCache = ConcurrentHashMap<String, TimedStringValue>()
    private val systemPropertiesGetMethod: Method? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        runCatching {
            HostClassLookup.load("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }

    private const val PREFS_NAME = "lsp_features"

    fun readSystemPropertyValue(propertyKey: String): String? {
        return readTimedString(systemPropertyReadCache, propertyKey) {
            runCatching {
                (systemPropertiesGetMethod?.invoke(null, propertyKey, "") as? String)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }
    }

    private inline fun readTimedString(
        cache: ConcurrentHashMap<String, TimedStringValue>,
        key: String,
        reader: () -> String?,
    ): String? {
        val now = System.nanoTime()
        cache[key]?.let { cached ->
            if (now - cached.readAtNanos < XPOSED_READ_CACHE_NANOS) return cached.value
        }
        return reader().also { value ->
            cache[key] = TimedStringValue(value = value, readAtNanos = now)
        }
    }

    private fun parseToggleValue(raw: String?): Boolean? {
        val value = raw?.trim()?.lowercase() ?: return null
        return when (value) {
            "1", "true", "on", "enabled" -> true
            "0", "false", "off", "disabled" -> false
            else -> null
        }
    }

    fun prefs(context: Context): SharedPreferences {
        val storageContext = prefsContext(context)
        return storageContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun prefsContext(context: Context): Context {
        val deviceContext = context.createDeviceProtectedStorageContext()
        runCatching {
            val devicePrefsFile = File(
                File(deviceContext.dataDir, "shared_prefs").path,
                "$PREFS_NAME.xml"
            )
            if (!devicePrefsFile.exists()) {
                deviceContext.moveSharedPreferencesFrom(context, PREFS_NAME)
            }
        }
        return deviceContext
    }

    fun readSystemPropertyToggle(propertyKey: String): Boolean? {
        return parseToggleValue(readSystemPropertyValue(propertyKey))
    }

    fun readBoolean(context: Context, key: String, defaultValue: Boolean): Boolean =
        prefs(context).getBoolean(key, defaultValue)

    fun readInt(context: Context, key: String, defaultValue: Int): Int =
        prefs(context).getInt(key, defaultValue)

    fun readString(context: Context, key: String, defaultValue: String): String =
        prefs(context).getString(key, defaultValue) ?: defaultValue
}

internal fun SharedPreferences.Editor.commitOrReport(): Boolean =
    runCatching { commit() }.getOrDefault(false).also {
        if (!it) ConfigSyncStatus.failed("preferences")
    }

internal fun launcherSearchBarModeValue(value: Any?): Int = when (value) {
    true -> LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL
    false -> LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF
    is Int -> value.takeIf { it in 0..2 } ?: LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF
    else -> LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF
}

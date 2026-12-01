package com.mi.onextbox.lsp

import android.content.Context
import android.content.pm.ApplicationInfo
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

/**
 * Default high refresh rate (120/144/165 Hz) for ordinary apps in the OEM extreme-high mode.
 *
 * Every app window takes its default from OplusRefreshRatePolicyImpl.getPreferredRefreshRateData(pkg, activity).
 * For eligible apps the hook returns a copy whose extreme-high slot holds the chosen rate. The shared OEM
 * object is never changed. Order of precedence stays OEM: game engine override, user per-app choice,
 * the app's own requested rate, then this default; thermal, power-save and brightness limits apply later.
 */
internal object RefreshRateDefaultHooker {
    private const val TAG = "ONextBox-LSP"
    private const val CLS_POLICY = "com.android.server.wm.OplusRefreshRatePolicyImpl"
    private const val CLS_DATA = "com.android.server.wm.OplusRefreshRateConstants\$PreferredRefreshRateData"

    private val eligibility = ConcurrentHashMap<String, Boolean>()
    @Volatile private var systemContext: Context? = null

    private class DataFields(type: Class<*>) {
        val flags: Field = field(type, "mFlags")
        val preferred: Field = field(type, "mPreferredRefreshRateId")
        val override: Field = field(type, "mUsrOverrideRefreshRateId")
        val sub: Field = field(type, "mSubData")
        val lowFrequency = type.getDeclaredMethod("isLowFeqMode").apply { isAccessible = true }
        val appLowRate = type.getDeclaredMethod("getAppLowRefreshRate").apply { isAccessible = true }
        val constructor = type.getDeclaredConstructor().apply { isAccessible = true }

        private fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
    }

    @Volatile private var fields: DataFields? = null
    @Volatile private var failureLogged = false

    fun hook(classLoader: ClassLoader?, packageName: String): Int {
        val installed = runCatching {
            val policy = ModernReflect.findClass(CLS_POLICY, classLoader)
            val dataClass = ModernReflect.findClass(CLS_DATA, classLoader)
            fields = DataFields(dataClass)
            val method = ModernReflect.findMethodExact(
                policy, "getPreferredRefreshRateData", arrayOf(String::class.java, String::class.java),
            )
            ModernHookRegistry.installFast(
                "refresh-default:${method.toGenericString()}", method, XposedInterface.Hooker(::intercept),
            )
        }.onFailure { HookLog.w(TAG, "Default refresh rate hook unavailable in $packageName", it) }.isSuccess
        if (installed) HookLog.i(TAG, "Default refresh rate hook installed in $packageName")
        return if (installed) 1 else 0
    }

    private fun intercept(chain: XposedInterface.Chain): Any? {
        val original = chain.proceed()
        return runCatching { adjust(chain.getArg(0) as? String, original) }
            .onFailure {
                // Runs on every window update: report the first failure only.
                if (!failureLogged) { failureLogged = true; HookLog.w(TAG, "Default refresh rate skipped", it) }
            }
            .getOrNull() ?: original
    }

    /** Null keeps the original result. */
    private fun adjust(packageName: String?, original: Any?): Any? {
        val hz = RefreshRateDefaultSettings.hzXposed()
        if (hz == 0 || packageName.isNullOrEmpty()) return null
        if (LspConfig.isExtremeRefresh165EnabledXposed()) return null // the older global 165 Hz hook wins
        if (!eligible(packageName)) return null
        val f = fields ?: return null
        val slot = RefreshRateDefaultRules.EXTREME_SLOT
        val preferred = original?.let { f.preferred.get(it) as? ByteArray }
        val override = original?.let { f.override.get(it) as? ByteArray }
        val id = RefreshRateDefaultRules.replacement(
            chosenHz = hz,
            userOverrideId = override?.getOrNull(slot)?.toInt() ?: 0,
            originalSlotId = preferred?.getOrNull(slot)?.toInt() ?: 0,
            lowFrequency = original?.let { f.lowFrequency.invoke(it) as Boolean } ?: false,
            appLowRefreshRate = original?.let { f.appLowRate.invoke(it) as Int } ?: 0,
        ) ?: return null
        if (preferred != null && preferred.getOrNull(slot)?.toInt() == id) return null
        val copy = f.constructor.newInstance()
        if (original != null) {
            f.flags.setShort(copy, f.flags.getShort(original))
            f.preferred.set(copy, preferred?.clone())
            f.override.set(copy, override?.clone())
            f.sub.set(copy, f.sub.get(original))
        }
        val slots = f.preferred.get(copy) as? ByteArray ?: return null
        if (slot !in slots.indices) return null
        slots[slot] = id.toByte()
        return copy
    }

    private fun eligible(packageName: String): Boolean {
        if (RefreshRateDefaultRules.excludedPackage(packageName)) return false
        eligibility[packageName]?.let { return it }
        val info = applicationInfo(packageName) ?: return false // unknown: keep OEM, retry later
        val result = !RefreshRateDefaultRules.excludedApp(info.category, info.flags)
        eligibility[packageName] = result
        return result
    }

    private fun applicationInfo(packageName: String): ApplicationInfo? = runCatching {
        val context = systemContext ?: run {
            val threadClass = Class.forName("android.app.ActivityThread")
            val thread = threadClass.getMethod("currentActivityThread").invoke(null)
            (threadClass.getMethod("getSystemContext").invoke(thread) as Context).also { systemContext = it }
        }
        context.packageManager.getApplicationInfo(packageName, 0)
    }.getOrNull()
}

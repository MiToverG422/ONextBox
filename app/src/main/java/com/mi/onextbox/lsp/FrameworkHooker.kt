package com.mi.onextbox.lsp

import android.app.Notification
import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import com.mi.onextbox.lsp.compat.HookActivationScope
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

object FrameworkHooker {
    private const val TAG = "ONextBox-LSP"
    private const val M_GET_DIMENSION_PIXEL_SIZE = "getDimensionPixelSize"
    private const val M_GET_KEY_AOD_ALL_DAY_SUPPORT_SETTINGS = "getKeyAodAllDaySupportSettings"
    private const val PACKAGE_SYSTEM = "system"
    private const val PACKAGE_LAUNCHER = "com.android.launcher"
    private const val PACKAGE_OPLUS_AOD = "com.oplus.aod"

    private val recentTaskDimenNames = FeatureSliderRules.recentRadiusResourceNames
    @Volatile
    private var cachedRecentTaskDimenIds: Set<Int> = emptySet()

    private val helperClassNames = listOf(
        "com.android.server.notification.OplusNotificationFixHelper",
        "com.android.server.notification.OplusNotificationManagerExtImpl",
        "com.android.server.notification.NotificationManagerServiceExtImpl",
        "com.android.server.notification.OplusNotificationManagerServiceExtImpl"
    )

    private const val AOD_UTILS = "com.oplus.aod.util.SettingsUtils"

    fun hook(packageName: String, classLoader: ClassLoader?): Boolean {
        var installed = false
        when (packageName) {
            PACKAGE_SYSTEM -> {
                SystemUiHookActivation.installReversible("framework:notification-icon",
                    setOf(LspConfig.KEY_NATIVE_NOTIFY_ICON),
                    enabled = LspConfig::isNativeNotifyIconEnabledXposed,
                    legacyTarget = { it is Method && it.declaringClass.name in helperClassNames &&
                        isSmallIconMethod(it) && findClassAnyLoader(it.declaringClass.name, classLoader) === it.declaringClass },
                ) { installed = hookNativeNotifyIcon(classLoader, packageName) > 0 }
                RefreshRateIdleHooker.observe(classLoader)
            }
            PACKAGE_LAUNCHER -> {
                // The same Resources method is used by navigation in other processes.
                // Only claim its exact (int) -> int overload in the launcher.
                SystemUiHookActivation.installReversible("framework:recent-radius",
                    setOf("recent_task_radius_enabled", "recent_task_radius_dp"),
                    enabled = { LspConfig.isRecentTaskRadiusEnabledXposed() &&
                        LspConfig.getRecentTaskRadiusDpXposed() != FeatureSliderRules.SYSTEM_DEFAULT.toFloat() },
                    legacyTarget = { it is Method && isRadiusMethod(it) },
                ) {
                    HookActivationScope.current?.own { cachedRecentTaskDimenIds = emptySet() }
                    installed = hookRecentTaskViewRadius(classLoader, packageName) > 0
                }
            }
            PACKAGE_OPLUS_AOD -> {
                SystemUiHookActivation.installReversible("framework:aod-all-day",
                    setOf("aod_panoramic_support", "aod_settings_switch"),
                    enabled = LspConfig::isAodAllDayUnlockEnabledXposed,
                    legacyTarget = { it is Method && it.name == M_GET_KEY_AOD_ALL_DAY_SUPPORT_SETTINGS &&
                        it.declaringClass.name == AOD_UTILS && it == aodMethod(classLoader) },
                ) {
                    val method = aodMethod(classLoader) ?: return@installReversible
                    ModernHookRegistry.installFastMigrating(
                        "framework:method|$AOD_UTILS|$M_GET_KEY_AOD_ALL_DAY_SUPPORT_SETTINGS|android.content.Context,int",
                        method, 0, XposedInterface.Hooker { chain ->
                            if (LspConfig.isAodAllDayUnlockEnabledXposed()) 1 else chain.proceed()
                        },
                    )
                    installed = true
                }
            }
        }
        return installed
    }

    private fun aodMethod(loader: ClassLoader?): Method? =
        ModernReflect.hostLoaders(loader).firstNotNullOfOrNull { candidate ->
            runCatching {
                val owner = ModernReflect.findClass(AOD_UTILS, candidate)
                ModernReflect.findMethodExact(owner, M_GET_KEY_AOD_ALL_DAY_SUPPORT_SETTINGS,
                    arrayOf(Context::class.java, Integer.TYPE))
            }.getOrNull()
        }

    private fun isSmallIconMethod(method: Method): Boolean =
        method.name.equals("fixSmallIcon", ignoreCase = true) &&
            method.parameterCount == 4 && method.parameterTypes[0] == Notification::class.java

    internal fun isRadiusMethod(method: Method): Boolean =
        method.declaringClass == Resources::class.java && method.name == M_GET_DIMENSION_PIXEL_SIZE &&
            method.parameterTypes.contentEquals(arrayOf(Integer.TYPE)) && method.returnType == Integer.TYPE

    private fun hookNativeNotifyIcon(classLoader: ClassLoader?, packageName: String): Int {
        var hookedMethods = 0
        helperClassNames.forEach { className ->
            val hookClass = findClassAnyLoader(className, classLoader) ?: return@forEach
            val targetMethods = hookClass.declaredMethods.filter(::isSmallIconMethod)
            targetMethods.forEach { method ->
                hookFixSmallIcon(method)
                hookedMethods++
            }
            if (targetMethods.isNotEmpty()) {
                log("Framework native-icon hook: $className (${targetMethods.size}) in $packageName")
            }
        }
        return hookedMethods
    }

    private fun hookRecentTaskViewRadius(classLoader: ClassLoader?, packageName: String): Int {
        val resourcesClass = findClassAnyLoader("android.content.res.Resources", classLoader) ?: return 0
        val targetMethods = resourcesClass.declaredMethods.filter(::isRadiusMethod)
        targetMethods.forEach { method ->
            ModernHookRegistry.installFastMigrating(
                key = "framework:recent-task-radius:${method.toGenericString()}",
                executable = method,
                legacySlot = 0,
                hooker = XposedInterface.Hooker { chain ->
                    val originalResult = chain.proceed()
                    if (!LspConfig.isRecentTaskRadiusEnabledXposed()) return@Hooker originalResult

                    val requestId = chain.getArg(0) as? Int ?: return@Hooker originalResult
                    val resources = chain.thisObject as? Resources ?: return@Hooker originalResult
                    val matchedIds = resolveRecentTaskDimenIds(resources)
                    if (matchedIds.isEmpty() || requestId !in matchedIds) return@Hooker originalResult
                    val recentTaskRadiusDp = LspConfig.getRecentTaskRadiusDpXposed()
                    if (recentTaskRadiusDp == FeatureSliderRules.SYSTEM_DEFAULT.toFloat()) return@Hooker originalResult

                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        recentTaskRadiusDp,
                        resources.displayMetrics
                    ).toInt()
                },
            )
        }
        log("Recent task radius hooks installed in $packageName: methods=${targetMethods.size}")
        return targetMethods.size
    }

    private fun hookFixSmallIcon(method: Method) {
        val key = "native_notify|${method.toGenericString()}"
        ModernHookRegistry.installFastMigrating(
            key = "framework:$key",
            executable = method,
            legacySlot = 0,
            hooker = XposedInterface.Hooker { chain ->
                if (!LspConfig.isNativeNotifyIconEnabledXposed()) {
                    chain.proceed()
                } else {
                    NativeNotifyIconRules.buildSupplementResultForArgsXposed(
                        args = chain.args,
                        returnType = method.returnType,
                    ) ?: defaultResult(method.returnType)
                }
            },
        )
    }

    private fun findClassAnyLoader(className: String, classLoader: ClassLoader?): Class<*>? =
        ModernReflect.findClassInAnyLoader(className, classLoader)

    private fun resolveRecentTaskDimenIds(resources: Resources): Set<Int> {
        val cached = cachedRecentTaskDimenIds
        if (cached.isNotEmpty()) return cached

        val ids = recentTaskDimenNames.mapNotNull { name ->
            val id = resources.getIdentifier(name, "dimen", PACKAGE_LAUNCHER)
            if (id != 0) id else null
        }.toSet()
        if (ids.isNotEmpty()) {
            cachedRecentTaskDimenIds = ids
        }
        return ids
    }

    private fun defaultResult(returnType: Class<*>): Any? {
        return when (returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Character.TYPE -> 0.toChar()
            java.lang.Void.TYPE -> null
            else -> null
        }
    }

    private fun log(message: String) {
        HookLog.i(TAG, message)
    }
}

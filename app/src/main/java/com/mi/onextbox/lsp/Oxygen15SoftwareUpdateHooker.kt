package com.mi.onextbox.lsp

import android.app.Dialog
import android.app.Service
import android.app.job.JobParameters
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Message
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.lang.reflect.Modifier

internal object Oxygen15SoftwareUpdateHooker {
    private const val TAG = "Oxygen15Update"
    private fun enabled(feature: SoftwareUpdateFeature) = SoftwareUpdateSettings.enabledXposed(feature)

    fun hook(pkg: String, loader: ClassLoader, apkPath: String) {
        val ota = pkg == SoftwareUpdateSettings.PACKAGE_NAME
        val targets = runCatching {
            HostDexMetadata.methods(loader, apkPath, "o15-update-$pkg", "semantic-v1") { dex ->
                val found = mutableMapOf<String, Array<Method>>()
                fun resolve(key: String, result: String, args: List<String>, vararg markers: String) {
                    runCatching {
                        val data = dex.findMethod {
                            matcher {
                                usingStrings(markers.toList())
                                returnType = result
                                paramTypes(args)
                            }
                        }.single()
                        val method = data.getMethodInstance(loader)
                        check(Modifier.isStatic(method.modifiers) == (key == "opex"))
                        if (key == "worker" || key == "tasks") {
                            check(method.name == "handleMessage" && Handler::class.java.isAssignableFrom(method.declaringClass))
                        }
                        found[key] = arrayOf(method)
                        found["callers:$key"] = data.callers.mapNotNull {
                            runCatching { it.getMethodInstance(loader) }.getOrNull()
                        }.toTypedArray()
                    }.onFailure {
                        HostDexMetadata.noteResolutionWarning()
                        HookLog.w(TAG, "$key unavailable in $pkg", it)
                    }
                }
                if (ota) {
                    resolve("worker", "void", listOf("android.os.Message"), "MSG_OTA_START_QUERY_UPDATE",
                        "MSG_OTA_START_AUTO_DOWNLOAD , state = ", "MSG_OTA_START_INSTALL")
                    resolve("popup", "void", listOf("android.content.Context"), "There are no overlays right to showNotifyDownloadDialog, so return")
                    resolve("opex", "boolean", emptyList(), "oplus.opex.merge")
                } else {
                    resolve("tasks", "void", listOf("android.os.Message"), "OpexWorkHandler", "handle_id")
                }
                found
            }
        }.onFailure { HookLog.w(TAG, "Unable to resolve obfuscated targets in $pkg", it) }.getOrDefault(emptyMap())
        val prefix = "$TAG:$pkg@${System.identityHashCode(loader)}"
        fun install(name: String, method: Method, hook: (XposedInterface.Chain) -> Any?) {
            ModernHookRegistry.installFast("$prefix:$name", method, XposedInterface.Hooker { hook(it) })
            targets["callers:$name"].orEmpty().forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
        }
        fun target(owner: String, name: String, vararg args: Class<*>) = loader.loadClass(owner).getDeclaredMethod(name, *args)
        fun group(name: String, block: () -> Unit) {
            runCatching(block).onFailure { HookLog.w(TAG, "$name unavailable", it) }
        }

        if (!ota) {
            group("system file checks") {
                install("tasks", targets.getValue("tasks").single()) { chain ->
                    val message = chain.getArg(0) as Message
                    if (message.what == 2 && message.peekData()?.getInt("handle_id") == 10 &&
                        enabled(SoftwareUpdateFeature.BlockSystemFiles)) null else chain.proceed()
                }
            }
            group("system file status") {
                install("fileStatus", target("com.oplusos.sau.opex.db.OpexProvider", "call",
                    String::class.java, String::class.java, Bundle::class.java)) { chain ->
                    val result = chain.proceed() as? Bundle ?: return@install null
                    val status = if (result.containsKey("opexStatus")) result.getInt("opexStatus") else null
                    if (SoftwareUpdateDiscoveryRules.hidesOpexInfo(chain.getArg(0) as? String, status,
                            enabled(SoftwareUpdateFeature.BlockSystemFiles))) Bundle(result).apply {
                        putInt("opexStatus", -1)
                        putString("opexExtraData", "{}")
                    } else result
                }
            }
            return
        }

        group("OTA menu") { SoftwareUpdateHooker.installMenu(loader, prefix, null, ::install, cachedLinksOnly = true) }
        group("automatic downloads") {
            install("job", target("com.oplus.ota.download.AutoDownloadJobService", "onStartJob", JobParameters::class.java)) { chain ->
                if (enabled(SoftwareUpdateFeature.DisableAutoDownload)) false else chain.proceed()
            }
        }
        group("update service actions") {
            install("start", target("com.oplus.ota.service.OTAService", "onStartCommand",
                Intent::class.java, Integer.TYPE, Integer.TYPE)) { chain ->
                val action = (chain.getArg(0) as? Intent)?.action
                if (SoftwareUpdateRules.blocksAction(action, enabled(SoftwareUpdateFeature.DisableAutoDownload),
                        enabled(SoftwareUpdateFeature.DisableNightInstall))) Service.START_NOT_STICKY else chain.proceed()
            }
        }
        group("update worker") {
            install("worker", targets.getValue("worker").single()) { chain ->
                val msg = chain.getArg(0) as Message
                // On 15.2.17, 1001 requests a new version, while 1004 inspects the existing database.
                if (msg.what == 1001 && enabled(SoftwareUpdateFeature.BlockSystemUpdate) &&
                    (chain.thisObject as Handler).sendEmptyMessage(SoftwareUpdateDiscoveryRules.NO_OTA_UPDATE)) return@install null
                // 6001 also advances a manual local installation on this release.
                if (msg.what != 6001 && SoftwareUpdateRules.blocksMessage(msg.what, msg.peekData()?.getBoolean("is_night_install") == true,
                        enabled(SoftwareUpdateFeature.DisableAutoDownload), enabled(SoftwareUpdateFeature.DisableNightInstall))) null
                else chain.proceed()
            }
        }
        group("merged system file query") {
            install("opex", targets.getValue("opex").single()) { chain ->
                if (enabled(SoftwareUpdateFeature.BlockSystemFiles)) false else chain.proceed()
            }
        }
        group("update notification") {
            install("popup", targets.getValue("popup").single()) { chain ->
                if (enabled(SoftwareUpdateFeature.HideUpdatePopup)) null else chain.proceed()
            }
        }
        group("recommendation dialogs") {
            val builder = loader.loadClass("o0.f")
            val create = builder.getDeclaredMethod("a")
            check(Dialog::class.java.isAssignableFrom(create.returnType))
            val contextGetter = builder.getMethod("b")
            val recommendations = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
            // These two prompts are inlined into click handlers. Preserve the click and suppress only the final dialog.
            val title = builder.getDeclaredMethod("Z", CharSequence::class.java)
            install("title", title) { chain ->
                val owner = chain.thisObject!!
                recommendations.remove(owner)
                if (enabled(SoftwareUpdateFeature.HideRecommendations)) {
                    val context = contextGetter.invoke(owner) as Context
                    val text = chain.getArg(0) as? CharSequence
                    if (listOf("notify_auto_download_title", "notify_auto_install_title").any { key ->
                        val id = context.resources.getIdentifier(key, "string", SoftwareUpdateSettings.PACKAGE_NAME)
                        id != 0 && context.getText(id).toString() == text?.toString()
                    }) recommendations.add(owner)
                }
                chain.proceed()
            }
            install("show", builder.getDeclaredMethod("b0")) { chain ->
                if (recommendations.remove(chain.thisObject) && enabled(SoftwareUpdateFeature.HideRecommendations))
                    create.invoke(chain.thisObject) else chain.proceed()
            }
            targets["popup"]?.singleOrNull()?.declaringClass?.declaredMethods?.forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
        }
    }
}

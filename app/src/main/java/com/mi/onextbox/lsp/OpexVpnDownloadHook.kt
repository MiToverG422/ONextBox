package com.mi.onextbox.lsp

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import io.github.libxposed.api.XposedInterface

internal object OpexVpnDownloadHook {
    fun install(loader: ClassLoader) {
        runCatching {
            val info = loader.loadClass("com.android.providers.downloads.a")
            val networkCheck = info.getDeclaredMethod("c")
            val uri = info.getDeclaredMethod("e")
            val owner = info.getField("i")
            val flags = info.getField("F")
            val metered = info.getField("H")
            val roaming = info.getField("G")
            val context = info.getDeclaredField("R").apply { isAccessible = true }
            require(networkCheck.returnType == Int::class.javaPrimitiveType && uri.returnType == Uri::class.java &&
                owner.type == String::class.java && flags.type == Int::class.javaPrimitiveType &&
                metered.type == Boolean::class.javaPrimitiveType && roaming.type == Boolean::class.javaPrimitiveType &&
                context.type == Context::class.java)
            ModernHookRegistry.installFast("OpexVpn@${System.identityHashCode(loader)}", networkCheck, XposedInterface.Hooker { chain ->
                val original = chain.proceed()
                val row = chain.thisObject
                if (original != 6 || owner.get(row) != SoftwareUpdateSettings.SYSTEM_FILES_PACKAGE_NAME ||
                    !SoftwareUpdateSettings.enabledXposed(SoftwareUpdateFeature.VpnSystemFiles)) return@Hooker original
                val allowed = runCatching {
                    val ctx = context.get(row) as Context
                    val cm = ctx.getSystemService(ConnectivityManager::class.java)
                    val network = cm.activeNetwork ?: return@runCatching false
                    val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                        !metered.getBoolean(row) && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                        !roaming.getBoolean(row) && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) return@runCatching false
                    // ConnectivityService reports the VPN and its underlying transports together.
                    val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val cellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    val mask = flags.getInt(row)
                    if ((!wifi && !cellular) || (wifi && mask and 2 == 0) ||
                        (cellular && mask and 1 == 0)) return@runCatching false
                    ctx.contentResolver.query(uri.invoke(row) as Uri, arrayOf("extra"), null, null, null)?.use {
                        it.moveToFirst() && it.getString(it.getColumnIndexOrThrow("extra"))?.startsWith("opex&") == true
                    } == true && cm.activeNetwork == network
                }.getOrDefault(false)
                if (allowed) 1 else original
            })
        }.onFailure { HookLog.w("OpexVpn", "Download network check unavailable", it) }
    }
}

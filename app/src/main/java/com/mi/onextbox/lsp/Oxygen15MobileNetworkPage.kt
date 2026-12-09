package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernReflect
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Stores host preferences and the OEM roaming decision. SIM numbers remain in the host. */
internal class Oxygen15MobileNetworkPage {
    private val numberRows = WeakHashMap<Any, Boolean>()
    private val roaming = WeakHashMap<Any, BooleanArray>()
    private var roamingUpdate: Method? = null
    private var replayingRoaming = false

    fun trackNumber(preference: Any) { numberRows[preference] = true }

    fun trackRoaming(fragment: Any, visible: Boolean, uninstalled: Boolean, hide: Boolean): Boolean {
        if (replayingRoaming) return visible
        roaming[fragment] = booleanArrayOf(visible, uninstalled)
        return visible && !hide
    }

    fun setRoamingUpdate(method: Method) { roamingUpdate = method.apply { isAccessible = true } }

    private fun refreshNumbers() {
        numberRows.keys.toList().forEach { ModernReflect.callMethod(it, "notifyChanged") }
    }

    fun refreshRoaming(hide: Boolean) {
        val update = roamingUpdate ?: return
        replayingRoaming = true
        try {
            roaming.toMap().forEach { (fragment, state) ->
                if (ModernReflect.callMethod(fragment, "getPreferenceScreen") != null)
                    update.invoke(fragment, 1, state[0] && !hide, state[1])
            }
        } finally {
            replayingRoaming = false
        }
    }

    fun install() {
        val owner = "oxygen15:mobile-network"
        HotReloadLifecycle.register(owner, capture = {
            arrayOf(numberRows.keys.toTypedArray(),
                roaming.entries.map { (host, state) -> arrayOf(host, state) }.toTypedArray())
        }, detach = {
            refreshRoaming(false)
            refreshNumbers()
            roaming.clear()
            numberRows.clear()
        }, restore = { saved ->
            val pages = saved as? Array<*>
            (pages?.getOrNull(0) as? Array<*>)?.filterNotNull()?.forEach(::trackNumber)
            (pages?.getOrNull(1) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach {
                val host = it.getOrNull(0) ?: return@forEach
                val state = it.getOrNull(1) as? BooleanArray ?: return@forEach
                if (state.size == 2) roaming[host] = state
            }
        })
        HostPagePreferenceRefresh("$owner:numbers", setOf(LspConfig.KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER), ::refreshNumbers).install()
        HostPagePreferenceRefresh("$owner:roaming", setOf(LspConfig.KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE)) {
            refreshRoaming(LspConfig.isMobileNetworkHideRoamingServiceEnabledXposed())
        }.install()
    }
}

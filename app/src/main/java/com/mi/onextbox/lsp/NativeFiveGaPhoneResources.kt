package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.compat.HotReloadResourceCoordinator
import java.lang.reflect.Constructor
import java.lang.reflect.Executable

/** Only the exact targets previously installed by the native phone adapter may be retired. */
internal object NativeFiveGaPhoneResources {
    const val HOOK_ID = "onextbox.phone.v1:native-five-ga"
    const val DISCOVERY_ID = "onextbox.phone.v1:native-five-ga-discovery"

    fun isLoaderObserver(target: Executable): Boolean =
        (target.declaringClass == ClassLoader::class.java && target.name == "loadClass" ||
            target.declaringClass.name == "dalvik.system.BaseDexClassLoader" && target.name == "findClass") &&
            target.parameterTypes.firstOrNull() == String::class.java

    private val sessionOwners = setOf(
        "com.oplus.internal.telephony.OplusServiceStateTrackerImpl",
        "com.oplus.internal.telephony.OplusServiceStateTrackerImpl\$3",
        "com.oplus.internal.telephony.OplusNetworkManagerImpl",
        "com.android.internal.telephony.DisplayInfoController",
        "com.oplus.internal.telephony.localbus.LocalCarrierConfigManager",
    )
    fun isSessionOwner(name: String) = name in sessionOwners
    fun inactiveTargets(previous: Collection<Executable>): List<Executable> = previous.filter { target ->
        val type = target.declaringClass.name
        if (!isSessionOwner(type)) false else ownsTarget(type, target is Constructor<*>, target.name,
            target.parameterTypes.map { it.name })
    }

    fun ownsTarget(type: String, constructor: Boolean, method: String, parameters: List<String>): Boolean = when (type) {
        "com.oplus.internal.telephony.OplusServiceStateTrackerImpl" -> constructor || when (method) {
            "hasFeature" -> parameters == listOf("java.lang.String", "int")
            "onNrcaInfoChanged" -> parameters == listOf("com.oplus.telephony.RadioNrcaInfo")
            "init5GADateInfo" -> parameters.isEmpty()
            else -> false
        }
        "com.oplus.internal.telephony.OplusServiceStateTrackerImpl\$3" -> constructor || method == "run" && parameters.isEmpty()
        "com.oplus.internal.telephony.OplusNetworkManagerImpl" -> when (method) {
            "hasFeature" -> parameters == listOf("java.lang.String", "int")
            "getDisplayNetworkTypeFor5GA" -> parameters == listOf("int", "int", "int")
            "oplusUpdateTelephonyDisplayInfo" -> parameters == listOf("android.telephony.TelephonyDisplayInfo",
                "com.android.internal.telephony.DisplayInfoController", "com.android.internal.telephony.NetworkTypeController", "int")
            else -> false
        }
        "com.android.internal.telephony.DisplayInfoController" -> method == "updateTelephonyDisplayInfo" && parameters.isEmpty()
        "com.oplus.internal.telephony.localbus.LocalCarrierConfigManager" ->
            method == "handleCarrierConfigChanged" && parameters == listOf("int", "int")
        else -> false
    }

    fun register(
        lifecycle: HotReloadResourceCoordinator,
        loader: () -> ClassLoader?,
        releaseDiscovery: () -> Unit,
        observe: () -> Unit,
        prepareSession: () -> Boolean,
        canTransferSession: () -> Boolean,
        suspendSession: () -> Unit,
        resumeSession: () -> Unit,
    ) {
        lifecycle.registerReplay("phone:native-five-ga-loader", capture = loader, replay = {})
        lifecycle.register("phone:native-five-ga-discovery", detach = releaseDiscovery, resumeAfterRejection = observe)
        lifecycle.register("phone:native-five-ga", canPrepare = prepareSession, canReload = canTransferSession, waitForGesture = true,
            detach = suspendSession, resumeAfterRejection = resumeSession)
    }
}

package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeFiveGaUiSafetyContractTest {
    private val source by lazy {
        listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
            .resolve("com/mi/onextbox/lsp/NativeFiveGaUiHooker.kt").readText()
    }

    @Test fun neverChangesNativeComposeSlotStructureOrReplaysScopes() {
        listOf("startRestartGroup", "endRestartGroup", "updateScope", "composeRevision", "mutableStateOf")
            .forEach { assertFalse("Native composition must own $it", source.contains(it)) }
        assertFalse(source.contains("args[10] ="))
    }

    @Test fun disabledAndSafeModeStartupDoNotInstallPresentationAdapters() {
        val entry = source.substringAfter("fun hook(loader: ClassLoader)").substringBefore("internal class Projection")
        val gated = entry.substringAfter("SystemUiHookActivation.installReversible(")
        assertTrue(gated.contains("NativeFiveGaSettings.getEnabled() && !SafeModeRuntime.blocked"))
        assertTrue(gated.contains("{ Runtime(loader).install() }"))
        assertFalse(entry.substringBefore("SystemUiHookActivation.installReversible(").contains("Runtime(loader)"))
    }

    @Test fun existingCollectorsKeepTheSameVerifiedStateFlowWithoutRetainingModuleLambdas() {
        assertTrue(source.contains("if (stateSink(repo) !== sink)"))
        assertTrue(source.contains("compareAndSet.invoke(sink, current, next)"))
        assertFalse(source.contains("Proxy.newProxyInstance"))
        assertFalse(source.contains("resolvedField.set("))
    }

    @Test fun cleanupOnlyReclaimsOurProjectionOrTheCurrentNativeFallback() {
        data class Model(val key: String)
        val ours = Model("5GA")
        val stock = Model("NR")
        val state = NativeFiveGaUiHooker.Projection()
        assertSame(ours, state.select(stock, stock, true) { ours })
        assertTrue(state.canReplace(ours, stock))
        assertTrue(state.canReplace(Model("NR"), stock))
        assertFalse(state.canReplace(Model("5GA"), stock))
        assertFalse(state.canReplace(Model("LTE"), stock))
    }

    @Test fun nativeFiveGaTakesOverAnEqualModelThenTheModuleCanHandItBackToStock() {
        data class Model(val key: String)
        val state = NativeFiveGaUiHooker.Projection()
        val basic = Model("5G")
        val enhanced = state.select(basic, basic, true) { Model("5GA") }
        val originalFiveGa = Model("5GA")
        assertSame(originalFiveGa, state.select(originalFiveGa, enhanced, false) { error("unexpected allocation") })
        assertTrue(state.showsNative(enhanced, originalFiveGa, true))
        assertFalse(state.showsNative(enhanced, basic, false))
        assertSame(enhanced, state.select(basic, enhanced, true) { Model("5GA") })
        assertTrue(state.canReplace(enhanced, basic))
        assertSame(basic, state.select(basic, enhanced, false) { error("unexpected allocation") })
    }

    @Test fun enablingOnAnIdleSimCanOnlyReadARegisteredRepositoryAndVerifiedStockKey() {
        val seed = source.substringAfter("private fun existingInputs()").substringBefore("private fun stop()")
        assertTrue(seed.contains("getSubIdRepoCache"))
        assertTrue(seed.contains("modelForSub(subscriptions, subId)"))
        assertTrue(seed.contains("lookup.invoke(native) != iconKey.invoke"))
        assertFalse(seed.contains("getOrCreate"))
        assertFalse(seed.contains("collect("))
    }

    @Test fun preservesNativeSharingPolicyAndParentScope() {
        assertFalse(source.contains("WhileSubscribed"))
        assertFalse(source.contains("Eagerly"))
        assertFalse(source.contains("zeroReplay"))
    }
}

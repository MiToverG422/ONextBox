package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** The JVM retry tests cover behavior; these checks bind the Android entry points to that policy. */
class NativeFiveGaLifecycleContractTest {
    private val root = listOf(File("src/main/java/com/mi/onextbox"), File("app/src/main/java/com/mi/onextbox"))
        .first { it.isDirectory }
    private fun source(path: String) = root.resolve(path).readText().replace("\r\n", "\n")

    @Test fun disabledColdStartObservesPreferencesWithoutSearchingOrReplayingPhoneHooks() {
        val phone = source("lsp/NativeFiveGaPhoneHooker.kt")
        val reconcile = phone.substringAfter("private fun reconcile()").substringBefore("private fun attach(")
        assertTrue(reconcile.indexOf("if (!requested())") in 0 until reconcile.indexOf("existingLoader()"))
        assertTrue(reconcile.substringBefore("existingLoader()").contains("current.stop"))
        val handover = phone.substringAfter("if (previous.isNotEmpty())").substringBefore("private fun observe()")
        assertTrue(handover.indexOf("if (requested())") in 0 until handover.indexOf("attach("))
        assertTrue(handover.contains("retireLegacyFirstSlot(it)"))
        assertTrue(handover.contains("HotReloadLifecycle.afterCommit(::observe)"))
        assertFalse(handover.contains("chain.proceed()"))
    }

    @Test fun anEmptyPhonePlanRequiresTheConfigurationListenerAndSuccessfulRegistration() {
        val phone = source("lsp/NativeFiveGaPhoneHooker.kt")
        val plan = phone.substringAfter("fun start()").substringBefore("private fun bindPreferences()")
        assertTrue(plan.indexOf("bindPreferences()") in 0 until plan.indexOf("plan?.acceptEmptyHookSet()"))
        assertTrue(plan.indexOf("plan?.retireLegacyFirstSlot(it)") in 0 until plan.indexOf("plan?.acceptEmptyHookSet()"))
        assertTrue(phone.substringBefore("private class Discovery").contains("ModernHotReloadSession.current?.markFailed()"))
        assertTrue(phone.substringAfter("private fun bindPreferences()").substringBefore("private fun observe()")
            .contains("store.registerOnSharedPreferenceChangeListener(listener)"))
    }

    @Test fun bothPhonePublicationPathsStopBeforePublishingDisabledState() {
        val phone = source("lsp/NativeFiveGaPhoneHooker.kt")
        for (method in listOf("private fun publish()", "private fun publishNow()")) {
            assertTrue(phone.substringAfter(method).trimStart().startsWith("{\n            if (!enabled()) { pausePublication(); return }"))
        }
        assertTrue(phone.contains("NativeFiveGaBridge.pausePublisher(source)"))
    }

    @Test fun disablingRemovesClassObserversAndHighFrequencyHooksBeforeResettingOnTheTracker() {
        val phone = source("lsp/NativeFiveGaPhoneHooker.kt")
        val decision = phone.substringAfter("private fun reconcile()").substringBefore("if (session != null")
        assertTrue(decision.indexOf("stopObservers()") in 0 until decision.indexOf("current.stop"))
        val stop = phone.substringAfter("fun stop(finished:").substringBefore("private fun release(record:")
        assertTrue(stop.indexOf("handles.filterNot { it in timerHandles }") in 0 until stop.indexOf("record.sst.post"))
        assertTrue(stop.contains("release(record)"))
    }

    @Test fun cleanupUsesItsExistingClientAndCannotAcquireAnotherProvider() {
        val bridge = source("lsp/NativeFiveGaBridge.kt")
        val discovery = bridge.substringAfter("private class Discovery(").substringBefore("private fun discover(")
        assertTrue(discovery.contains("client.call(cleanupMethod"))
        assertFalse(discovery.contains("contentResolver"))
        assertEquals(1, Regex("acquireUnstableContentProviderClient").findAll(bridge).count())
        assertTrue(bridge.contains("NativeFiveGaConnectionRetry("))
        assertTrue(bridge.contains("removeOnCancelPolicy = true"))
        assertTrue(bridge.contains("healthTimer?.cancel(false)"))
    }

    @Test fun settingsAndSystemUiStopTheirSubscriptionsWhenTheFeatureIsDisabled() {
        val rows = source("ui/screens/NativeFiveGaSettingsRows.kt")
        assertTrue(rows.contains("DisposableEffect(app, enabled, saving)"))
        assertTrue(rows.contains("if (enabled && !saving) NativeFiveGaBridge.subscribe"))
        val ui = source("lsp/NativeFiveGaUiHooker.kt")
        val update = ui.substringAfter("private fun updateSubscription()").substringBefore("private fun refresh()")
        assertTrue(update.contains("if (!enabled())"))
        assertTrue(update.contains("previous?.close()"))
        assertTrue(update.contains("snapshot = null"))
        assertTrue(ui.substringAfter("private fun refreshNow()").trimStart().startsWith("{\n            updateSubscription()"))
    }
}

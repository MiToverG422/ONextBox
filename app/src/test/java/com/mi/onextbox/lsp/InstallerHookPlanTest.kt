package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class InstallerHookPlanTest {
    private val settings = InstallerCleanupSettings

    private fun groups(host: String, vararg enabled: String) =
        InstallerHookPlan.forPackage(host).filterKeys { key ->
            settings.inherited(key) { name, fallback -> name in enabled || fallback }
        }.values.flatten()

    @Test fun installerScopeAloneAndUnrelatedPreferencesLeaveNativeDialogUntouched() {
        assertEquals(settings.packageKeys, InstallerHookPlan.forPackage(settings.PACKAGE_INSTALLER).keys)
        assertTrue(groups(settings.PACKAGE_INSTALLER).isEmpty())
        val unrelated = settings.appKeys + settings.legacyKeys + settings.STDSP_ALLOW_INSTALL
        assertTrue(groups(settings.PACKAGE_INSTALLER, *unrelated.toTypedArray()).isEmpty())
        assertTrue(groups("com.android.systemui", settings.NATIVE_UI).isEmpty())
        assertEquals(listOf("native"), groups(settings.PACKAGE_INSTALLER, settings.NATIVE_UI))
        assertTrue(groups(settings.APP_DETAIL, settings.NATIVE_UI).isEmpty())
    }

    @Test fun detailWalksOnlyTheSelectedGroupsWithoutDuplicateOwners() {
        val plan = InstallerHookPlan.forPackage(settings.APP_DETAIL)
        assertEquals(settings.appKeys, plan.keys)
        val all = plan.values.flatten()
        assertEquals(all.size, all.distinct().size)
        assertTrue(groups(settings.APP_DETAIL).isEmpty())
        assertEquals(listOf("collection-notice"), groups(settings.APP_DETAIL, settings.APP_HIDE_COLLECTION_NOTICE))
        assertEquals(setOf("network", "fast-prepare"), groups(settings.APP_DETAIL, settings.APP_BLOCK_NETWORK).toSet())
        assertEquals(setOf("scan-card", "route", "plain"), groups(settings.APP_DETAIL, settings.SKIP_SCAN).toSet())
        assertEquals(setOf("market-card", "recommend", "cancel", "risk-ad"),
            groups(settings.APP_DETAIL, settings.REMOVE_ADS).toSet())
    }

    @Test fun handoffDoesNotRetireDeoptimizationCallersOrUnknownSlots() {
        val targets = (0..6).toList()
        fun old(name: String) = InstallerHookPlan.previousBindings(name, targets)
        assertEquals(listOf(0, 3), old("native"))
        assertEquals(targets, old("network"))
        for (name in listOf("market-card", "plain", "cancel")) assertEquals(targets.take(2), old(name))
        assertEquals(targets.take(3), old("recommend"))
        for (name in listOf("risk-ad", "fast-prepare", "scan-card", "route", "collection-notice"))
            assertEquals(targets.take(1), old(name))
        assertTrue(old("unknown").isEmpty())
        assertTrue(InstallerHookPlan.previousBindings("native", emptyList<Int>()).isEmpty())
        assertFalse(InstallerHookPlan.legacyNativeTarget(javaClass.getDeclaredMethod(
            "installerScopeAloneAndUnrelatedPreferencesLeaveNativeDialogUntouched")))
    }
}

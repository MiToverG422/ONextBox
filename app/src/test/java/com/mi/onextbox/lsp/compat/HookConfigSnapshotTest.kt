package com.mi.onextbox.lsp.compat

import android.content.SharedPreferences
import com.mi.onextbox.lsp.SystemAdaptationVersion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HookConfigSnapshotTest {
    private val stores = mutableListOf<FakePreferences>()

    private val snapshot = HookConfigSnapshot

    @Test fun desktopIconsKeepExactLegacyPixelsUntilTheNewScaleIsEdited() {
        val preferences = store(ready = true)
        preferences.data["launcher_icon_size_percent"] = 62
        assertTrue(snapshot.attach(preferences))
        assertEquals(64, com.mi.onextbox.lsp.SystemCustomizationSettings.desktopIconPixels(104))
        preferences.putAndNotify("launcher_icon_size_adjustment", -61)
        assertEquals(65, com.mi.onextbox.lsp.SystemCustomizationSettings.desktopIconPixels(104))
        assertEquals(62, preferences.data["launcher_icon_size_percent"])
    }

    @Test fun activationCanWinTheListenerRaceWithoutPublishingStalePredicatesOrReadingTwice() {
        val store = store(ready = true, enabled = false)
        store.data[MODERN_PREFERENCES_REVISION_KEY] = 1L
        assertTrue(snapshot.attach(store))
        val reads = store.allReads
        store.data.putAll(mapOf("enabled" to true, MODERN_PREFERENCES_REVISION_KEY to 2L))
        assertEquals(true, snapshot.activationValues(store)?.get("enabled"))
        assertEquals(true, snapshot.boolean("enabled", false))
        store.notifyChanged("enabled")
        store.notifyChanged(MODERN_PREFERENCES_REVISION_KEY)
        assertEquals(true, snapshot.activationValues(store)?.get("enabled"))
        assertEquals(reads + 1, store.allReads)
        assertTrue(snapshot.detach())
        assertNull(snapshot.activationValues(store))
    }

    @Test fun onePublicationRefreshesTheWholeSnapshotOnlyOnce() {
        val preferences = store(ready = true, enabled = false)
        preferences.data[MODERN_PREFERENCES_REVISION_KEY] = 1L
        assertTrue(snapshot.attach(preferences))
        val before = preferences.allReads
        preferences.data.putAll(mapOf("enabled" to true, "another" to 7, MODERN_PREFERENCES_REVISION_KEY to 2L))
        preferences.notifyChanged("enabled")
        assertTrue(snapshot.boolean("enabled", false)!!)
        assertEquals(7, snapshot.int("another", 0))
        preferences.notifyChanged("another")
        preferences.notifyChanged(MODERN_PREFERENCES_REVISION_KEY)
        assertEquals(before + 1, preferences.allReads)
        assertEquals(-1L, snapshot.long(MODERN_PREFERENCES_REVISION_KEY, -1L))
    }

    @Test fun aFailedPublicationReadIsRetriedByTheNextCallback() {
        val preferences = store(ready = true, enabled = false)
        preferences.data[MODERN_PREFERENCES_REVISION_KEY] = 1L
        assertTrue(snapshot.attach(preferences))
        preferences.data[MODERN_PREFERENCES_REVISION_KEY] = 2L
        preferences.data["enabled"] = true
        preferences.failRead = true
        preferences.notifyChanged("enabled")
        assertFalse(snapshot.boolean("enabled", true)!!)
        preferences.failRead = false
        preferences.notifyChanged(MODERN_PREFERENCES_REVISION_KEY)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Before
    fun resetBeforeTest() {
        clearSnapshot()
    }

    @After
    fun resetAfterTest() {
        stores.forEach { it.failUnregister = false }
        clearSnapshot()
    }

    @Test
    fun successfulRegistrationMakesSnapshotListeningAndUpdatesLiveValues() {
        val preferences = store(ready = true, enabled = false)

        assertTrue(snapshot.attach(preferences))
        assertTrue(snapshot.isListening)
        assertTrue(snapshot.isAvailable)
        assertFalse(snapshot.boolean("enabled", true)!!)
        assertEquals(1, preferences.registerCalls)
        assertEquals(1, preferences.listeners.size)

        preferences.putAndNotify("enabled", true)

        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun registrationFailureKeepsReadableFallbackButDoesNotReportListening() {
        val preferences = store(ready = true, enabled = true).apply { failRegister = true }

        assertFalse(snapshot.attach(preferences))

        assertFalse(snapshot.isListening)
        assertTrue(snapshot.isAvailable)
        assertTrue(snapshot.boolean("enabled", false)!!)
        assertTrue(preferences.listeners.isEmpty())
        assertEquals(1, preferences.registerCalls)

        preferences.failRegister = false
        assertTrue(snapshot.attach(preferences))
        assertTrue(snapshot.isListening)
        assertEquals(2, preferences.registerCalls)
    }

    @Test
    fun reattachingSameStoreRefreshesWithoutDuplicatingListener() {
        val preferences = store(ready = true, enabled = false)
        assertTrue(snapshot.attach(preferences))
        preferences.data["enabled"] = true

        assertTrue(snapshot.attach(preferences))

        assertEquals(1, preferences.registerCalls)
        assertEquals(0, preferences.unregisterCalls)
        assertEquals(1, preferences.listeners.size)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun switchingStoresUnregistersPreviousListenerBeforeRegisteringNewOne() {
        val order = mutableListOf<String>()
        val old = store(ready = true, enabled = false).apply {
            onUnregister = { order += "unregister old" }
        }
        val replacement = store(ready = true, enabled = true).apply {
            onRegister = { order += "register new" }
        }
        assertTrue(snapshot.attach(old))

        assertTrue(snapshot.attach(replacement))

        assertEquals(listOf("unregister old", "register new"), order)
        assertTrue(old.listeners.isEmpty())
        assertEquals(1, replacement.listeners.size)
        assertTrue(snapshot.isListening)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun failedOldListenerRemovalRejectsSwitchAndPreservesExistingSubscription() {
        val old = store(ready = true, enabled = false)
        val replacement = store(ready = true, enabled = true)
        assertTrue(snapshot.attach(old))
        old.failUnregister = true

        assertFalse(snapshot.attach(replacement))

        assertTrue(snapshot.isListening)
        assertFalse(snapshot.boolean("enabled", true)!!)
        assertEquals(1, old.listeners.size)
        assertEquals(0, replacement.registerCalls)
        old.putAndNotify("enabled", true)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun newListenerRegistrationFailureDoesNotClaimStoreIsAttached() {
        val old = store(ready = true, enabled = false)
        val replacement = store(ready = true, enabled = true).apply { failRegister = true }
        assertTrue(snapshot.attach(old))

        assertFalse(snapshot.attach(replacement))

        assertTrue(old.listeners.isEmpty())
        assertTrue(replacement.listeners.isEmpty())
        assertFalse(snapshot.isListening)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun postRegistrationRefreshCatchesAnUpdateDuringAttach() {
        val preferences = store(ready = true, enabled = false).apply {
            onRegister = { putAndNotify("enabled", true) }
        }

        assertTrue(snapshot.attach(preferences))

        assertTrue(snapshot.isListening)
        assertTrue(snapshot.boolean("enabled", false)!!)
        assertEquals(2, preferences.allReads)
    }

    @Test
    fun delayedOldCallbackCannotOverwriteNewSnapshot() {
        val old = store(ready = true, enabled = false)
        val replacement = store(ready = true, enabled = true)
        assertTrue(snapshot.attach(old))
        val delayedCallback = old.listeners.single()
        assertTrue(snapshot.attach(replacement))

        delayedCallback.onSharedPreferenceChanged(old, "enabled")

        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun detachFailureRemainsTrackedAndCanBeRetried() {
        val preferences = store(ready = true, enabled = true)
        assertTrue(snapshot.attach(preferences))
        preferences.failUnregister = true

        assertFalse(snapshot.detach())
        assertTrue(snapshot.isListening)
        assertEquals(1, preferences.listeners.size)

        preferences.failUnregister = false
        assertTrue(snapshot.detach())
        assertFalse(snapshot.isListening)
        assertTrue(preferences.listeners.isEmpty())
        assertTrue(snapshot.isAvailable)
        assertTrue(snapshot.boolean("enabled", false)!!)
        assertTrue(snapshot.detach())
        assertEquals(2, preferences.unregisterCalls)
    }

    @Test
    fun detachedSnapshotIsRetainedAndIgnoresQueuedCallbacks() {
        val preferences = store(ready = true, enabled = true)
        assertTrue(snapshot.attach(preferences))
        val delayedCallback = preferences.listeners.single()
        assertTrue(snapshot.detach())
        preferences.data["enabled"] = false

        delayedCallback.onSharedPreferenceChanged(preferences, "enabled")

        assertFalse(snapshot.isListening)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun missingReadyMarkerKeepsLegacyFallbackUntilSyncArrives() {
        val preferences = store(ready = false, enabled = true)

        assertTrue(snapshot.attach(preferences))
        assertTrue(snapshot.isListening)
        assertFalse(snapshot.isAvailable)
        assertNull(snapshot.boolean("enabled", false))

        preferences.putAndNotify(MODERN_PREFERENCES_READY_KEY, true)

        assertTrue(snapshot.isAvailable)
        assertTrue(snapshot.boolean("enabled", false)!!)
    }

    @Test
    fun aReadyEmptySnapshotUsesDefaultsAndFiltersTheInternalMarker() {
        val preferences = store(ready = true)

        assertTrue(snapshot.attach(preferences))

        assertTrue(snapshot.isAvailable)
        assertFalse(snapshot.boolean("missing", false)!!)
        assertFalse(snapshot.boolean(MODERN_PREFERENCES_READY_KEY, false)!!)
    }

    @Test
    fun percentageAttributesUpdateIndependentlyAndResetColorToNative() {
        val settings = com.mi.onextbox.lsp.QsSliderPercentageSettings
        val preferences = store(ready = true)
        assertTrue(snapshot.attach(preferences))
        assertNull(settings.configurationTokenXposed())
        preferences.putAndNotify(settings.ENABLED, true)
        val originalToken = settings.configurationTokenXposed()
        assertTrue(originalToken != null)
        // Corner settings remain off; percentage rendering has its own refresh token.
        assertNull(com.mi.onextbox.lsp.QsTileCornerSettings.configurationTokenXposed())
        preferences.putAndNotify(settings.COLOR, 0xFFFFFFFFL)
        assertEquals(0xFFFFFFFFL, settings.stateXposed().color)
        assertTrue(originalToken != settings.configurationTokenXposed())
        preferences.putAndNotify(settings.SIZE, 28)
        assertEquals(22, settings.stateXposed().sizeSp)
        assertEquals(10, settings.stateXposed().offset)
        preferences.putAndNotify(settings.OFFSET, 100)
        assertEquals(100, settings.stateXposed().offset)
        preferences.putAndNotify(settings.COLOR, null)
        assertNull(settings.stateXposed().color)
        preferences.putAndNotify(settings.ENABLED, false)
        assertNull(settings.configurationTokenXposed())
        assertEquals(22, settings.stateXposed().sizeSp)
        assertEquals(100, settings.stateXposed().offset)
    }

    @Test
    fun sideVolumeAndControlCenterPercentagesKeepIndependentSwitchesAndAttributes() {
        val side = com.mi.onextbox.lsp.SideVolumePercentageSettings
        val qs = com.mi.onextbox.lsp.QsSliderPercentageSettings
        val preferences = store(ready = true)
        assertTrue(snapshot.attach(preferences))
        assertEquals(com.mi.onextbox.lsp.QsSliderPercentageSettings.State(), side.stateXposed())
        assertTrue(side.keys.intersect(qs.keys).isEmpty())
        preferences.putAndNotify(side.ENABLED, true)
        preferences.putAndNotify(side.SIZE, 17)
        preferences.putAndNotify(side.COLOR, 0xFF36D167L)
        preferences.putAndNotify(side.OFFSET, 25)
        assertTrue(side.stateXposed().enabled)
        assertFalse(qs.stateXposed().enabled)
        assertEquals(11, qs.stateXposed().sizeSp)
        assertNull(qs.stateXposed().color)
        assertEquals(10, qs.stateXposed().offset)
        val originalToken = side.configurationTokenXposed()
        preferences.putAndNotify(qs.ENABLED, true)
        preferences.putAndNotify(qs.SIZE, 22)
        preferences.putAndNotify(qs.COLOR, 0xFFFFFFFFL)
        assertEquals(originalToken, side.configurationTokenXposed())
        preferences.putAndNotify(side.ENABLED, false)
        assertNull(side.configurationTokenXposed())
        assertTrue(qs.stateXposed().enabled)
        assertEquals(17, side.stateXposed().sizeSp)
        preferences.putAndNotify(side.COLOR, null)
        assertNull(side.stateXposed().color)
        assertEquals(0xFFFFFFFFL, qs.stateXposed().color)
    }

    @Test
    fun sideVolumeAppearanceUpdatesAndDefaultsStayIndependentOfPercentage() {
        val appearance = com.mi.onextbox.lsp.SideVolumeAppearanceSettings
        val percentage = com.mi.onextbox.lsp.SideVolumePercentageSettings
        val preferences = store(ready = true)
        assertTrue(snapshot.attach(preferences))
        assertNull(appearance.configurationTokenXposed())
        assertNull(percentage.configurationTokenXposed())
        preferences.putAndNotify(appearance.KEEP_WIDE, true)
        assertTrue(appearance.enabledXposed())
        assertTrue(appearance.configurationTokenXposed() != null)
        preferences.putAndNotify(percentage.ENABLED, true)
        assertTrue(appearance.enabledXposed())
        preferences.putAndNotify(appearance.KEEP_WIDE, false)
        assertNull(appearance.configurationTokenXposed())
        assertTrue(percentage.stateXposed().enabled)
    }

    @Test
    fun percentageDefaultsAndClampsSurviveMissingAndInvalidStoredNumbers() {
        val settings = com.mi.onextbox.lsp.QsSliderPercentageSettings
        assertEquals(com.mi.onextbox.lsp.QsSliderPercentageSettings.State(), settings.stateXposed())
        val preferences = store(ready = true)
        assertTrue(snapshot.attach(preferences))
        assertNull(snapshot.long(settings.COLOR))
        preferences.putAndNotify(settings.COLOR, 0L)
        assertEquals(0L, snapshot.long(settings.COLOR))
        preferences.putAndNotify(settings.SIZE, -100)
        preferences.putAndNotify(settings.OFFSET, 200)
        assertEquals(5, settings.stateXposed().sizeSp)
        assertEquals(100, settings.stateXposed().offset)
    }

    @Test
    fun transientReadFailureDoesNotDiscardLastValidSnapshot() {
        val preferences = store(ready = true, enabled = true)
        assertTrue(snapshot.attach(preferences))
        preferences.failRead = true

        preferences.putAndNotify("enabled", false)

        assertTrue(snapshot.isListening)
        assertTrue(snapshot.isAvailable)
        assertTrue(snapshot.boolean("enabled", false)!!)

        preferences.failRead = false
        preferences.notifyChanged("enabled")
        assertFalse(snapshot.boolean("enabled", true)!!)
    }

    @Test
    fun legacyProfilePreferencesCannotOverrideDetectedVersionOrChangeSavedFeatureChoices() {
        val preferences = store(ready = true, enabled = true)
        preferences.data["developer_allow_hyperos3"] = true
        preferences.data["system_adaptation_version"] = 4
        preferences.data["disabled"] = false
        preferences.data["recent_task_radius_dp"] = 24
        for (detectedVersion in SystemAdaptationVersion.entries) {
            val snapshot = HookPreferenceSnapshot { detectedVersion }
            try {
                assertTrue(snapshot.attach(preferences))
                for (legacyVersion in listOf(null, 0, 1, 1L, 2, 3, 4, -1, Int.MAX_VALUE, "1")) {
                    preferences.putAndNotify("system_adaptation_version", legacyVersion)
                    assertEquals(detectedVersion, snapshot.adaptationVersion())
                    assertEquals(detectedVersion == SystemAdaptationVersion.ColorOs17,
                        snapshot.boolean("enabled", false))
                    assertFalse(snapshot.boolean("disabled", true)!!)
                    assertEquals(if (detectedVersion == SystemAdaptationVersion.ColorOs17) 24 else 0,
                        snapshot.int("recent_task_radius_dp", 0))
                    assertEquals(24, preferences.data["recent_task_radius_dp"])
                    assertEquals(true, preferences.data["enabled"])
                    assertEquals(false, preferences.data["disabled"])
                    assertEquals(legacyVersion, preferences.data["system_adaptation_version"])
                }
                preferences.putAndNotify("developer_allow_hyperos3", false)
                assertEquals(detectedVersion, snapshot.adaptationVersion())
            } finally {
                assertTrue(snapshot.detach())
            }
        }
    }

    @Test
    fun unrecognizedProfileCannotReadOrOverwriteConfiguredValues() {
        val preferences = store(ready = true, enabled = true)
        preferences.data["recent_task_radius_dp"] = 24
        preferences.data["example"] = "saved"
        preferences.data["assistant_gesture_circle_enabled"] = true
        val unsupported = HookPreferenceSnapshot { SystemAdaptationVersion.Unsupported }
        try {
            assertTrue(unsupported.attach(preferences))
            assertFalse(unsupported.boolean("enabled", true)!!)
            assertEquals(0, unsupported.int("recent_task_radius_dp", 0))
            assertEquals("none", unsupported.string("example", "none"))
            assertTrue(snapshot.attach(preferences))
            assertTrue(snapshot.boolean("enabled", false)!!)
            assertFalse(snapshot.boolean("assistant_gesture_circle_enabled", true)!!)
            assertEquals(24, snapshot.int("recent_task_radius_dp", 0))
            assertEquals("saved", snapshot.string("example", "none"))
        } finally {
            unsupported.detach()
        }
    }

    private fun store(ready: Boolean, enabled: Boolean? = null): FakePreferences =
        FakePreferences().also { preferences ->
            preferences.data[MODERN_PREFERENCES_READY_KEY] = ready
            enabled?.let { preferences.data["enabled"] = it }
            stores += preferences
        }

    private fun clearSnapshot() {
        check(snapshot.detach())
        check(snapshot.attach(FakePreferences()))
        check(snapshot.detach())
    }

    /** Pure JVM store: no Android Context, editor implementation, or stub method is invoked. */
    private class FakePreferences : SharedPreferences {
        val data = mutableMapOf<String, Any?>()
        val listeners = linkedSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()
        var registerCalls = 0
        var unregisterCalls = 0
        var allReads = 0
        var failRegister = false
        var failUnregister = false
        var failRead = false
        var onRegister: (() -> Unit)? = null
        var onUnregister: (() -> Unit)? = null

        fun putAndNotify(key: String, value: Any?) {
            data[key] = value
            notifyChanged(key)
        }

        fun notifyChanged(key: String) {
            listeners.toList().forEach { it.onSharedPreferenceChanged(this, key) }
        }

        override fun getAll(): MutableMap<String, *> {
            allReads++
            check(!failRead) { "Read failed" }
            return data.toMutableMap()
        }

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {
            registerCalls++
            check(!failRegister) { "Registration failed" }
            listeners += listener
            onRegister?.invoke()
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {
            unregisterCalls++
            check(!failUnregister) { "Unregistration failed" }
            listeners -= listener
            onUnregister?.invoke()
        }

        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() ?: defValues
        override fun edit(): SharedPreferences.Editor = error("The snapshot reader does not edit preferences")
    }
}

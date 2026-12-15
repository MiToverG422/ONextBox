package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SystemUiInactiveHooksContractTest {
    private fun source(name: String) = File("src/main/java/com/mi/onextbox/lsp/$name.kt").readText()

    @Test fun disabledRenderingGroupsWaitForPreferencesBeforeInstallingHooks() {
        val activation = source("SystemUiHookActivation")
        assertTrue(activation.contains("if (hadHooks || (!HotReloadLifecycle.isStaging && enabled()))"))
        assertTrue(activation.contains("HotReloadLifecycle.hasRestoredState(stateKey)"))
        assertTrue(activation.contains("capture = { observer.installed }"))
        assertTrue(activation.contains("HotReloadLifecycle.afterCommit(observer::observe)"))
        assertTrue(activation.contains("resumeAfterRejection = observer::observe"))
        assertTrue(activation.contains("HookConfigSnapshot.isAvailable && AdaptationHookGate.isBoundProfileActive()"))
        assertTrue(activation.contains("if (desired && !installed) install(late = true)"))
        assertTrue(activation.contains("if (!desired && reversible && installed)"))
        assertTrue(activation.contains("if (!refreshPosted) refreshPosted = main.post(refresh)"))
        val groups = mapOf(
            "CouiDividerHooker" to "CouiDividerSettings::enabledXposed",
            "QsTileCornerHooker" to "QsTileCornerSettings::enabledXposed",
            "QsSliderPercentageHooker" to "QsSliderPercentageSettings::enabledXposed",
            "SoftLightGlassHooker" to "SoftLightGlassSettings.enabledXposed()",
        )
        groups.forEach { (hook, preference) ->
            assertTrue(hook, source(hook).substringAfter("SystemUiHookActivation.installReversible(", "").contains(preference))
        }
    }

    @Test fun auxiliarySystemUiPackagesUseTheSameCouiGateAsTheMainPackage() {
        val entry = source("OosLspModuleEntry")
        assertTrue(entry.contains("val hostProcess = processName.substringBefore(':')"))
        assertTrue(entry.contains("CouiDividerHooker.hook(packageName, classLoader, target.sourceDir, systemUi = hostProcess == PACKAGE_SYSTEM_UI)"))
        val divider = source("CouiDividerHooker")
        assertTrue(divider.contains("registered.add(\"\$state:views\")"))
        assertTrue(divider.substringAfter("SystemUiHookActivation.installReversible(").contains("CouiDividerViewHooker.hook(loader, late)"))
        assertTrue(divider.contains("activation.run { resolved.forEach(::install) }"))
        assertTrue(divider.contains("HotReloadLifecycle.registerReplay("))
        assertTrue(source("CouiDividerViewHooker").contains("SystemUiWindowViews.find(loader, ::isExistingDivider)"))
    }

    @Test fun remainingNotificationAndKeyguardHooksAreInstalledOnlyWhenNeeded() {
        val groups = mapOf(
            "FluidCloudMaterialHooker" to "LspConfig.KEY_FLUID_CLOUD_MATERIAL",
            "RotationSuggestionHooker" to "RotationSuggestionSettings::enabledXposed",
            "SideVolumeAppearanceHooker" to "SideVolumeAppearanceSettings::enabledXposed",
            "HideNotificationClearHooker" to "HideNotificationClearSettings::enabledXposed",
            "NotificationClearButtonHooker" to "LspConfig.isRoundNotificationClearButtonEnabledXposed()",
            "PowerIndicatorHooker" to "PowerIndicatorSettings.ENABLED",
            "RetainLockscreenNotificationsHooker" to "RetainLockscreenNotificationsSettings::enabledXposed",
            "StatusBarScrollToTopHooker" to "::doubleTapEnabled",
            "PasswordEmergencyHooker" to "::enabled",
            "PinShuffleInputHooker" to "::enabled",
            "PinSwipeInputHooker" to "::enabled",
        )
        groups.forEach { (hook, preference) ->
            val entry = source(hook).substringAfter("SystemUiHookActivation.installReversible(", "").substringBefore("\n    private fun")
            assertTrue(hook, entry.contains(preference))
        }
        val fluid = source("FluidCloudMaterialHooker")
        assertTrue(fluid.contains("materialOwner?.run { installPlugin(loader) }"))
        assertTrue(fluid.contains("pluginLoaders.forEach(::installPlugin)"))
        assertTrue(source("PowerIndicatorHooker").contains("if (enabled()) roots.toList().forEach(::bind) else detachOwners()"))
    }

    @Test fun lateActivationDiscoversExistingTilesSlidersAndNativeMaterials() {
        assertTrue(source("QsTileCornerHooker").contains("SystemUiWindowViews.find(loader) { it.javaClass.name == QS_ROOT }"))
        assertTrue(source("QsControlCenterSliderCorners").contains("if (late) SystemUiWindowViews.find(loader)"))
        assertTrue(source("QsSliderPercentageHooker").contains("if (late) SystemUiWindowViews.find(loader)"))
        val glass = source("SoftLightGlassHooker")
        assertTrue(glass.contains("adoptExistingShaders = late ||"))
        assertTrue(glass.contains("firstDraw && adoptExistingShaders && upgradeExistingDrawable != null"))
        assertTrue(glass.contains("nativePrograms.keys.toTypedArray(), adoptExistingShaders"))
    }

    @Test fun disabledGlassCompilesTheNativeSourceAndKeepsItsBindingsForActivation() {
        val hook = source("SoftLightGlassHooker")
        assertTrue(hook.contains("if (!active() || host() == null || buffer.isEmpty())"))
        assertTrue(hook.contains("SoftLightGlassSettings.Profile(packageName).anyScene"))
        assertTrue(hook.contains("if (adopt) HotReloadLifecycle.afterCommit"))
        val constructor = hook.substringAfter("install(\"program\", ctor").substringBefore("val cache =")
        assertTrue(constructor.contains("marker != null && !active()"))
        assertTrue(constructor.contains("useNative -> input.substring(marker.length)"))
        assertTrue(constructor.contains("let(::rememberNative)"))

        val cache = hook.substringAfter("install(\"cached:").substringBefore("val factory =")
        assertTrue(cache.contains("marker != null && !active()"))
        assertTrue(cache.contains("args[0] = source.substring(marker.length)"))
        assertTrue(cache.contains("if (it is RuntimeShader) rememberNative(it)"))
        assertTrue(hook.contains("shader in programs || shader in nativePrograms"))
        assertTrue(hook.contains("result !in programs && result !in nativePrograms"))
    }

    @Test fun inactiveQsObserversKeepCandidatesWithoutRequestingFrames() {
        val observer = source("QsCornerViewObservers")
        assertTrue(observer.contains("if (!listening && configurationToken(view) != null)"))
        assertTrue(Regex("""fun markDirty\(\) \{\s+if \(!listening\) return""").containsMatchIn(observer))
        assertTrue(observer.contains("if (!enabled) dispose()"))
        assertTrue(observer.contains("settingsKeys + setOf(SafeModePolicy.MANUAL, SafeModePolicy.AUTOMATIC)"))
        assertTrue(observer.contains("resumeAfterRejection = ::activate"))
        assertTrue(observer.contains("listening && configurationToken(view) == null"))
        assertTrue(observer.contains("if (active && !HotReloadLifecycle.isStaging) guard.attach()"))
        val hierarchy = source("QsCornerHierarchyObservers")
        assertTrue(hierarchy.contains("if (enabled) guard.attach() else guard.dispose()"))
        assertTrue(source("QsTileCornerHooker").contains("onRefresh = { hierarchy?.refresh() }"))
    }

    @Test fun panelUpgradeGetterReleasesTheRenderThreadAfterMigration() {
        val glass = source("SoftLightGlassHooker")
        val getters = glass.substringAfter("fun installGetter(getter: Method)").substringBefore("if (panel) synchronized(lock)")
        assertTrue(getters.contains("SystemUiHookActivation.installReversible(state"))
        assertTrue(getters.contains("active() && (hasLegacyPrograms || adoptExistingShaders)"))
        assertTrue(getters.contains("legacyTarget = { it in getters }"))
        assertTrue(getters.contains("installFastMigrating(\"\$STATE:\$id\", getter, 0, callback)"))
        assertTrue(glass.contains("panelGetterStates.forEach(SystemUiHookActivation::recheck)"))
    }

    @Test fun networkSpeedSchedulesExistingViewRefreshAfterHookReplacement() {
        val hook = source("NetworkSpeedHooker")
        assertTrue(hook.contains("installRefreshInterval(loader)"))
        assertTrue(hook.contains("SystemUiHookActivation.installReversible(APPEARANCE, appearanceKeys"))
        assertTrue(hook.contains("HotReloadLifecycle.afterCommit(::observe)"))
        assertTrue(hook.contains("resumeAfterRejection = ::observe"))
        assertTrue(hook.contains("SystemUiWindowViews.find(loader, type::isInstance)"))
        val visibility = source("NetworkSpeedVisibility")
        assertTrue(visibility.indexOf("if (state == null || !settings.hideLowSpeed)") <
            visibility.indexOf("visible.invoke(state)"))
    }

    @Test fun nativeStatusBarAndSecondsHooksUseIndependentReversibleGates() {
        val layout = source("StatusBarLayoutHooker")
        assertTrue(layout.contains("StatusBarLayoutSettings::orderEnabledXposed"))
        assertTrue(layout.contains("status-bar:insets\", keys, { insets.current().active }"))
        assertTrue(layout.contains("HotReloadLifecycle.afterCommit(::observe)"))
        assertTrue(layout.contains("resumeAfterRejection = ::observe"))
        val seconds = source("PermanentClockSecondsHooker")
        assertTrue(seconds.contains("clock-seconds:permanent\", setOf(ENABLED), ::enabled"))
        assertTrue(seconds.contains("canReload = { pendingToggles.get() == 0 }"))
        val lock = source("ClockSecondsLockHooker")
        assertTrue(lock.contains("setOf(PermanentClockSecondsHooker.ENABLED, ClockPeriodSettings.LOCK_SECONDS)"))
        assertTrue(lock.contains("ClockPeriodSettings::secondsLockedXposed"))
    }

    @Test fun clockHooksOnlyRefreshLiveViewsAfterCommitAndRearmAfterRejection() {
        listOf("ClockPeriodHooker", "ClockSpacingHooker", "ClockTabularDigitsHooker").forEach { name ->
            val hook = source(name)
            assertTrue(name, hook.contains("SystemUiHookActivation.installReversible("))
            assertTrue(name, hook.contains("HotReloadLifecycle.afterCommit(::scheduleRefresh)"))
            assertTrue(name, hook.contains("resumeAfterRejection = ::scheduleRefresh"))
        }
    }

    @Test fun appearanceDiscoveryAndAnimationPreparationAreTriggeredByPreferences() {
        val hook = source("SystemUiAppearanceHooker")
        assertTrue(hook.contains("SystemUiHookActivation.installReversible("))
        assertTrue(hook.contains("NotificationHeader(setOf(Option.HideSettings.key))"))
        assertTrue(hook.contains("if (group == Group.NotificationCorners) Reflect.findClassIfExists"))
        assertTrue(hook.contains("corners?.prepareAnimations()"))
        assertTrue(hook.contains("SystemUiWindowViews.find(loader, ::matches)"))
        assertTrue(hook.contains("if (!group.enabled()) return@installFastMigrating result"))
        assertTrue(hook.contains("restoreViews(previousViews)"))
        assertTrue(hook.contains("discardRestoredState(STATE)"))
        val theme = source("ThemeNightResourcesHook")
        assertTrue(theme.contains("enabled() && prepared.compareAndSet(false, true)"))
    }

    @Test fun cloudHooksRetireAndLatePluginRegistrationsBelongToTheirActivation() {
        listOf("FluidCloudBatteryHooker", "FluidCloudRecentsHooker", "FluidCloudMediaBlacklistHooker",
            "FluidCloudMaterialHooker", "StatusBarScrollToTopHooker").forEach {
            assertTrue(it, source(it).contains("SystemUiHookActivation.installReversible("))
        }
        val media = source("FluidCloudMediaBlacklistHooker")
        assertTrue(media.contains("FluidCloudMediaSettings.blockedXposed().isNotEmpty()"))
        assertTrue(media.contains("!HotReloadLifecycle.isRetiring) refreshOwners(native)"))
        val material = source("FluidCloudMaterialHooker")
        assertTrue(material.contains("materialOwner?.run { installPlugin(loader) }"))
        assertTrue(material.contains("installed.clear()"))
        assertTrue(source("FluidCloudTemplateMaterialHooks").contains("writeConfig(wrapper, Bundle(state.original))"))
    }

    @Test fun featureSpecificHooksDoNotRemainOnSharedRenderingMethods() {
        val network = source("LargeNetworkTypeHooker")
        assertTrue(network.contains("LargeNetworkTypeSettings::usesArtworkXposed"))
        assertTrue(network.contains("LargeNetworkTypeSettings.positionXposed() == LargeNetworkPositionRules.LEFT"))
        assertTrue(network.contains("LargeNetworkPositionHooker.hookLeftCompose(loader)"))
        assertTrue(network.contains("LargeNetworkArtworkHooker.hookArtwork(loader)"))
        assertTrue(network.contains("LargeNetworkArtworkHooker.hookLayout(loader)"))
        val hooks = source("SystemUiHooker")
        assertTrue(hooks.contains("own(::releaseActivityViews)"))
        assertTrue(hooks.contains("removeOnAttachStateChangeListener(guard.attachment)"))
        assertTrue(hooks.contains("hasPreviousPositionalSlot(method, 1)"))
        assertTrue(hooks.contains("when (LspConfig.getSystemUiMonetColorSpecModeXposed())"))
        assertTrue(hooks.contains("LspConfig::isNativeNotifyIconEnabledXposed"))
    }

    @Test fun nativeVolumeAndChargingHandoffOwnIndependentResources() {
        val factory = source("AospVolumeHooker")
        assertTrue(factory.contains("XposedInterface.Invoker.Type.ORIGIN"))
        assertTrue(factory.contains("replacement.cancelScope()"))
        assertTrue(factory.indexOf("AospVolumeCallbackBridge.registerHotReload(loader)") <
            factory.indexOf("SystemUiHookActivation.installReversible("))
        val options = source("AospVolumeOptionsHooker")
        assertTrue(options.contains("AospVolumeSettings.scaleXposed() != 100"))
        assertTrue(options.contains("AospVolumeSettings::hideInQsXposed"))
        assertTrue(options.contains("capture = sizer::capture"))
        assertTrue(options.contains("if (!owner.active"))
        assertTrue(source("AospChargingHooker").contains("RIPPLE_STATE, setOf(AospUiSettings.CHARGING_EFFECT)"))
        assertTrue(source("AospSystemUiHooker").contains("AospChargingHooker.hook(loader)"))
    }
}

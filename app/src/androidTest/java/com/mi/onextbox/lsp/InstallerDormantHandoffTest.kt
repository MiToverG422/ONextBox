package com.mi.onextbox.lsp

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mi.onextbox.lsp.compat.*
import dalvik.system.PathClassLoader
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the real disabled installers without loading an OEM APK or hooking this process. */
@RunWith(AndroidJUnit4::class)
class InstallerDormantHandoffTest {
    @Test fun disabledInstallerScopeCanTransferTwiceWithoutLoadingHostClasses() = transfer("handoff", 7)

    @Test fun disabledBusinessHooksTransferTwiceWithoutResolvingOrAttachingHostCode() =
        transfer("business", 26)

    @Test fun repeatedLiveToggleReleasesThePreviousOwnerEvenAfterRejectedHandoff() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("business-toggle-test", Context.MODE_PRIVATE)
        val probe = isolatedGeneration()
        val start = probe.getDeclaredMethod("watch", SharedPreferences::class.java, MutableList::class.java)
        val events = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun publish(revision: Long, enabled: Boolean) {
            check(prefs.edit().putLong(MODERN_PREFERENCES_REVISION_KEY, revision)
                .putBoolean("enabled", enabled).commit())
            instrumentation.waitForIdleSync()
        }
        check(prefs.edit().clear().putBoolean(MODERN_PREFERENCES_READY_KEY, true).commit())
        try {
            start.invoke(null, prefs, events)
            instrumentation.waitForIdleSync()
            assertTrue(events.isEmpty())
            publish(1, true)
            publish(2, true)
            assertEquals(listOf("on"), events)
            probe.getDeclaredMethod("resumeAfterRejection").invoke(null)
            instrumentation.waitForIdleSync()
            publish(3, false)
            publish(4, true)
            publish(5, false)
            assertEquals(listOf("on", "off", "on", "off"), events)
            probe.getDeclaredMethod("finish", SharedPreferences::class.java).invoke(null, prefs)
            publish(6, true)
            assertEquals(4, events.size)
        } finally {
            context.deleteSharedPreferences("business-toggle-test")
        }
    }

    @Test fun walletTransfersOnlyHostCardAndSessionHandlesAcrossGenerations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val image = android.widget.ImageView(instrumentation.targetContext)
            val owner = android.app.Activity()
            val token = android.os.Binder()
            // Seed the same framework-only format with no provider attached. Never change NFC.
            var state: Map<*, *> = mapOf(
                "wallet:nfc" to arrayOf(arrayOf(owner, token, null)),
                "wallet:card-art" to arrayOf(arrayOf(image, "test-card")),
            )
            repeat(2) {
                val transfer = isolatedGeneration().getDeclaredMethod("wallet", Map::class.java)
                state = transfer.invoke(null, state) as Map<*, *>
                val session = (state["wallet:nfc"] as Array<*>).single() as Array<*>
                assertSame(owner, session[0])
                assertSame(token, session[1])
                assertNull(session[2])
                val binding = (state["wallet:card-art"] as Array<*>).single() as Array<*>
                assertSame(image, binding[0])
                assertEquals("test-card", binding[1])
            }
        }
    }

    private fun isolatedGeneration(): Class<*> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val paths = listOf(instrumentation.targetContext, instrumentation.context).flatMap {
            listOf(it.applicationInfo.sourceDir) + it.applicationInfo.splitSourceDirs.orEmpty()
        }.distinct().joinToString(File.pathSeparator)
        val loader = PathClassLoader(paths, ClassLoader.getSystemClassLoader().parent)
        return loader.loadClass(DormantInstallerGeneration::class.java.name).also {
            assertSame(loader, it.classLoader)
        }
    }

    private fun transfer(entry: String, minimumFlags: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("dormant-$entry", Context.MODE_PRIVATE)
        check(prefs.edit().clear().putBoolean(MODERN_PREFERENCES_READY_KEY, true).commit())
        val lookups = mutableListOf<String>()
        val host = object : ClassLoader(context.classLoader) {
            override fun loadClass(name: String): Class<*> {
                lookups.add(name)
                throw ClassNotFoundException(name)
            }
        }
        var previous: Map<*, *>? = null
        repeat(3) {
            // Independent module statics and class identities, same host and remote store.
            val probe = isolatedGeneration()
            val method = probe.getDeclaredMethod(entry, ClassLoader::class.java,
                SharedPreferences::class.java, Map::class.java)
            val saved = method.invoke(null, host, prefs, previous) as Map<*, *>
            val flags = saved.filterKeys { it.toString().startsWith("systemui:activation:") }
            assertTrue(flags.toString(), flags.size >= minimumFlags && flags.values.all { it == false })
            val caches = saved.filterKeys { it.toString().endsWith(":targets-v1") }
            assertEquals(if (entry == "handoff") 2 else 0, caches.size)
            assertTrue(caches.values.all { it is Map<*, *> && it.isEmpty() })
            assertTrue(lookups.toString(), lookups.isEmpty())
            previous?.let { old -> assertEquals(old, saved) }
            previous = saved
        }
        context.deleteSharedPreferences("dormant-$entry")
    }
}

internal object DormantInstallerGeneration {
    @JvmStatic fun wallet(old: Map<String, Any?>): Map<String, Any?> {
        HotReloadLifecycle.begin(old)
        WalletCardArtwork.registerLifecycle()
        WalletNfcSession.registerLifecycle()
        HotReloadLifecycle.replaySavedState()
        HotReloadLifecycle.complete()
        return HotReloadLifecycle.prepare()
    }

    @JvmStatic fun watch(prefs: SharedPreferences, events: MutableList<String>) {
        HotReloadLifecycle.begin()
        ModernHotReloadSession.begin(staging = false)
        check(HookConfigSnapshot.attach(prefs))
        ModernHookRuntime.attachRemotePreferences("lsp_features", prefs)
        SystemUiHookActivation.installReversible("test:business", setOf("enabled"),
            enabled = { HookConfigSnapshot.boolean("enabled", false) == true },
        ) {
            events.add("on")
            checkNotNull(HookActivationScope.current).own { events.add("off") }
        }
    }

    @JvmStatic fun resumeAfterRejection() {
        HotReloadLifecycle.cancelPreparation(HotReloadLifecycle.prepare())
    }

    @JvmStatic fun finish(prefs: SharedPreferences) {
        HotReloadLifecycle.prepare()
        check(HookConfigSnapshot.detach())
        ModernHookRuntime.detachRemotePreferences("lsp_features", prefs)
    }

    @JvmStatic fun business(loader: ClassLoader, prefs: SharedPreferences, old: Map<String, Any?>?) =
        exercise(prefs, old) {
            val apk = "/system/nonexistent.apk"
            KeyboardFlagEmojiHooker.hook(loader, apk)
            KeyboardBottomLiftHooker.hook(loader, apk)
            KeyboardDismissButtonHooker.hook(loader)
            KeyboardMaterialHooker.hook(loader, apk)
            PhoneManagerCountdownHooker.hook(loader, apk)
            AppMarketHooker.hook(loader)
            WeatherHooker.hook(loader)
            PictorialDownloadHooker.hook(loader)
            WallpapersRedOneEntryHooker.hook(loader)
            Wallpaper3DForceHooker.hook(loader)
            VolumeSafetyWarningHooker.hook(loader)
        }

    @JvmStatic fun handoff(loader: ClassLoader, prefs: SharedPreferences, old: Map<String, Any?>?) =
        exercise(prefs, old) {
            val host = InstallerCleanupSettings.PACKAGE_INSTALLER
            val apk = "/system/nonexistent.apk"
            CouiDividerHooker.hook(host, loader, apk, systemUi = false)
            SoftLightGlassHooker.hook(host, host, loader, apk)
            ThemeNightResourcesHook.install(loader)
            InstallerRedirectHooker.hookApp()
            for (pkg in InstallerCleanupSettings.packages) InstallerCleanupHooker.hook(loader, apk, pkg)
            StdspInstallHooker.hook(loader)
        }

    private fun exercise(
        prefs: SharedPreferences,
        old: Map<String, Any?>?,
        register: () -> Unit,
    ): Map<String, Any?> {
        HotReloadLifecycle.begin(old)
        val session = ModernHotReloadSession.begin(staging = old != null)
        check(HookConfigSnapshot.attach(prefs))
        ModernHookRuntime.attachRemotePreferences("lsp_features", prefs)
        try {
            DexTargetCache.beginGeneration()
            register()
            check(session.healthy)
            if (old != null) {
                HotReloadLifecycle.replaySavedState()
                session.commit(emptyList())
                HotReloadLifecycle.complete()
            }
            return HotReloadLifecycle.prepare()
        } finally {
            check(HookConfigSnapshot.detach())
            ModernHookRuntime.detachRemotePreferences("lsp_features", prefs)
        }
    }
}

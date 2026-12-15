package com.mi.onextbox.lsp

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ModuleHotReloadContractTest {
    private fun mainRoot(): File = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private fun source(path: String): String = File(mainRoot(), "java/com/mi/onextbox/$path.kt").readText()

    @Test fun yukiBuildMetadataHasTheExpectedJvmContract() {
        val metadata = Class.forName("com.highcapable.yukihookapi.YukiHook_Impl")
        val instance = metadata.getField("INSTANCE").get(null)
        val timestamp = metadata.getMethod("getCompiledTimestamp")
        assertEquals(java.lang.Long.TYPE, timestamp.returnType)
        assertEquals(com.mi.onextbox.BuildConfig.APP_BUILD_TIMESTAMP, timestamp.invoke(instance))
        assertEquals("", metadata.getMethod("getLegacyModuleStatusClassName").invoke(instance))
    }

    @Test fun yukiOwnsTheOnlyFrameworkEntryAndUsesTheNativeV5Handoff() {
        val metadata = File(mainRoot(), "resources/META-INF/xposed")
        val entry = File(metadata, "java_init.list").readLines().filter { it.isNotBlank() }.single()
        assertEquals("com.mi.onextbox.lsp.YukiModuleEntry", entry)
        assertTrue(io.github.libxposed.api.XposedModule::class.java.isAssignableFrom(Class.forName(entry, false, javaClass.classLoader)))
        assertFalse(File(mainRoot(), "assets/xposed_init").exists())
        val policy = java.util.Properties().also { File(metadata, "module.prop").inputStream().use(it::load) }
        assertEquals("102", policy.getProperty("minApiVersion"))
        assertEquals("102", policy.getProperty("targetApiVersion"))
        assertEquals("true", policy.getProperty("autoHotReload"))
        val yuki = source("lsp/YukiModuleEntry")
        assertTrue(yuki.contains("registerFrameworkEvents {"))
        assertTrue(yuki.contains("dataChannel = false"))
        assertTrue(yuki.contains("dispatcher.onPackageReady(param)"))
        assertTrue(yuki.contains("loadSystem {"))
        assertTrue(yuki.contains("dispatcher.startSystemServer(checkNotNull(hostClassLoader))"))
        assertTrue(yuki.contains("dispatcher.startSystemServer(param.classLoader) else attempt.getOrThrow()"))
        val restore = yuki.substringAfter("override fun onHotReloaded(").substringBefore("private class YukiHostHooks")
        assertTrue(restore.indexOf("super.onModuleLoaded(param)") in
            0 until restore.indexOf("check(initialized && hosts.restoreReady)"))
        assertTrue(restore.indexOf("check(initialized && hosts.restoreReady)") < restore.indexOf("dispatcher.onHotReloaded(param)"))
        assertTrue(restore.contains("initialized = false"))
        assertTrue(restore.contains("throw failure"))
        val dispatcher = source("lsp/OosLspModuleEntry")
        assertTrue(dispatcher.contains("onextbox.reload.lifecycle.v5"))
        assertTrue(dispatcher.contains("resources[ModernHotReloadSession.DIRECT_OWNERSHIP_STATE]"))
    }

    @Test fun businessHooksUseOneApi102InstallerAndNoLegacyCallbacks() {
        val forbidden = listOf(
            "ModernMethodHook", "MethodHookParam", "XC_MethodHook", "beforeHookedMethod",
            "afterHookedMethod", "installCompat", "XposedBridge", "XposedHelpers",
        )
        val direct = mutableListOf<String>()
        val root = File(mainRoot(), "java")
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            val path = file.relativeTo(root).invariantSeparatorsPath
            for (token in forbidden) assertFalse("$path uses $token", token in text)
            if ("requireModule().hook(" in text || "module.hook(" in text) direct += path
            assertFalse("Legacy configuration property in $path", "persist.sys.oost." in text)
        }
        assertEquals(listOf("com/mi/onextbox/lsp/compat/ModernHotReloadSession.kt"), direct)
        val session = source("lsp/compat/ModernHotReloadSession")
        assertTrue(session.contains("setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)"))
        assertTrue(session.contains("preservesHookCoverage("))
    }

    @Test fun noAppPreferenceCanDisableHotReload() {
        assertFalse(File(mainRoot(), "java/com/mi/onextbox/lsp/ModuleHotReloadSettings.kt").exists())
        val callback = source("lsp/OosLspModuleEntry").substringAfter("override fun onHotReloading(")
            .substringBefore("override fun onHotReloaded(")
        assertFalse(callback.contains("getRemotePreferences"))
        assertFalse(callback.contains("getBoolean"))
        assertFalse(callback.contains("enabled"))
        File(mainRoot(), "java").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            assertFalse(file.path, file.readText().contains("module_hot_reload_enabled"))
        }
    }

    @Test fun settingsEntryIsGoneFromTheSharedUi() {
        val settings = source("ui/settings/SettingsMainPage")
        assertFalse(settings.contains("ModuleHotReloadSettingsGroup"))
        assertFalse(settings.contains("ModuleHotReloadSettings"))
        assertFalse(settings.contains("setting_module_hot_reload"))
        assertTrue(settings.contains("SettingsHomeEntrySettingsGroup()"))
        assertTrue(settings.contains("R.string.section_restore_backup"))
    }

    @Test fun safetyChecksAndFailureRecoveryRemainActive() {
        val entry = source("lsp/OosLspModuleEntry")
        val preflight = entry.substringAfter("override fun onHotReloading(")
            .substringBefore("HotReloadLifecycle.prepare()")
        assertTrue(preflight.contains("HookConfigSnapshot.isListening"))
        assertTrue(preflight.contains("HookConfigSnapshot.isAvailable"))
        assertTrue(preflight.contains("!HotReloadLifecycle.isRetiring"))
        assertTrue(entry.contains("HotReloadLifecycle.prepare()"))
        assertTrue(entry.contains("HotReloadLifecycle.cancelPreparation(state)"))
        assertTrue(entry.contains("session.commit(param.oldHookHandles)"))
        assertTrue(entry.contains("session?.markFailed()"))
        assertTrue(entry.contains("HotReloadLifecycle.fail()"))
        assertTrue(ModuleHotReloadPolicy.canReload("com.android.settings", false, setOf("com.android.settings"), true))
        assertFalse(ModuleHotReloadPolicy.canReload("com.android.settings", false, setOf("com.android.settings"), false))
        assertFalse(ModuleHotReloadPolicy.canReload("com.android.settings", false, emptySet(), true))
        assertFalse(ModuleHotReloadPolicy.canReload("com.example.app", false, setOf("com.example.app"), true))
    }

    @Test fun obsoleteToggleStringsAreRemovedFromEveryLocale() {
        val retired = listOf("settings_section_module_hot_reload", "setting_module_hot_reload",
            "setting_module_hot_reload_summary", "setting_module_hot_reload_save_failed")
        listOf("values", "values-zh-rCN", "values-zh-rTW", "values-b+yue+Hant", "values-ja",
            "values-ja-rCN", "values-ko", "values-ru", "values-vi").forEach { locale ->
            val xml = File(mainRoot(), "res/$locale/strings.xml").readText()
            retired.forEach { assertFalse("$locale: $it", xml.contains("name=\"$it\"")) }
        }
    }
}

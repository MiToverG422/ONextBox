package com.mi.onextbox.lsp

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class StatusBarVerticalMarginsContractTest {
    private fun source(path: String) = listOf(File("src/$path"), File("app/src/$path")).first { it.isFile }.readText()

    @Test fun verticalPreferencesAreIndependentDefaultOffAndIncludedInPersistence() {
        val settings = source("main/java/com/mi/onextbox/lsp/StatusBarLayoutSettings.kt")
        assertTrue(settings.contains("prefs.getBoolean(VERTICAL_MARGINS_ENABLED, false)"))
        assertTrue(settings.contains("prefs.getInt(TOP, 0)"))
        assertTrue(settings.contains("prefs.getInt(BOTTOM, 0)"))
        assertTrue(settings.contains("HookConfigSnapshot.boolean(VERTICAL_MARGINS_ENABLED, false) == true"))
        assertTrue(settings.contains(".putBoolean(VERTICAL_MARGINS_ENABLED, value.verticalMarginsEnabled)"))
        assertTrue(settings.contains(".putInt(TOP, StatusBarLayoutRules.offset(value.top))"))
        assertTrue(settings.contains(".putInt(BOTTOM, StatusBarLayoutRules.offset(value.bottom))"))
        val setter = settings.substringAfter("fun setVerticalMarginsEnabled(").substringBefore("fun saveOrder(")
        assertTrue(setter.contains("putBoolean(VERTICAL_MARGINS_ENABLED, enabled).commit()"))
        assertTrue(setter.contains("LspConfig.syncReadableState(context)"))
        assertFalse(setter.contains("putBoolean(MARGINS_ENABLED"))
        val reset = settings.substringAfter("fun resetOrder(")
        for (key in listOf("VERTICAL_MARGINS_ENABLED", "remove(TOP)", "remove(BOTTOM)", "putInt(TOP", "putInt(BOTTOM")) {
            assertFalse(key, reset.contains(key))
        }
        assertTrue(source("main/java/com/mi/onextbox/ui/common/ConfigBackup.kt").contains("LSP_PREFS_NAME"))
    }

    @Test fun nativeHomePaddingIsCopiedAndNeitherWindowHeightNorKeyguardAreModified() {
        val hook = source("main/java/com/mi/onextbox/lsp/StatusBarLayoutHooker.kt")
        assertTrue(hook.contains("getHomeStatusBarLeftRightPadding"))
        assertTrue(hook.contains("val vertical = StatusBarLayoutSettings.verticalMarginsXposed()"))
        assertTrue(hook.contains("if (offsets == null && vertical == null) return"))
        assertTrue(hook.contains("val result = Rect(original)"))
        assertTrue(hook.contains("StatusBarLayoutRules.verticalPadding(original.top, original.bottom"))
        assertTrue(hook.contains("statusBarHeight"))
        assertTrue(hook.contains("status_bar_icon_container_height"))
        assertTrue(hook.contains("result.top = padding.first"))
        assertTrue(hook.contains("result.bottom = padding.second"))
        assertTrue(hook.contains("param.result = result"))
        assertTrue(hook.contains("deoptimize(it)"))
        for (unsafe in listOf("updateKeyguardStatusBarPadding", "setPadding(", "setPaddingRelative(",
            "setLayoutParams(", "layoutParams.height", "original.top =", "original.bottom =", "updatePaddingTopBottom\"")) {
            assertFalse(unsafe, hook.contains(unsafe))
        }
    }

    @Test fun legacyInsetsAreNotAdvertisedByTheC17FeatureList() {
        for (name in listOf("FeatureSearchIndex", "EnabledFeatureCatalog", "EnabledFeatureActions", "UiCustomizationSettings")) {
            val source = source("main/java/com/mi/onextbox/ui/screens/$name.kt")
            for (key in listOf("statusbar_vertical_margins_title", "statusbar_margin_top", "statusbar_margin_bottom")) {
                assertFalse("$name/$key", source.contains("R.string.$key"))
            }
        }
    }

    @Test fun allNineLocalesHaveCurrentLayoutDescriptionsWithoutTrailingPeriods() {
        val keys = listOf("statusbar_layout_group", "statusbar_category_layout_summary", "statusbar_arrangement_group")
        for (locale in listOf("values", "values-zh-rCN", "values-zh-rTW", "values-b+yue+Hant", "values-ja", "values-ja-rCN", "values-ko", "values-ru", "values-vi")) {
            val file = listOf(File("src/main/res/$locale/strings.xml"), File("app/src/main/res/$locale/strings.xml")).first { it.isFile }
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            for (key in keys) {
                val matches = (0 until nodes.length).map(nodes::item).filter { it.attributes.getNamedItem("name").nodeValue == key }
                assertEquals("$locale/$key", 1, matches.size)
                val text = matches.single().textContent
                assertTrue("$locale/$key", text.isNotBlank())
                assertFalse("$locale/$key", text.endsWith(".") || text.endsWith("。"))
            }
        }
    }
}

package com.mi.onextbox.notipanel

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class NotiPanelContractTest {
    private val sourceDir = "main/java/com/mi/onextbox/notipanel"
    private val pagePath = "main/java/com/mi/onextbox/ui/screens/NotiPanelPage.kt"
    private val locales = listOf("values", "values-zh-rCN", "values-zh-rTW", "values-b+yue+Hant", "values-ja",
        "values-ja-rCN", "values-ko", "values-vi", "values-ru")

    @Test fun everyServiceAndReceiverIsDeclaredWithTheSystemBindPermission() {
        val components = manifestComponents()
        val overlay = components.getValue(".notipanel.OverlayService")
        assertEquals("service", overlay.tagName)
        assertEquals("false", overlay.getAttribute("android:exported"))
        assertEquals("specialUse", overlay.getAttribute("android:foregroundServiceType"))
        assertTrue(childValues(overlay, "property", "android:name").contains("android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"))

        val listener = components.getValue(".notipanel.NotiListenerService")
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", listener.getAttribute("android:permission"))
        assertEquals(setOf("android.service.notification.NotificationListenerService"), actions(listener))

        val a11y = components.getValue(".notipanel.A11yService")
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", a11y.getAttribute("android:permission"))
        assertEquals(setOf("android.accessibilityservice.AccessibilityService"), actions(a11y))
        val meta = a11y.getElementsByTagName("meta-data").item(0) as Element
        assertEquals("android.accessibilityservice", meta.getAttribute("android:name"))
        assertEquals("@xml/np_a11y_config", meta.getAttribute("android:resource"))

        val boot = components.getValue(".notipanel.BootReceiver")
        assertEquals("receiver", boot.tagName)
        assertEquals(setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"), actions(boot))
        val receiverSource = source("BootReceiver.kt")
        assertTrue(receiverSource.contains("Intent.ACTION_BOOT_COMPLETED"))
        assertTrue(receiverSource.contains("Intent.ACTION_MY_PACKAGE_REPLACED"))
        assertTrue(receiverSource.contains("if (!Prefs.enabled(context)) return"))
        assertTrue(receiverSource.contains("Settings.canDrawOverlays(context)"))
    }

    @Test fun everyAndroidComponentClassInThePackageIsInTheManifest() {
        val declared = manifestComponents().keys
        val componentBase = Regex("""class (\w+)\s*:\s*(Service|NotificationListenerService|AccessibilityService|BroadcastReceiver)\(\)""")
        val classes = sourceFiles().flatMap { file -> componentBase.findAll(file.readText()).map { it.groupValues[1] }.toList() }
        assertEquals(setOf("OverlayService", "NotiListenerService", "A11yService", "BootReceiver"), classes.toSet())
        classes.forEach { assertTrue("$it missing from manifest", ".notipanel.$it" in declared) }
    }

    @Test fun requiredPermissionsAreRequested() {
        val requested = document(file("main/AndroidManifest.xml")).getElementsByTagName("uses-permission").let { nodes ->
            (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }.toSet()
        }
        listOf("SYSTEM_ALERT_WINDOW", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", "WRITE_SECURE_SETTINGS",
            "RECEIVE_BOOT_COMPLETED", "POST_NOTIFICATIONS").forEach {
            assertTrue(it, "android.permission.$it" in requested)
        }
    }

    @Test fun accessibilityKeepsCapabilitiesButOnlySubscribesWhileThePanelRuns() {
        val config = document(file("main/res/xml/np_a11y_config.xml")).documentElement
        assertEquals("accessibility-service", config.tagName)
        assertEquals("true", config.getAttribute("android:canRetrieveWindowContent"))
        assertFalse(config.getAttribute("android:accessibilityFlags").contains("flagRetrieveInteractiveWindows"))
        assertFalse(config.hasAttribute("android:accessibilityEventTypes"))
        assertEquals("@string/np_a11y_desc", config.getAttribute("android:description"))
        val service = source("A11yService.kt")
        assertTrue(service.contains("subscribe(OverlayService.instance != null)"))
        assertTrue(service.contains("setCacheEnabled(active)"))
        assertTrue(service.contains("AccessibilityEvent.TYPE_VIEW_SCROLLED else 0"))
        assertTrue(service.contains("else info.flags and windowFlag.inv()"))
        assertTrue(service.contains("if (instance !== this || e == null) return"))
        assertFalse(service.contains("disableSelf("))
    }

    @Test fun notificationAccessIsPreservedAcrossPanelStopsAndLateCallbacks() {
        val listener = manifestComponents().getValue(".notipanel.NotiListenerService")
        val binding = (listener.getElementsByTagName("meta-data").item(0) as Element)
        assertEquals("android.service.notification.default_autobind_listenerservice", binding.getAttribute("android:name"))
        assertEquals("false", binding.getAttribute("android:value"))
        val overlay = source("OverlayService.kt")
        assertTrue(overlay.contains("addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)"))
        assertTrue(overlay.contains("NotiListenerService.bindIfGranted(this@OverlayService)"))
        val stop = overlay.substringAfter("private fun stopPanel()").substringBefore("private fun startAsForeground")
        assertTrue(stop.contains("NotificationStore.binding.stop()"))
        assertTrue(stop.contains("A11yService.setPanelActive(false)"))
        assertTrue(stop.contains("unregisterReceiver(screenReceiver)"))
        val service = source("NotiListenerService.kt")
        assertTrue(service.contains("if (!hasAccess(context)) {"))
        assertTrue(service.contains("requestRebind(ComponentName("))
        assertTrue(service.contains("requestUnbind()"))
        assertFalse(service.contains("requestUnbind(ComponentName("))
        assertTrue(service.contains("binding.connected(this, OverlayService.instance != null)"))
        assertTrue(service.contains("binding.disconnected(this)"))
        assertTrue(service.contains("if (NotificationStore.service === this) NotificationStore.resync()"))
        assertTrue(source("NotificationStore.kt").contains("clear = { update(null, it.packageName) }"))
    }

    @Test fun accessibilityComponentNamesMatchTheManifestAndClass() {
        // The short form written by the system and the full form written by PermissionFixer both have to match.
        val namespace = Regex("""namespace = "([\w.]+)"""").find(file("build.gradle.kts", root = true).readText())!!.groupValues[1]
        val a11y = source("A11yService.kt")
        assertTrue(a11y.contains("package com.mi.onextbox.notipanel"))
        assertEquals("com.mi.onextbox", namespace)
        assertTrue(a11y.contains("\"\${c.packageName}/.notipanel.A11yService\""))
        assertTrue(a11y.contains("\"\${c.packageName}/\${A11yService::class.java.name}\""))
    }

    @Test fun onlyTheManualSettingsActionCanRestorePermissions() {
        val page = file(pagePath).readText()
        val manualAction = page.substringAfter("title = stringResource(R.string.np_perm_fix)")
            .substringBefore("SettingsSection(")
        assertTrue(manualAction.substringAfter("onClick = {").contains("PermissionFixer.restore(context)"))
        for (src in sourceFiles()) {
            val text = src.readText()
            assertFalse("Automatic permission restoration in ${src.name}", text.contains("PermissionFixer.restore"))
            assertFalse("Unexpected secure settings grant in ${src.name}", text.contains("Settings.Secure.putString("))
        }
    }

    @Test fun rootPermissionScriptRestoresEveryGrantAndSignalsCompletion() {
        val fixer = source("PermissionFixer.kt")
        val script = fixer.substringAfter("fun script(").substringBefore("\"\"\".trimIndent()")
        listOf("enabled_accessibility_services", "accessibility_enabled 1", "cmd notification allow_listener \$listener",
            "appops set \$pkg SYSTEM_ALERT_WINDOW allow", "pm grant \$pkg android.permission.POST_NOTIFICATIONS",
            "dumpsys deviceidle whitelist +\$pkg", "RUN_ANY_IN_BACKGROUND allow",
            "pm grant \$pkg android.permission.WRITE_SECURE_SETTINGS").forEach {
            assertTrue(it, script.contains(it))
        }
        assertTrue(script.contains("\${A11yService::class.java.name}"))
        assertTrue(script.contains("\${NotiListenerService::class.java.name}"))
        // restore() reports success only when the last line of the script ran.
        assertTrue(script.trimEnd().endsWith("echo __DONE__"))
        assertTrue(fixer.contains("out.contains(\"__DONE__\")"))
    }

    @Test fun preferenceKeysAreUniqueAndEachGetterReadsItsOwnKey() {
        val prefs = source("Prefs.kt")
        val keys = Regex("""const val (KEY_\w+) = "(\w+)"""").findAll(prefs).associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue(keys.size >= 20)
        assertEquals("duplicate preference values", keys.size, keys.values.toSet().size)
        assertFalse("HeadsUp state must not share a settings key", "hun_saved" in keys.values)
        val getters = getters()
        assertEquals(keys.keys, getters.values.map { it.key }.toSet())
    }

    @Test fun everyPageControlWritesTheKeyItReadsWithTheSameDefault() {
        val page = file(pagePath).readText()
        val getters = getters()
        val slider = Regex("""NotiPanelSlider\(R\.string\.\w+, Prefs\.(KEY_\w+), (\d+), (\d+), (\d+), Prefs\.(\w+)\(context\)""")
        val sliders = slider.findAll(page).toList()
        assertEquals(7, sliders.size)
        sliders.forEach { match ->
            val (key, from, to, reset, getter) = match.destructured
            val read = getters.getValue(getter)
            assertEquals("$getter reads $key", key, read.key)
            assertEquals("$key reset matches Prefs default", read.default, reset)
            assertTrue("$key default in range", reset.toInt() in from.toInt()..to.toInt())
        }
        val switch = Regex("""NotiPanelSwitch\(R\.string\.\w+, R\.string\.\w+, Prefs\.(KEY_\w+),\s*Prefs\.(\w+)\(context\)""")
        val switches = switch.findAll(page).toList()
        assertEquals(3, switches.size)
        switches.forEach { match ->
            val (key, getter) = match.destructured
            assertEquals("$getter reads $key", key, getters.getValue(getter).key)
        }
    }

    @Test fun liveAndCaptureBlurCanNotBothBeOn() {
        val page = file(pagePath).readText()
        assertTrue(page.contains("mutableStateOf(Prefs.panelShot(context) && !sysBlur)"))
        val sysToggle = page.substringAfter("title = stringResource(R.string.np_sys_blur)").substringBefore("SettingsDivider()")
        assertTrue(sysToggle.contains("if (c) panelShot = false"))
        assertTrue(sysToggle.contains("if (c) edit.putBoolean(Prefs.KEY_PANEL_SHOT, false)"))
        val shotToggle = page.substringAfter("title = stringResource(R.string.np_panel_shot)").substringBefore("NotiPanelSlider(")
        assertTrue(shotToggle.contains("if (c) sysBlur = false"))
        assertTrue(shotToggle.contains("if (c) edit.putBoolean(Prefs.KEY_SYS_BLUR, false)"))
        // Both writes go through one editor so the service never sees both keys on at once.
        listOf(sysToggle, shotToggle).forEach { assertEquals(1, Regex("""\.apply\(\)""").findAll(it).count()) }
    }

    @Test fun sidebarSettingsRedrawTheRunningOverlayImmediately() {
        val listener = source("OverlayService.kt").substringAfter("OnSharedPreferenceChangeListener").substringBefore("override fun")
        listOf("KEY_OPACITY", "KEY_AUTO_TONE", "KEY_SHOW_NOTI_ONLY", "KEY_BAR_POS", "KEY_BAR_LEN", "KEY_BAR_W",
            "KEY_SIDE_LEFT", "KEY_BUTTON_MODE").forEach { assertTrue(it, listener.contains("Prefs.$it")) }
        assertTrue(listener.contains("rebuildBar()"))
    }

    @Test fun suppressesOnlyTheForegroundNotificationChannelBadge() {
        val overlay = source("OverlayService.kt")
        assertTrue(overlay.substringAfter("NotificationChannel(CHANNEL").substringBefore("enterForeground()")
            .contains("setShowBadge(false)"))
        assertTrue(overlay.contains("setBadgeIconType(Notification.BADGE_ICON_NONE)"))
        assertFalse(sourceFiles().any { it.readText().contains("INotificationManager") })
    }

    @Test fun companionSettersStayAttachedToTheirProperties() {
        // A stray `private set` after a function or constant broke the build once.
        sourceFiles().forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (line.trim() != "private set") return@forEachIndexed
                val previous = lines.subList(0, index).last { it.isNotBlank() }.trim()
                assertTrue("${file.name}:${index + 1} follows `$previous`", previous.startsWith("var ") || previous.contains(" var "))
            }
        }
        listOf("A11yService.kt" to "A11yService", "OverlayService.kt" to "OverlayService").forEach { (name, type) ->
            assertTrue(name, source(name).contains("var instance: $type? = null\n            private set"))
        }
    }

    @Test fun panelBackUsesTheBackCallbackAndTheBackKey() {
        val dialog = source("PanelDialog.kt")
        assertFalse(dialog.contains("override fun onBackPressed"))
        assertTrue(dialog.contains("OnBackInvokedCallback { handleBack() }"))
        assertTrue(dialog.contains("registerOnBackInvokedCallback("))
        assertTrue(dialog.contains("unregisterOnBackInvokedCallback(backCallback)"))
        val key = dialog.substringAfter("@android.annotation.SuppressLint(\"GestureBackNavigation\")").take(300)
        assertTrue(key.contains("KeyEvent.KEYCODE_BACK"))
    }

    @Test fun featurePageIsReachableFromTheFeatureList() {
        val root = file("main/java/com/mi/onextbox/ui/Root.kt").readText()
        assertTrue(root.contains("data object FeatureNotiPanel : RootRoute"))
        assertTrue(root.contains("FeaturePageMode.NotiPanel -> RootRoute.FeatureNotiPanel"))
        assertTrue(root.contains("subclass(RootRoute.FeatureNotiPanel::class)"))
        assertTrue(root.contains("entry<RootRoute.FeatureNotiPanel>"))
        val features = file("main/java/com/mi/onextbox/ui/screens/FeaturesScreen.kt").readText()
        assertTrue(features.contains("FeaturePageMode.NotiPanel -> stringResource(R.string.np_app_name)"))
        assertTrue(features.contains("FeaturePageMode.NotiPanel -> NotiPanelPage()"))
        assertTrue(features.contains("pageMode = FeaturePageMode.NotiPanel,"))
        assertTrue("no scope restart for an app-side feature", features.contains("FeaturePageMode.NotiPanel -> emptyList()"))
        assertTrue(features.contains("pageMode != FeaturePageMode.NotiPanel)"))
    }

    @Test fun everyReferencedStringExistsInEveryLocaleWithMatchingArguments() {
        val reference = Regex("""(?:R\.string\.|@string/)(np_\w+)""")
        val used = (sourceFiles() + file(pagePath) + file("main/AndroidManifest.xml") + file("main/res/xml/np_a11y_config.xml") +
            File(file("main/res/layout/np_panel.xml").parentFile.path).listFiles { f -> f.name.startsWith("np_") }.orEmpty())
            .flatMap { f -> reference.findAll(f.readText()).map { it.groupValues[1] }.toList() }.toSet()
        assertTrue(used.size > 50)
        val base = strings("values")
        assertEquals("missing np_ strings", emptySet<String>(), used - base.keys)
        val arguments = Regex("%[0-9]+\\$[sd]")
        locales.drop(1).forEach { locale ->
            val translated = strings(locale)
            assertEquals(locale, base.keys, translated.keys)
            base.forEach { (key, value) ->
                assertEquals("$locale:$key", arguments.findAll(value).map { it.value }.toList().sorted(),
                    arguments.findAll(translated.getValue(key)).map { it.value }.toList().sorted())
                assertTrue("$locale:$key", translated.getValue(key).isNotBlank())
            }
        }
    }

    private data class Getter(val key: String, val default: String)

    private fun getters(): Map<String, Getter> =
        Regex("""fun (\w+)\(c: Context\) = get\(c\)\.get\w+\((KEY_\w+), ([^)]+)\)""").findAll(source("Prefs.kt"))
            .associate { it.groupValues[1] to Getter(it.groupValues[2], it.groupValues[3].trim()) }

    private fun manifestComponents(): Map<String, Element> {
        val application = document(file("main/AndroidManifest.xml")).getElementsByTagName("application").item(0) as Element
        val children = application.childNodes
        return (0 until children.length).mapNotNull { children.item(it) as? Element }
            .filter { it.tagName == "service" || it.tagName == "receiver" }
            .filter { it.getAttribute("android:name").startsWith(".notipanel.") }
            .associateBy { it.getAttribute("android:name") }
    }

    private fun actions(component: Element): Set<String> = childValues(component, "action", "android:name")

    private fun childValues(element: Element, tag: String, attribute: String): Set<String> {
        val nodes = element.getElementsByTagName(tag)
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute(attribute) }.toSet()
    }

    private fun strings(locale: String): Map<String, String> {
        val nodes = document(file("main/res/$locale/strings.xml")).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("name").startsWith("np_") }
            .associate { it.getAttribute("name") to it.textContent }
    }

    private fun document(file: File) = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(file)

    private fun source(name: String): String = file("$sourceDir/$name").readText()

    private fun sourceFiles(): List<File> =
        file("$sourceDir/Prefs.kt").parentFile.listFiles { f -> f.extension == "kt" }.orEmpty().sortedBy { it.name }

    private fun file(path: String, root: Boolean = false): File {
        val candidates = if (root) listOf(File(path), File("app/$path")) else listOf(File("src/$path"), File("app/src/$path"))
        return candidates.first { it.isFile }
    }
}

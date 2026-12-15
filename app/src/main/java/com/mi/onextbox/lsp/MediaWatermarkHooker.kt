package com.mi.onextbox.lsp

import android.content.Context
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernHookRuntime
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.DexKitBridge

internal object MediaWatermarkHooker {
    fun targets(dex: DexKitBridge, loader: ClassLoader, camera: Boolean): Map<String, List<Member>> {
        val market = dex.findClass { matcher {
            usingStrings("MarketNameInfo", "ro.vendor.oplus.market.watermark", "ro.vendor.oplus.market.enname")
        } }.single().getInstance(loader)
        val names = market.declaredMethods.filter { Modifier.isStatic(it.modifiers) && it.returnType == String::class.java &&
            (it.parameterCount == 0 || it.parameterTypes.contentEquals(arrayOf(String::class.java))) }
        check(names.size >= 3)
        val base = mapOf("market" to names)
        if (!camera) {
            val content = loader.loadClass("com.oplus.tbluniformeditor.plugins.watermark.data.WatermarkContent")
            return base + mapOf("content" to listOf("getDeviceName", "getMake", "getLocation", "getTime").map { name ->
                content.getDeclaredMethod(name).also { check(it.returnType == String::class.java) }
            })
        }
        val converter = loader.loadClass("com.oplus.ocs.camera.ipuapi.process.watermark.entity.WatermarkProcessParameter")
            .getDeclaredMethod("covertToWatermarkYuvInfo", Context::class.java, Boolean::class.javaPrimitiveType)
        val userType = dex.findMethod { matcher { usingStrings("WatermarkUserConfigure{isCustomHasselbladOpen: ") } }
            .single().getMethodInstance(loader).declaringClass
        val userField = converter.returnType.declaredFields.single { it.type == userType }.apply { isAccessible = true }
        val userText = textProbe(userType)
        val outputText = textProbe(converter.returnType)
        val time = userText.named("mWatermarkTime")
        val author = userText.named("mWatermarkAuthor")
        val location = userText.fields.filter { userText.tokens.getValue(it) !in userText.description }.single()
        return base + mapOf("converter" to listOf(converter), "user" to listOf(userField),
            "inputModel" to listOf("mMarketName", "mEnMarketName").map(converter.declaringClass::getDeclaredField),
            "inputUser" to listOf(converter.declaringClass.getDeclaredField("mWatermarkUserConfigure")),
            "model" to listOf(outputText.named("marketName"), outputText.named("enMarketName")),
            "time" to listOf(time), "author" to listOf(author), "location" to listOf(location),
            "showTime" to listOf(booleanProbe(userType, "isWatermarkTimeOpened")),
            "showLocation" to listOf(booleanProbe(userType, "isWatermarkLocationOpened")))
    }

    private data class TextProbe(val fields: List<Field>, val tokens: Map<Field, String>, val description: String) {
        fun named(label: String): Field = fields.single { field ->
            Regex("(?:^|[, {])${Regex.escape(label)}\\s*[:=]\\s*${Regex.escape(tokens.getValue(field))}(?:[, }]|$)").containsMatchIn(description)
        }
    }
    private fun textProbe(type: Class<*>): TextProbe {
        val probe = type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val fields = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .onEach { it.isAccessible = true }
        val tokens = fields.mapIndexed { index, field -> field to "ONextBoxProbe${index}End" }.toMap()
        tokens.forEach { (field, token) -> field.set(probe, token) }
        return TextProbe(fields, tokens, probe.toString())
    }
    private fun booleanProbe(type: Class<*>, label: String): Field {
        val probe = type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val fields = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType }
            .onEach { it.isAccessible = true; it.setBoolean(probe, false) }
        return fields.single { field ->
            field.setBoolean(probe, true)
            val matches = Regex("${Regex.escape(label)}\\s*[:=]\\s*true(?:[, }]|$)").containsMatchIn(probe.toString())
            field.setBoolean(probe, false)
            matches
        }
    }

    fun hook(loader: ClassLoader, path: String, camera: Boolean) {
        val tag = "ONextBox-WatermarkContent"
        val prefix = "$tag@${System.identityHashCode(loader)}:"
        val settings = MediaWatermarkSettings
        fun hasContent() = settings.enabledXposed() && (
            settings.textKeys.any { key ->
                (if (camera) key != settings.MAKE else key != settings.AUTHOR) && settings.textXposed(key).isNotEmpty()
            } || settings.hiddenXposed(settings.HIDE_LOCATION) || settings.hiddenXposed(settings.HIDE_TIME)
        )
        SystemUiHookActivation.installReversible(
            "${prefix}targets", settings.keys, enabled = ::hasContent,
        ) {
            val targets = HostDexMetadata.members(loader, path, "watermark-content", "personalization-v2:$camera") {
                targets(it, loader, camera)
            }
            val reached = AtomicBoolean()
            val methods = targets.getValue("market").filterIsInstance<Method>()
            SystemUiHookActivation.installReversible(
                "${prefix}market", settings.keys,
                enabled = { settings.textXposed(settings.MODEL).isNotEmpty() },
                legacyTarget = { it is Method && it in methods },
            ) {
                methods.forEachIndexed { index, method ->
                    ModernHookRegistry.installFast("${prefix}market:$index", method, XposedInterface.Hooker { chain ->
                        val model = settings.textXposed(settings.MODEL)
                        if (model.isEmpty()) chain.proceed() else model
                    })
                }
            }
            if (camera) {
                val converter = targets.getValue("converter").single() as Method
                fun field(name: String) = (targets.getValue(name).single() as Field).apply { isAccessible = true }
                val user = field("user")
                val inputModel = targets.getValue("inputModel").map { (it as Field).apply { isAccessible = true } }
                val inputUser = field("inputUser")
                val inputTime = inputUser.type.getDeclaredField("mWatermarkTime").apply { isAccessible = true }
                val inputAuthor = inputUser.type.getDeclaredField("mWatermarkAuthor").apply { isAccessible = true }
                val inputShowTime = inputUser.type.getDeclaredField("isWatermarkTimeOpened").apply { isAccessible = true }
                val inputShowLocation = inputUser.type.getDeclaredField("isWatermarkLocationOpened").apply { isAccessible = true }
                val model = targets.getValue("model").map { (it as Field).apply { isAccessible = true } }
                val time = field("time"); val location = field("location"); val author = field("author")
                val showTime = field("showTime"); val showLocation = field("showLocation")
                ModernHookRegistry.installFast("${prefix}converter", converter, XposedInterface.Hooker { chain ->
                    if (!MediaWatermarkSettings.enabledXposed()) return@Hooker chain.proceed()
                    val name = MediaWatermarkSettings.textXposed(MediaWatermarkSettings.MODEL)
                    val source = chain.thisObject ?: return@Hooker chain.proceed()
                    val changes = MediaWatermarkEdits { HookLog.w(tag, "Unable to apply watermark fields", it) }
                    val result = changes.temporarily(prepare = {
                        if (name.isNotEmpty()) inputModel.forEach { set(source, it, name) }
                        inputUser.get(source)?.let { info ->
                            val timeText = MediaWatermarkSettings.textXposed(MediaWatermarkSettings.TIME)
                            val authorText = MediaWatermarkSettings.textXposed(MediaWatermarkSettings.AUTHOR)
                            if (authorText.isNotEmpty()) set(info, inputAuthor, authorText)
                            if (MediaWatermarkSettings.hiddenXposed(MediaWatermarkSettings.HIDE_TIME)) set(info, inputShowTime, false)
                            else if (timeText.isNotEmpty()) { set(info, inputTime, timeText); set(info, inputShowTime, true) }
                            if (MediaWatermarkSettings.hiddenXposed(MediaWatermarkSettings.HIDE_LOCATION)) set(info, inputShowLocation, false)
                        }
                    }, convert = { chain.proceed() }) ?: return@Hooker null
                    changes.commit {
                        if (name.isNotEmpty()) model.forEach { set(result, it, name) }
                        val info = user.get(result) ?: return@commit
                        fun content(key: String, hideKey: String, valueField: Field, flag: Field) {
                            val value = MediaWatermarkSettings.textXposed(key)
                            if (MediaWatermarkSettings.hiddenXposed(hideKey)) { set(info, flag, false); set(info, valueField, "") }
                            else if (value.isNotEmpty()) { set(info, flag, true); set(info, valueField, value) }
                        }
                        content(MediaWatermarkSettings.TIME, MediaWatermarkSettings.HIDE_TIME, time, showTime)
                        content(MediaWatermarkSettings.LOCATION, MediaWatermarkSettings.HIDE_LOCATION, location, showLocation)
                        val signature = MediaWatermarkSettings.textXposed(MediaWatermarkSettings.AUTHOR)
                        if (signature.isNotEmpty()) set(info, author, signature)
                    }
                    if (reached.compareAndSet(false, true)) HookLog.i(tag, "Native camera watermark personalization reached")
                    result
                })
            } else {
                targets.getValue("content").filterIsInstance<Method>().forEach { method ->
                    val key = when (method.name) {
                        "getDeviceName" -> settings.MODEL
                        "getMake" -> settings.MAKE
                        "getLocation" -> settings.LOCATION
                        else -> settings.TIME
                    }
                    fun hidden() = when (key) {
                        settings.LOCATION -> settings.hiddenXposed(settings.HIDE_LOCATION)
                        settings.TIME -> settings.hiddenXposed(settings.HIDE_TIME)
                        else -> false
                    }
                    val owner = "${prefix}content:${method.name}"
                    SystemUiHookActivation.installReversible(
                        owner, settings.keys,
                        enabled = { hidden() || settings.textXposed(key).isNotEmpty() },
                        legacyTarget = { it == method },
                    ) {
                        ModernHookRegistry.installFast(owner, method, XposedInterface.Hooker { chain ->
                            val hide = hidden()
                            val value = settings.textXposed(key)
                            if (hide || value.isNotEmpty()) {
                                if (reached.compareAndSet(false, true)) HookLog.i(tag, "Native gallery watermark personalization reached")
                                if (hide) "" else value
                            } else chain.proceed()
                        })
                    }
                }
            }
            val hooked = targets.values.flatten().filterIsInstance<Method>()
            HostDexMetadata.methods(loader, path, "watermark-content-callers", "personalization-v2:$camera") { dex ->
                mapOf("callers" to hooked.map { it.declaringClass.name }.distinct().flatMap { owner ->
                    dex.getClassData(owner)?.methods.orEmpty().filter { data ->
                        data.isMethod && runCatching { data.getMethodInstance(loader) in hooked }.getOrDefault(false)
                    }.flatMap { it.callers }
                }.filter { it.isMethod }.mapNotNull { runCatching { it.getMethodInstance(loader) }.getOrNull() }.distinct().toTypedArray())
            }.getValue("callers").forEach { runCatching { ModernHookRuntime.requireModule().deoptimize(it) } }
            HotReloadLifecycle.register("${prefix}targets", capture = { targets })
        }
    }
}

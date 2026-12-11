package com.mi.onextbox.lsp

import android.content.Context
import android.content.Intent
import com.mi.onextbox.lsp.compat.ModernHookRegistry

internal object Oxygen15AccountEntry {
    fun install(loader: ClassLoader) {
        val key = SettingsHomeCleanupSettings.DIRECT_ACCOUNT
        SystemUiHookActivation.installReversible("o15:direct-account", setOf(key),
            { SettingsHomeCleanupSettings.enabledXposed(key) }) {
            val utils = loader.loadClass("com.oplus.settings.utils.SystemInfoUtil")
            // The homepage chooses between the membership and account controllers using this probe.
            val probe = utils.getDeclaredMethod("isExistMemberShip")
            ModernHookRegistry.installFast("o15:direct-account:membership-probe", probe) { false }
            val runtime = com.mi.onextbox.lsp.compat.ModernHookRuntime.requireModule()
            listOf("isMemberRccShow", "supporMemberCenter", "isO2Show").forEach { name ->
                runCatching { runtime.deoptimize(utils.getDeclaredMethod(name)) }
            }
            val member = loader.loadClass("com.oplus.settings.feature.homepage.MemberController")
            val click = member.declaredMethods.single { it.name == "handlePreferenceTreeClick" }
            val getKey = click.parameterTypes.single().getMethod("getKey")
            val getContext = click.parameterTypes.single().getMethod("getContext")
            ModernHookRegistry.installFast("o15:direct-account:existing-member-row", click) { chain ->
                val row = chain.getArg(0)
                if (getKey.invoke(row) != "member_sign") return@installFast chain.proceed()
                val context = getContext.invoke(row) as Context
                val intent = Intent("com.usercenter.action.activity.firstin").setPackage("com.oneplus.account")
                if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(intent) }.isSuccess) true else chain.proceed()
            }
            val userUtils = loader.loadClass("com.oplus.settings.feature.homepage.user.UserCenterUtils")
            val support = userUtils.getDeclaredMethod("supportUserCenter", Context::class.java).apply { isAccessible = true }
            val hidden = loader.loadClass("com.oplus.settings.custom.SettingsCustomUtils")
                .getDeclaredMethod("isHiddenMenuMain", String::class.java)
            val app = loader.loadClass("com.oplus.settings.SettingsApplicationEx").getMethod("getApplication")
            // HomepagePreLoader can initialize the OEM lazy value before a hot toggle.
            ModernHookRegistry.installFast("o15:direct-account:availability", userUtils.getDeclaredMethod("isAvailableStatic")) { chain ->
                runCatching {
                    hidden.invoke(null, "usercenter_preference") == false && support.invoke(null, app.invoke(null)) == true
                }.getOrElse { chain.proceed() }
            }
            runtime.deoptimize(userUtils.getDeclaredMethod("isAvailable", Context::class.java))

            val memberRow = loader.loadClass("com.oplus.settings.feature.homepage.MemberPreference")
            val title = memberRow.getDeclaredField("mTvTitle").apply { isAccessible = true }
            val summary = memberRow.getDeclaredField("mTvContent").apply { isAccessible = true }
            // Both binding and the asynchronous member response can restore cached RCC copy.
            val bind = memberRow.declaredMethods.single { it.name == "onBindViewHolder" && !it.isBridge }
            val update = memberRow.getDeclaredMethod("setViewData", Map::class.java)
            for (method in listOf(bind, update)) {
                ModernHookRegistry.installFast("o15:direct-account:copy:${method.name}", method) { chain ->
                    val result = chain.proceed()
                    fun show(field: java.lang.reflect.Field, resource: String) {
                        val view = field.get(chain.thisObject) as? android.widget.TextView ?: return
                        val id = view.resources.getIdentifier(resource, "string", "com.android.settings")
                        if (id != 0) view.setText(id)
                    }
                    show(title, "china_member_title")
                    show(summary, "china_member_description")
                    result
                }
            }
            val controller = loader.loadClass("com.oplus.settings.feature.homepage.user.UserPreferenceController")
            val intentMethod = controller.getDeclaredMethod("getSimpleIntent", Context::class.java)
            ModernHookRegistry.installFast("o15:direct-account:intent", intentMethod) { chain ->
                val original = chain.proceed() as? Intent ?: return@installFast null
                val context = chain.getArg(0) as Context
                val direct = Intent("com.usercenter.action.activity.firstin").setPackage("com.oneplus.account")
                    .setFlags(original.flags)
                direct.resolveActivity(context.packageManager)?.let { direct.setComponent(it) } ?: original
            }
        }
    }
}

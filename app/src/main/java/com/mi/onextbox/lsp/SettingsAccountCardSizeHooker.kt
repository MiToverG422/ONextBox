package com.mi.onextbox.lsp

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import com.mi.onextbox.lsp.compat.HotReloadLifecycle
import com.mi.onextbox.lsp.compat.ModernHookRegistry
import com.mi.onextbox.lsp.compat.ModernReflect
import io.github.libxposed.api.XposedInterface
import java.util.Collections
import java.util.WeakHashMap

internal object SettingsAccountCardSizeHooker {
    private const val TAG = "ONextBox-AccountCard"
    private const val CARD_LAYOUT = "com.coui.appcompat.cardlist.COUICardListSelectedItemLayout"
    private const val STATE = "settings:account-card-size"

    fun hook(loader: ClassLoader, oxygen15: Boolean = false) {
        val session = Session(loader, oxygen15)
        if (!session.install()) return
        HotReloadLifecycle.register(STATE, capture = session::capture, detach = session::detach,
            restore = session::restore, resumeAfterRejection = session::schedule)
        HotReloadLifecycle.afterCommit { session.restore(HotReloadLifecycle.restoredState(STATE)) }
    }

    private class Session(private val loader: ClassLoader, private val oxygen15: Boolean) {
        private val main = Handler(Looper.getMainLooper())
        private val cards = Collections.synchronizedMap(WeakHashMap<View, SettingsAccountCardGeometry>())
        private var detached = false
        private val active get() = !detached && !HotReloadLifecycle.isRetiring
        private val prefix = "$TAG@${System.identityHashCode(loader)}:"
        private val refresh = Runnable {
            HotReloadLifecycle.withHook({}, { if (active) snapshot().forEach { (_, state) -> apply(state) } })
        }
        private val preferenceRefresh = HostPagePreferenceRefresh(STATE,
            setOf(SettingsAppearanceSettings.ACCOUNT_SIZE, SettingsAppearanceSettings.ACCOUNT_PERCENT), refresh::run)

        fun install(): Boolean = runCatching {
            val preference = loader.loadClass("com.oplus.settings.feature.homepage.user.UserCenterPreference")
            val holder = loader.loadClass("androidx.preference.PreferenceViewHolder")
            val member = if (oxygen15) ModernReflect.findClassIfExists("com.oplus.settings.feature.homepage.MemberPreference", loader) else null
            for (type in listOfNotNull(preference, member)) {
                val bind = type.declaredMethods.firstOrNull { it.name == "onBindViewHolder" && it.parameterTypes.contentEquals(arrayOf(holder)) } ?: continue
                ModernHookRegistry.installFast(prefix + "bind:" + type.name, bind, XposedInterface.Hooker { chain ->
                    val root = chain.getArg(0)?.let { ModernReflect.getObjectField(it, "itemView") } as? View
                    val card = root?.let(::findCard)
                    if (active && card != null) cards.remove(card)?.restore()
                    val result = chain.proceed()
                    if (active && card != null && chain.thisObject?.let(::isHomeAccount) == true) guarded { track(card) }
                    result
                })
            }
            val home = loader.loadClass("com.oplus.settings.feature.homepage.OplusTopLevelSettings")
            ModernHookRegistry.installFast(prefix + "resumed", home.getDeclaredMethod("onResume"), XposedInterface.Hooker { chain ->
                val result = chain.proceed()
                if (active) chain.thisObject?.let { owner -> guarded {
                    (ModernReflect.callMethod(owner, "getView") as? View)?.let(::findCard)?.let(::track)
                } }
                result
            })
            // Recompute the native squeeze mask after a card-height change on newer Settings.
            ModernReflect.findClassIfExists("com.oplus.settings.feature.homepage.user.UserCenterAccountRowOuterLayout", loader)?.let { outer ->
                runCatching {
                    val applyOffset = outer.getDeclaredMethod("applyCollapseOffsetToLayout").apply { isAccessible = true }
                    val layout = outer.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    ModernHookRegistry.installFast(prefix + "layout", layout, XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        if (active && chain.getArg(0) == true) {
                            val settings = SettingsAppearanceSettings.stateXposed()
                            if (settings.accountSize && settings.accountPercent != SettingsAppearanceSettings.DEFAULT_PERCENT) {
                                (chain.thisObject as? View)?.let(::findCard)?.let { card ->
                                    if (cards.containsKey(card)) guarded { applyOffset.invoke(chain.thisObject) }
                                }
                            }
                        }
                        result
                    })
                }.onFailure { HookLog.w(TAG, "Native account collapse mask unavailable; card sizing retained", it) }
            }
            HookLog.i(TAG, "Native account-card size hooks installed")
        }.onFailure {
            ModernHookRegistry.unhookPrefix(prefix)
            HookLog.w(TAG, "Account-card size unavailable; native layout retained", it)
        }.isSuccess

        @SuppressLint("DiscouragedApi")
        private fun findCard(root: View): View? {
            val id = root.resources.getIdentifier("user_center_preference", "id", "com.android.settings")
            return (if (id != 0) root.findViewById<View>(id) else null)
                ?: root.takeIf { it.javaClass.name == CARD_LAYOUT }
                ?: if (oxygen15) root.namedView("iv_avatar_bg")?.let { avatar ->
                    generateSequence(avatar.parent as? View) { it.parent as? View }
                        .firstOrNull { it.javaClass.name == CARD_LAYOUT && it.namedView("tv_content") != null }
                } else null
        }

        private fun isHomeAccount(preference: Any): Boolean {
            val key = ModernReflect.callMethod(preference, "getKey") as? String
            if (oxygen15 && (key == "member_sign" || key == "usercenter_preference")) return true
            if (key !in SettingsHomeCleanupRules.accountKeys) return false
            var parent = ModernReflect.callMethod(preference, "getParent")
            repeat(8) {
                val owner = parent ?: return false
                if (ModernReflect.callMethod(owner, "getKey") == SettingsHomeCleanupRules.ACCOUNT_CATEGORY) return true
                parent = ModernReflect.callMethod(owner, "getParent")
            }
            return false
        }

        @SuppressLint("DiscouragedApi")
        private fun View.namedView(name: String): View? {
            val id = resources.getIdentifier(name, "id", "com.android.settings")
            return if (id == 0) null else findViewById(id)
        }

        private fun track(card: View) {
            val nativeIcon = card.findViewById<View>(android.R.id.icon)
            val avatar = nativeIcon ?: card.namedView("iv_avatar_bg") ?: return
            val params = avatar.layoutParams ?: return
            if (params.width <= 0 || params.height <= 0) return
            val state = cards.getOrPut(card) {
                if (nativeIcon != null) SettingsAccountCardGeometry(card, avatar)
                else SettingsAccountCardGeometry(card, avatar, listOfNotNull(card.namedView("tv_title"), card.namedView("tv_content")),
                    (avatar.parent as? View)?.takeIf { it !== card })
            }
            apply(state)
        }

        private fun apply(state: SettingsAccountCardGeometry) {
            val settings = SettingsAppearanceSettings.stateXposed()
            if (settings.accountSize) state.apply(settings.accountPercent) else state.restore()
        }

        private fun snapshot() = synchronized(cards) { cards.entries.map { it.key to it.value } }
        fun capture(): Array<View> = snapshot().map { it.first }.toTypedArray()
        fun schedule() = HotReloadLifecycle.afterCommit { if (active) { main.removeCallbacks(refresh); main.post(refresh) } }

        fun detach() {
            detached = true
            preferenceRefresh.detach()
            main.removeCallbacksAndMessages(null)
            snapshot().forEach { (_, state) -> state.restore() }
            cards.clear()
        }

        fun restore(saved: Any?) {
            detached = false
            (saved as? Array<*>)?.filterIsInstance<View>()?.forEach { guarded { track(it) } }
            preferenceRefresh.attach()
            schedule()
        }

        private fun guarded(action: () -> Unit) {
            runCatching(action).onFailure { HookLog.w(TAG, "Account-card refresh failed; native contents retained", it) }
        }
    }
}

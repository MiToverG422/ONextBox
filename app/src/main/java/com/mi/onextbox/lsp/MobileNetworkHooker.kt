package com.mi.onextbox.lsp

import io.github.libxposed.api.XposedInterface
import com.mi.onextbox.lsp.compat.HookInterceptor
import com.mi.onextbox.lsp.compat.HookCall
import android.view.View
import android.widget.TextView
import com.mi.onextbox.lsp.compat.ModernHookBridge
import com.mi.onextbox.lsp.compat.ModernReflect
import java.util.concurrent.ConcurrentHashMap

/** Hides selected ColorOS 17 entries from the Mobile network preference page. */
internal object MobileNetworkHooker {
    private const val TAG = "ONextBox-MobileNetwork"
    private const val FRAGMENT_CLASS =
        "com.android.simsettings.activity.OplusSimSettingsActivity\$a"
    private const val PREFERENCE_CLASS = "androidx.preference.Preference"
    private const val PREFERENCE_GROUP_CLASS = "androidx.preference.PreferenceGroup"
    private const val SIM_CARD_PREFERENCE_CLASS =
        "com.android.simsettings.activity.preference.SimSettingInfoPreferenceNoTraffic"
    private const val INLINE_SIM_ADAPTER_CLASS = "n6.d"
    private const val COUI_PREFERENCE_CLASS =
        "com.coui.appcompat.preference.COUIPreference"
    private const val MASKED_PHONE_NUMBER = "••••••••"
    private const val KEY_SIM_NUMBER = "sim_number"

    private val SIM_INFO_FRAGMENT_CLASSES = listOf(
        "com.android.simsettings.activity.OPSimInfoActivity\$a",
        "com.android.simsettings.activity.OplusSimInfoActivity\$a",
    )

    /** Visibility callbacks whose arguments are (type, visible). */
    private val CARRIER_BOOLEAN_VISIBILITY_CALLBACKS = listOf(
        "B", // Video calling (ViLTE)
        "v", // 5G
        "y", // 4.5G
        "z", // VoNR / Vo5G; the OEM keeps the platform-appropriate variant
        "a", // Allow 2G
    )

    /** Visibility callbacks whose arguments are (type, text, visible). */
    private val CARRIER_TEXT_VISIBILITY_CALLBACKS = listOf(
        "e", // Wi-Fi calling
        "j", // VoLTE
        "w", // Preferred network type
    )

    private const val KEY_AI_LINK_BOOST = "ai_link_boost"
    private const val KEY_ROAMING_SERVICE = "roaming_service"
    private const val KEY_ACTIVE_ROAMING_SERVICE = "tsts_roaming_card"
    private const val KEY_DATA_SIM_CARD_SERVICE = "data_sim_card_service"

    private val hookedLoaders = ConcurrentHashMap.newKeySet<Int>()

    fun hook(classLoader: ClassLoader) {
        if (!hookedLoaders.add(System.identityHashCode(classLoader))) return

        val entries = setOf("mobile_network_hide_ai_link_boost", LspConfig.KEY_MOBILE_NETWORK_HIDE_ROAMING_SERVICE,
            "mobile_network_hide_high_data_sim_card")
        SystemUiHookActivation.installReversible("$TAG:entries", entries,
            enabled = { LspConfig.isMobileNetworkHideAiLinkBoostEnabledXposed() ||
                LspConfig.isMobileNetworkHideRoamingServiceEnabledXposed() ||
                LspConfig.isMobileNetworkHideHighDataSimCardEnabledXposed() },
            legacyTarget = { target -> target.declaringClass.classLoader === classLoader &&
                when (target.declaringClass.name) {
                    PREFERENCE_CLASS -> target.name == "setVisible"
                    PREFERENCE_GROUP_CLASS -> target.name == "e"
                    FRAGMENT_CLASS -> target.name == "onCreate" || target.name == "onResume"
                    else -> false
                } },
        ) { installGroup(classLoader, Group.Entries) }
        SystemUiHookActivation.installReversible("$TAG:phone", setOf(LspConfig.KEY_MOBILE_NETWORK_HIDE_PHONE_NUMBER),
            enabled = LspConfig::isMobileNetworkHidePhoneNumberEnabledXposed,
            legacyTarget = { target -> target.declaringClass.classLoader === classLoader &&
                when (target.declaringClass.name) {
                    SIM_CARD_PREFERENCE_CLASS, INLINE_SIM_ADAPTER_CLASS -> target.name == "onBindViewHolder"
                    COUI_PREFERENCE_CLASS -> target.name == "setAssignment"
                    else -> false
                } },
        ) { installGroup(classLoader, Group.Phone) }
        SystemUiHookActivation.installReversible("$TAG:carrier", setOf("mobile_network_force_carrier_options"),
            enabled = LspConfig::isMobileNetworkForceCarrierOptionsEnabledXposed,
            legacyTarget = { target -> target.declaringClass.classLoader === classLoader &&
                target.declaringClass.name in SIM_INFO_FRAGMENT_CLASSES &&
                (target.name in CARRIER_BOOLEAN_VISIBILITY_CALLBACKS || target.name in CARRIER_TEXT_VISIBILITY_CALLBACKS) },
        ) { installGroup(classLoader, Group.Carrier) }
    }

    private enum class Group { Entries, Phone, Carrier }

    private fun installGroup(classLoader: ClassLoader, group: Group) {
        val report = HookInstallReport()
        fun target(name: String): Class<*>? = ModernReflect.findClassIfExists(name, classLoader).also {
            if (it == null) report.missing("class:$name")
        }
        fun install(owner: Class<*>, name: String, callback: XposedInterface.Hooker): Int {
            val target = "${owner.name}#$name"
            var installed = 0
            // Count each success immediately; a failed overload must not hide earlier handles.
            owner.declaredMethods.filter { it.name == name }.forEach { method ->
                runCatching { ModernHookBridge.hookMethodFast(method, callback) }
                    .onSuccess { installed++ }
                    .onFailure { report.missing(method.toGenericString()); log("hook $target overload failed", it) }
            }
            report.record(target, installed)
            return installed
        }
        if (group == Group.Entries) {
            val preferenceClass = target(PREFERENCE_CLASS)
            if (preferenceClass != null) {
                runCatching {
                    install(
                        preferenceClass,
                        "setVisible",
                        HookInterceptor(
                            before = fun(param: HookCall) {
                                val preference = param.thisObject ?: return
                                if (shouldHide(preference)) {
                                    param[0] = false
                                }
                            },
                        ),
                    )
                }.onFailure { log("hook Preference.setVisible failed", it) }
            }

            val preferenceGroupClass =
                target(PREFERENCE_GROUP_CLASS)
            if (preferenceGroupClass != null) {
                // ColorOS 17 shades AndroidX PreferenceGroup.addPreference() to e(). Hiding after
                // insertion also covers entries that the page adds asynchronously.
                runCatching {
                    install(
                        preferenceGroupClass,
                        "e",
                        HookInterceptor(
                            after = fun(param: HookCall) {
                                param.argOrNull(0)?.let(::hideIfNeeded)
                            },
                        ),
                    )
                }.onFailure { log("hook PreferenceGroup.e failed", it) }
            }

            val fragmentClass = target(FRAGMENT_CLASS)
            if (fragmentClass != null) {
                listOf("onCreate", "onResume").forEach { methodName ->
                    runCatching {
                        install(
                            fragmentClass,
                            methodName,
                            HookInterceptor(
                                after = fun(param: HookCall) {
                                    param.thisObject?.let(::applyHiddenEntries)
                                },
                            ),
                        )
                    }.onFailure { log("hook $FRAGMENT_CLASS.$methodName failed", it) }
                }
            }
        }
        if (group == Group.Phone) {
            val simCardClasses = listOf(SIM_CARD_PREFERENCE_CLASS)
            simCardClasses.mapNotNull(::target).forEach { simCardPreferenceClass ->
                runCatching {
                    install(
                        simCardPreferenceClass,
                        "onBindViewHolder",
                        HookInterceptor(
                            after = fun(param: HookCall) {
                                if (!LspConfig.isMobileNetworkHidePhoneNumberEnabledXposed()) return
                                param.argOrNull(0)?.let(::maskPhoneNumbers)
                            },
                        ),
                    )
                }.onFailure { log("hook SIM card number binding failed", it) }
            }

            // SystemUI owns the dialog shell, while ColorOS renders its SIM rows in an embedded
            // com.android.phone surface. Mask the C17 inline adapter output in that process.
            val inlineSimAdapterClass =
                target(INLINE_SIM_ADAPTER_CLASS)
            if (inlineSimAdapterClass != null) {
                runCatching {
                    install(
                        inlineSimAdapterClass,
                        "onBindViewHolder",
                        HookInterceptor(
                            after = fun(param: HookCall) {
                                if (!LspConfig.isMobileNetworkHidePhoneNumberEnabledXposed()) return
                                param.argOrNull(0)?.let(::maskInlinePhoneNumber)
                            },
                        ),
                    )
                }.onFailure { log("hook inline SIM number binding failed", it) }
            }

            val couiPreferenceClass =
                target(COUI_PREFERENCE_CLASS)
            if (couiPreferenceClass != null) {
                runCatching {
                    install(
                        couiPreferenceClass,
                        "setAssignment",
                        HookInterceptor(
                            before = fun(param: HookCall) {
                                if (!LspConfig.isMobileNetworkHidePhoneNumberEnabledXposed()) return
                                val preference = param.thisObject ?: return
                                if (preferenceKey(preference) != KEY_SIM_NUMBER) return
                                if (isLikelyPhoneNumber(param.argOrNull(0) as? CharSequence)) {
                                    param[0] = MASKED_PHONE_NUMBER
                                }
                            },
                        ),
                    )
                }.onFailure { log("hook SIM detail number assignment failed", it) }
            }
        }
        if (group == Group.Carrier) {
            SIM_INFO_FRAGMENT_CLASSES.forEach { className ->
                val simInfoFragment = target(className)
                    ?: return@forEach
                CARRIER_BOOLEAN_VISIBILITY_CALLBACKS.forEach { methodName ->
                    runCatching {
                        install(
                            simInfoFragment,
                            methodName,
                            forceCarrierVisibilityCallback(visibleArgumentIndex = 1),
                        )
                    }.onFailure { log("hook $className.$methodName failed", it) }
                }
                CARRIER_TEXT_VISIBILITY_CALLBACKS.forEach { methodName ->
                    runCatching {
                        install(
                            simInfoFragment,
                            methodName,
                            forceCarrierVisibilityCallback(
                                visibleArgumentIndex = 2,
                                restoreVoiceOverNrAfter = methodName == "j",
                            ),
                        )
                    }.onFailure { log("hook $className.$methodName failed", it) }
                }
            }
        }
        log("Mobile network entry hooks: ${report.summary()}")
    }

    private fun forceCarrierVisibilityCallback(
        visibleArgumentIndex: Int,
        restoreVoiceOverNrAfter: Boolean = false,
    ) =
        HookInterceptor(
            before = fun(param: HookCall) {
                if (!LspConfig.isMobileNetworkForceCarrierOptionsEnabledXposed()) return
                if ((param.argOrNull(0) as? Int) != 1) return
                if (param.argCount > visibleArgumentIndex) {
                    param[visibleArgumentIndex] = true
                }
            },
            after = fun(param: HookCall) {
                if (!restoreVoiceOverNrAfter) return
                if (!LspConfig.isMobileNetworkForceCarrierOptionsEnabledXposed()) return
                if ((param.argOrNull(0) as? Int) != 1) return
                // C17 refreshes VoNR/Vo5G first, then its VoLTE visibility callback removes
                // both entries again. Restore only the variant selected by the OEM feature
                // route; the matching preference already owns the original listener/state.
                param.thisObject?.let { ensureVoiceOverNrOption(it) }
            },
        )

    private fun ensureVoiceOverNrOption(fragment: Any) {
        runCatching {
            val controller = ModernReflect.getObjectField(fragment, "A") ?: return@runCatching
            val featureRouter = ModernReflect.getObjectField(fragment, "L") ?: return@runCatching
            val slotId = ModernReflect.callMethod(controller, "r") as? Int ?: return@runCatching
            val useVonr = ModernReflect.callMethod(featureRouter, "l", slotId) as? Boolean ?: false
            val category = (listOf("f6444f", "f6478f"))
                .firstNotNullOfOrNull { fieldName ->
                    runCatching { ModernReflect.getObjectField(fragment, fieldName) }.getOrNull()
                } ?: return@runCatching
            val vonr = ModernReflect.getObjectField(fragment, "J")
            val vo5g = ModernReflect.getObjectField(fragment, "K")
            val selected = if (useVonr) vonr else vo5g
            val unselected = if (useVonr) vo5g else vonr
            if (unselected != null) ModernReflect.callMethod(category, "i", unselected)
            if (selected != null) ModernReflect.callMethod(category, "e", selected)
        }.onFailure { log("restore VoNR/Vo5G option failed", it) }
    }

    private fun maskPhoneNumbers(holder: Any) {
        val itemView = runCatching {
            ModernReflect.getObjectField(holder, "itemView") as? View
        }.getOrNull() ?: return
        val resources = itemView.resources
        val packageName = itemView.context.packageName
        for (slot in 1..2) {
            val summaryId = resources.getIdentifier(
                "simsetting_summary$slot",
                "id",
                packageName,
            )
            if (summaryId == 0) continue
            val summary = itemView.findViewById<TextView>(summaryId) ?: continue
            if (!isLikelyPhoneNumber(summary.text)) continue
            summary.text = MASKED_PHONE_NUMBER

            // The OEM card also concatenates the number into its accessibility description.
            // Keep only the SIM title so the hidden value cannot still be read by TalkBack.
            val cardId = resources.getIdentifier("sim_info_slot_$slot", "id", packageName)
            val titleId = resources.getIdentifier("simsetting_title$slot", "id", packageName)
            val card = if (cardId == 0) null else itemView.findViewById<View>(cardId)
            val title = if (titleId == 0) null else itemView.findViewById<TextView>(titleId)
            card?.contentDescription = title?.text
        }
    }

    private fun maskInlinePhoneNumber(holder: Any) {
        val itemView = runCatching {
            ModernReflect.getObjectField(holder, "itemView") as? View
        }.getOrNull() ?: return
        val numberId = itemView.resources.getIdentifier(
            KEY_SIM_NUMBER,
            "id",
            itemView.context.packageName,
        )
        if (numberId == 0) return
        val numberView = itemView.findViewById<TextView>(numberId) ?: return
        if (!isLikelyPhoneNumber(numberView.text)) return
        numberView.text = MASKED_PHONE_NUMBER
        numberView.contentDescription = MASKED_PHONE_NUMBER
    }

    private fun isLikelyPhoneNumber(value: CharSequence?): Boolean {
        val text = value?.toString()?.trim().orEmpty()
        if (text.count(Char::isDigit) < 5) return false
        return text.all { character ->
            character.isDigit() ||
                character.isWhitespace() ||
                character in "+-()[]./*#••" ||
                Character.getType(character) == Character.FORMAT.toInt()
        }
    }

    private fun applyHiddenEntries(fragment: Any) {
        hiddenKeys().forEach { key ->
            runCatching {
                ModernReflect.callMethod(fragment, "findPreference", key)
            }.getOrNull()?.let(::hideIfNeeded)
        }
    }

    private fun hideIfNeeded(preference: Any) {
        if (!shouldHide(preference)) return
        runCatching {
            ModernReflect.callMethod(preference, "setVisible", false)
        }.onFailure { log("hide Mobile network preference failed", it) }
    }

    private fun shouldHide(preference: Any): Boolean {
        val key = preferenceKey(preference) ?: return false
        return when (key) {
            KEY_AI_LINK_BOOST -> LspConfig.isMobileNetworkHideAiLinkBoostEnabledXposed()
            KEY_ROAMING_SERVICE,
            KEY_ACTIVE_ROAMING_SERVICE ->
                LspConfig.isMobileNetworkHideRoamingServiceEnabledXposed()
            KEY_DATA_SIM_CARD_SERVICE ->
                LspConfig.isMobileNetworkHideHighDataSimCardEnabledXposed()
            else -> false
        }
    }

    private fun preferenceKey(preference: Any): String? = runCatching {
        ModernReflect.callMethod(preference, "getKey") as? String
    }.getOrNull()

    private fun hiddenKeys(): Set<String> = buildSet {
        if (LspConfig.isMobileNetworkHideAiLinkBoostEnabledXposed()) {
            add(KEY_AI_LINK_BOOST)
        }
        if (LspConfig.isMobileNetworkHideRoamingServiceEnabledXposed()) {
            add(KEY_ROAMING_SERVICE)
            add(KEY_ACTIVE_ROAMING_SERVICE)
        }
        if (LspConfig.isMobileNetworkHideHighDataSimCardEnabledXposed()) {
            add(KEY_DATA_SIM_CARD_SERVICE)
        }
    }

    private fun log(message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            HookLog.i(TAG, message)
        } else {
            HookLog.w(TAG, message, throwable)
        }
    }
}

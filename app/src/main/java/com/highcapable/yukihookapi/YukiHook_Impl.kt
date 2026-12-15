package com.highcapable.yukihookapi

import com.mi.onextbox.BuildConfig

/**
 * Metadata normally emitted with Yuki's generated entry. Our API 102 entry is
 * handwritten for the v5 handoff, so reuse the APK's reproducible build time.
 */
internal object YukiHook_Impl {
    val compiledTimestamp: Long get() = BuildConfig.APP_BUILD_TIMESTAMP
    val legacyModuleStatusClassName: String get() = ""
}

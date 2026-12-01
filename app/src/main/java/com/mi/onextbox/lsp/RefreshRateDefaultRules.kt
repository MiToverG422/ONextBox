package com.mi.onextbox.lsp

import android.content.pm.ApplicationInfo

/**
 * Pure rules for the "default high refresh rate" feature (no Android or OEM objects here).
 *
 * OEM layout (oplus-services, OplusRefreshRateUtils / PreferredRefreshRateData):
 * - Rate ids: 1=90, 2=60, 3=120, 4=144, 5=72, 6=30, 7=165, 8=185 Hz.
 * - Per-app arrays are indexed by setting-mode slot; slot 4 is the extreme-high mode.
 * - A user override of 0 means "not set".
 */
internal object RefreshRateDefaultRules {
    const val EXTREME_SLOT = 4
    val CHOICES_HZ = listOf(120, 144, 165)

    fun rateId(hz: Int): Int = when (hz) {
        120 -> 3
        144 -> 4
        165 -> 7
        else -> 0
    }

    fun hzOf(rateId: Int): Int = when (rateId) {
        1 -> 90
        2 -> 60
        3 -> 120
        4 -> 144
        5 -> 72
        6 -> 30
        7 -> 165
        8 -> 185
        else -> 0
    }

    /**
     * The rate id to put into the app's extreme-high slot, or null to keep the OEM data as is.
     * Kept as is: feature off, a user per-app choice, OEM low-frequency/low-rate apps.
     */
    fun replacement(
        chosenHz: Int,
        userOverrideId: Int,
        originalSlotId: Int,
        lowFrequency: Boolean,
        appLowRefreshRate: Int,
    ): Int? {
        val id = rateId(chosenHz)
        if (id == 0) return null
        if (userOverrideId != 0) return null
        if (lowFrequency || appLowRefreshRate > 0) return null
        val originalHz = hzOf(originalSlotId)
        if (originalHz in 1..119) return null
        return id
    }

    /** System surfaces handled separately, and categories that keep the OEM policy. */
    fun excludedPackage(packageName: String): Boolean =
        packageName in SYSTEM_SURFACES || packageName in VIDEO_PACKAGES

    @Suppress("DEPRECATION")
    fun excludedApp(category: Int, flags: Int): Boolean =
        category == ApplicationInfo.CATEGORY_GAME ||
            category == ApplicationInfo.CATEGORY_VIDEO ||
            flags and ApplicationInfo.FLAG_IS_GAME != 0

    private val SYSTEM_SURFACES = setOf(
        "android",
        "com.android.systemui",
        "com.android.launcher",
    )

    /** Video players that do not declare CATEGORY_VIDEO; they keep the OEM (content-rate) policy. */
    private val VIDEO_PACKAGES = setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids",
        "com.netflix.mediaclient",
        "com.disney.disneyplus",
        "com.amazon.avod.thirdpartyclient",
        "com.wbd.stream",
        "com.plexapp.android",
        "org.videolan.vlc",
        "org.xbmc.kodi",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
        "com.coloros.video",
        "com.oplus.video",
        "com.oneplus.video",
        "tv.danmaku.bili",
        "com.bilibili.app.in",
        "com.ss.android.ugc.aweme",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.smile.gifmaker",
        "com.kuaishou.nebula",
        "com.tencent.qqlive",
        "com.qiyi.video",
        "com.youku.phone",
        "net.cj.cjhv.gs.tving",
        "kr.co.captv.pooqV2",
        "com.frograms.wplay",
        "com.coupang.mobile.play",
    )
}

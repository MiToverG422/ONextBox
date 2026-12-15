package com.mi.onextbox.lsp

import com.mi.onextbox.lsp.SoftwareUpdateFeature.*

/** Each callback lives only while at least one of its consumers is enabled. */
internal object SoftwareUpdateRoutes {
    val menu = setOf(ShowLocalInstall, PackageDetails)

    fun forTarget(name: String): Set<SoftwareUpdateFeature> = when (name) {
        "root" -> setOf(HideRoot)
        "bootloaderReport", "bootloaderGuard", "localPicker", "localPreflight" -> setOf(HideBootloader)
        "report" -> setOf(HideRoot, HideBootloader, BlockSystemFiles)
        "downloadGate", "downloadJob" -> setOf(DisableAutoDownload)
        "nightGate" -> setOf(DisableNightInstall)
        "versionQuery", "versionResult" -> setOf(BlockSystemUpdate)
        "mergedOpex", "opexRequest" -> setOf(BlockSystemFiles)
        "worker" -> setOf(BlockSystemUpdate, DisableAutoDownload, DisableNightInstall)
        "service" -> setOf(DisableAutoDownload, DisableNightInstall)
        "downloadRecommendation", "nightRecommendation" -> setOf(HideRecommendations)
        "updatePopup" -> setOf(HideUpdatePopup)
        "developerMenuRead" -> setOf(ShowLocalInstall)
        else -> error("Unknown updater target: $name")
    }
}

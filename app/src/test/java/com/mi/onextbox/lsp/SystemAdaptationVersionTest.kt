package com.mi.onextbox.lsp

import org.junit.Assert.*
import org.junit.Test

class SystemAdaptationVersionTest {
    @Test fun supportsOnlyColorOs17() {
        assertNull(detect("ro.build.version.oplusrom" to "V16.1.0"))
        assertEquals(SystemAdaptationVersion.ColorOs17, detect("ro.build.version.oplusrom" to "V17.0.0"))
    }

    @Test fun pkx110ColorOs1702UsesTheColorOs17Profile() {
        assertEquals(SystemAdaptationVersion.ColorOs17, detect("ro.build.display.id" to "PKX110_17.0.2.300"))
        assertEquals(SystemAdaptationVersion.ColorOs17, detect("ro.build.version.oplusrom" to "V17.0.2.300"))
        assertEquals(SystemAdaptationVersion.ColorOs17, detect("ro.build.version.oplusrom.display" to "ColorOS 17.0.2"))
        assertNull(detect("ro.build.version.oplusrom.display" to "OxygenOS 17.0.2"))
    }

    @Test fun publicDisplayVersionTakesPriorityOverTheUnderlyingRomVersion() {
        assertEquals(SystemAdaptationVersion.ColorOs17, detect(
            "ro.build.version.oplusrom.display" to " ColorOS 17.0 ",
            "ro.build.version.oplusrom" to "V16.1.0",
        ))
    }

    @Test fun displayVersionKeepsPriorityWhenConfidentialMetadataIsActive() {
        for (flag in listOf("ro.version.confidential", "persist.version.confidential")) {
            assertNull(flag, detect(
                flag to "TRUE",
                "ro.build.version.oplusrom.confidential" to "V17.0.0",
                "ro.build.version.oplusrom.display" to "16.0",
                "ro.build.version.oplusrom" to "V17.0.0",
            ))
        }
    }

    @Test fun normalRomPropertiesTakePriorityOverConfidentialFallback() {
        assertNull(detect(
            "ro.version.confidential" to "true",
            "ro.build.version.oplusrom.confidential" to "V17.0.0",
            "ro.build.version.oplusrom" to "V16.1.0",
        ))
    }

    @Test fun activeConfidentialVersionCanFillInMissingPublicMetadata() {
        for (flag in listOf("ro.version.confidential", "persist.version.confidential")) {
            assertEquals(flag, SystemAdaptationVersion.ColorOs17, detect(
                flag to "true",
                "ro.build.version.oplusrom.confidential" to "V17.0.0",
                "ro.build.version.oplusrom.display" to "V1.0.0",
            ))
        }
    }

    @Test fun inactiveConfidentialVersionDoesNotOverrideThePublicRomVersion() {
        assertNull(detect(
            "ro.version.confidential" to "false",
            "ro.build.version.oplusrom.confidential" to "V17.0.0",
            "ro.build.version.oplusrom" to "V16.1.0",
        ))
    }

    @Test fun missingOrMalformedRomPropertiesAllowLowerPriorityDetection() {
        assertNull(SystemAdaptationDetection.detect({ null }))
        assertNull(detect(
            "ro.build.version.oplusrom.display" to " ",
            "ro.build.version.oplusrom" to "unavailable",
            "ro.build.display.id" to "PMA110_16.0.10.501(CN01)",
        ))
    }

    @Test fun failedPropertyReadsDoNotPreventRemainingPropertiesFromBeingDetected() {
        assertNull(SystemAdaptationDetection.detect({ key ->
            if (key == "ro.build.version.oplusrom") "V16.1.0" else throw SecurityException(key)
        }))
        assertNull(SystemAdaptationDetection.detect({ throw SecurityException(it) }))
    }

    @Test fun placeholderVersionsContinueThroughFallbackMetadata() {
        for (displayVersion in listOf("V1.0.0", "unknown")) {
            assertEquals(SystemAdaptationVersion.ColorOs17, detect(
                "ro.build.version.oplusrom.display" to displayVersion,
                "ro.build.version.oplusrom" to "V17.0.0",
            ))
        }
        assertNull(detect(
            "ro.build.version.oplusrom.display" to "ColorOS 18.0",
            "ro.build.version.oplusrom" to "V1.0.0",
            "ro.build.display.id" to "PMA110_18.0.0.101(CN01)",
        ))
    }

    @Test fun firmwareDisplayCanDetectTheVersionWhenRomPropertiesAreUnavailable() {
        assertNull(detect(
            "ro.build.display.id" to "PMA110_16.0.10.501(CN01)",
        ))
        assertEquals(SystemAdaptationVersion.ColorOs17, SystemAdaptationDetection.detect(
            property = { null },
            buildDisplay = "PMA110_17.0.0.101(CN01)",
        ))
        assertNull(SystemAdaptationDetection.detect(
            property = { throw IllegalStateException(it) },
            buildDisplay = "PMA110_16.0.10.501(CN01)",
        ))
    }

    @Test fun firmwareDisplayCannotOverrideAnExplicitRomVersion() {
        assertEquals(SystemAdaptationVersion.ColorOs17, SystemAdaptationDetection.detect(
            property = mapOf("ro.build.version.oplusrom" to "V17.0.0")::get,
            buildDisplay = "PMA110_16.0.10.501(CN01)",
        ))
    }

    @Test fun androidReleaseAndInternalOtaNumberAreNotColorOsVersions() {
        assertNull(detect(
            "ro.build.version.release" to "17",
            "ro.build.version.sdk" to "37",
            "ro.build.display.id" to "PMA110_11.C.10_0100_202610250000",
        ))
        assertNull(SystemAdaptationDetection.detect({ null }, "PMA110_11.C.10_0100_202610250000"))
    }

    @Test fun unsupportedSystemsDoNotFallThroughToInternalVersions() {
        for (other in listOf("OxygenOS 15.0", "OxygenOS 17.0", "ColorOS 16.1", "ColorOS 18.0")) {
            assertNull(other, detect(
                "ro.build.version.oplusrom.display" to other,
                "ro.build.version.oplusrom" to "V17.0.0",
                "ro.build.display.id" to "PMA110_17.0.0.101(CN01)",
            ))
        }
        assertNull(SystemAdaptationDetection.detect({ null }, "unknown"))
    }

    private fun detect(vararg properties: Pair<String, String>): SystemAdaptationVersion? =
        SystemAdaptationDetection.detect(properties.toMap()::get)
}

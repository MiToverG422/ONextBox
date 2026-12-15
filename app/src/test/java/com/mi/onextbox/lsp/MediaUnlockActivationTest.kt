package com.mi.onextbox.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUnlockActivationTest {
    @Test fun cameraAndGalleryWatchEveryGateAndOnlyTheRequiredSharedStyles() {
        for (app in MediaUnlockCatalog.App.entries) {
            val expected = MediaUnlockCatalog.gatesByApp.getValue(app).values
                .flatMap { it.optionKeys }.toMutableSet()
            if (app == MediaUnlockCatalog.App.Camera) {
                expected.addAll(MediaUnlockCatalog.sharedStyleOptions.map { it.key })
            }
            val keys = MediaUnlockSettings.watchedKeys(app)
            assertEquals(expected, keys)
            assertFalse(MediaWatermarkSettings.ENABLED in keys)
            assertTrue(keys.all { it in MediaUnlockCatalog.keys })
        }
    }
}

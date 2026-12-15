package com.mi.onextbox.lsp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherNumberBadgeTargetsTest {
    private val reader = "Landroid/app/OplusNotificationManager;->isNumbadgeSupport(Ljava/lang/String;I)Z"
    private val writer = "Landroid/app/OplusNotificationManager;->setNumbadgeSupport(Ljava/lang/String;IZ)V"

    @Test fun supportsBothBackendArgumentOrdersOnlyWhenTheFrameworkQueryIsPresent() {
        val uidFirst = listOf("int", "java.lang.String")
        assertTrue(LauncherNumberBadgeHooker.isBackendReader(uidFirst, listOf(reader, reader)))
        assertTrue(LauncherNumberBadgeHooker.isBackendReader(uidFirst.reversed(), listOf(reader)))
        assertFalse(LauncherNumberBadgeHooker.isBackendReader(uidFirst, listOf(writer)))
        assertFalse(LauncherNumberBadgeHooker.isBackendReader(uidFirst, emptyList()))
        assertFalse(LauncherNumberBadgeHooker.isBackendReader(uidFirst + "boolean", listOf(reader)))
    }
}

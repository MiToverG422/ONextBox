package com.mi.onextbox.lsp

import android.content.DialogInterface
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStartDialogTargetsTest {
    @Suppress("UNUSED_PARAMETER")
    private class Dialog {
        fun o(id: Int, listener: DialogInterface.OnClickListener, checked: Boolean) = Unit
        fun r(id: Int, listener: DialogInterface.OnClickListener, checked: Boolean) = Unit
        fun o(id: String, listener: DialogInterface.OnClickListener, checked: Boolean) = Unit
    }

    @Test fun obfuscatedDialogLeavesOneTimeAndStringButtonsUntouched() {
        val methods = Dialog::class.java.declaredMethods
        val allow = methods.single { it.name == "o" && it.parameterTypes[0] == Int::class.javaPrimitiveType }
        assertTrue(AppStartDialogTargets.isButton("fk", allow))
        assertTrue(AppStartDialogTargets.isButton("com.coui.appcompat.dialog.e", allow))
        assertFalse(AppStartDialogTargets.isButton("unrelated", allow))
        for (other in methods.filterNot { it == allow }) assertFalse(AppStartDialogTargets.isButton("fk", other))
    }

    @Test fun recordWriterNeedsTheMatchingOwnerNameAndServiceField() {
        assertTrue(AppStartDialogTargets.isServiceWriter("jb1", "c", true))
        assertTrue(AppStartDialogTargets.isServiceWriter("s9.d", "d", true))
        assertFalse(AppStartDialogTargets.isServiceWriter("jb1", "c", false))
        assertFalse(AppStartDialogTargets.isServiceWriter("jb1", "d", true))
        assertFalse(AppStartDialogTargets.isServiceWriter("s9.d", "c", true))
    }
}

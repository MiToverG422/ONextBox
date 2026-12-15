package com.mi.onextbox.lsp

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dalvik.system.PathClassLoader
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherGridApplyTargetsTest {
    @Test fun installedLauncherMigrationTargetsResolveWithoutStartingAMigration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = runCatching {
            context.packageManager.getApplicationInfo("com.android.launcher",
                PackageManager.ApplicationInfoFlags.of(PackageManager.GET_SHARED_LIBRARY_FILES.toLong()))
        }.getOrNull()
        assumeNotNull(info)
        val installed = requireNotNull(info)
        val paths = listOf(installed.sourceDir) + installed.splitSourceDirs.orEmpty() +
            installed.sharedLibraryFiles.orEmpty()
        val loader = PathClassLoader(paths.joinToString(File.pathSeparator), ClassLoader.getSystemClassLoader())
        val resolved = LauncherGridApplyTargets.resolve(loader, installed.sourceDir)
        assertEquals(LauncherGridApplyTargets.SCHEMA_SIZE, resolved.values.size)
        assertLauncherGridMigrationSignature(resolved)
        assertSame(resolved.taskConstructor.declaringClass, resolved.completed.declaringClass)
        assertArrayEquals(arrayOf(Any::class.java), resolved.completed.parameterTypes)
        assertEquals(Void.TYPE, resolved.completed.returnType)
        assertFalse(Modifier.isStatic(resolved.completed.modifiers))
        assertFalse(Modifier.isAbstract(resolved.completed.modifiers))
    }
}

internal fun assertLauncherGridMigrationSignature(targets: LauncherGridApplyTargets) {
    val parameters = targets.apply.parameterTypes
    val names = parameters.map { it.name }
    val required = listOf("com.android.launcher.Launcher", "int", "int")
    assertTrue("Unexpected grid migration signature $names", names == required || names == required + "boolean")
    assertArrayEquals(parameters, targets.taskConstructor.parameterTypes)
}

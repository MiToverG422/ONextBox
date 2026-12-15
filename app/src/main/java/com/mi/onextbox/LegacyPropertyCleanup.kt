package com.mi.onextbox

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.topjohnwu.superuser.Shell
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Only the foreground app calls this, after its normal Root check succeeds. */
internal object LegacyPropertyCleanup {
    private const val ASSET = "cleanup-onextbox-props.sh"
    private const val TAG = "ONextBox-Cleanup"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attempted = AtomicBoolean()

    fun onRootReady(app: Context) {
        if (!attempted.compareAndSet(false, true)) return
        scope.launch {
            try {
                val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0))
                if (info.firstInstallTime == info.lastUpdateTime) return@launch
                // Same-version reinstalls can change the APK without changing versionCode.
                val update = info.lastUpdateTime.toString()
                val marker = File(app.noBackupFilesDir, "legacy-property-cleanup")
                if (marker.isFile && marker.readText() == update) return@launch

                // Reuse the app's live session. Never start su for this migration.
                val shell = Shell.getCachedShell()?.takeIf { it.isRoot && it.isAlive }
                if (shell == null) {
                    attempted.set(false)
                    return@launch
                }
                val script = app.assets.open(ASSET).bufferedReader().use { it.readText() }
                // Scan both stores without writing property backups. Keep exit, umask
                // and shell options local to the child, with no writable script on disk.
                val command = "/system/bin/sh -s -- --apply-no-backup >/dev/null 2>&1 <<'ONEXTBOX_CLEANUP'\n" +
                    script + "\nONEXTBOX_CLEANUP"
                if (shell.newJob().add(command).exec().isSuccess) {
                    marker.writeText(update)
                } else {
                    Log.w(TAG, "Cleanup incomplete, retry on next launch")
                }
            } catch (error: Exception) {
                Log.w(TAG, "Cleanup deferred: ${error.javaClass.simpleName}")
            }
        }
    }
}

package com.mi.onextbox.ui.common

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * 외부 KernelSU 모듈 "Refresh165"(refresh165_native_c)를 켜고 끄는 도우미.
 * 모듈 zip은 앱에 들어 있지 않다. 사용자가 처음 켤 때 고른 zip을 앱 내부에 복사해 두고 그 파일로 설치한다.
 * KernelSU 관리자에서 직접 설치한 경우도 같은 모듈 ID라 그대로 켜고 끌 수 있다.
 * 모든 함수는 루트 셸을 쓰므로 IO 스레드에서 부른다. 변경은 재부팅 후 적용된다.
 */
internal object Refresh165Module {
    const val ID = "refresh165_native_c"
    private const val TAG = "Refresh165Module"
    private const val KSUD = "/data/adb/ksud"
    private const val MODULE_DIR = "/data/adb/modules/$ID"
    private const val UPDATE_DIR = "/data/adb/modules_update/$ID"
    private const val FAILURE_LOG = "/data/adb/refresh165_native_c/last-install-failure.log"

    enum class State { Unavailable, NotInstalled, Enabled, Disabled }

    fun state(): State {
        val result = ShellLogger.exec(
            TAG,
            "if [ ! -x $KSUD ]; then echo unavailable; " +
                "elif [ ! -d $MODULE_DIR ] && [ ! -d $UPDATE_DIR ]; then echo none; " +
                "elif [ -f $MODULE_DIR/disable ] || [ -f $MODULE_DIR/remove ]; then echo disabled; " +
                "else echo enabled; fi",
        )
        return when (result.out.lastOrNull()?.trim()) {
            "none" -> State.NotInstalled
            "enabled" -> State.Enabled
            "disabled" -> State.Disabled
            else -> State.Unavailable
        }
    }

    fun storedZip(context: Context) = File(context.filesDir, "refresh165/module.zip")

    fun storeZip(context: Context, uri: Uri) {
        val target = storedZip(context)
        target.parentFile?.mkdirs()
        val partial = File(target.parentFile, "module.zip.part")
        checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open the selected file" }.use { input ->
            partial.outputStream().use { input.copyTo(it) }
        }
        check(partial.renameTo(target)) { "Cannot save the selected file" }
    }

    /** 실패하면 모듈 설치 로그의 마지막 줄을 담은 예외를 돌려준다. */
    fun install(context: Context): Result<Unit> {
        val zip = storedZip(context)
        if (!zip.isFile) return Result.failure(IllegalStateException("Module zip is missing"))
        val result = ShellLogger.exec(TAG, "$KSUD module install '${zip.absolutePath}' 2>&1")
        if (result.isSuccess) return Result.success(Unit)
        val failure = ShellLogger.exec(TAG, "head -n 1 $FAILURE_LOG 2>/dev/null").out.firstOrNull()
        val reason = failure ?: (result.out + result.err).lastOrNull { it.isNotBlank() } ?: "exit ${result.code}"
        return Result.failure(IllegalStateException(reason.trim().removePrefix("- ")))
    }

    fun setEnabled(enabled: Boolean): Result<Unit> {
        val result = ShellLogger.exec(TAG, "$KSUD module ${if (enabled) "enable" else "disable"} $ID 2>&1")
        return if (result.isSuccess) Result.success(Unit)
        else Result.failure(IllegalStateException(result.out.lastOrNull() ?: "exit ${result.code}"))
    }
}

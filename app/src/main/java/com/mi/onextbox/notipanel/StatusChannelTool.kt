package com.mi.onextbox.notipanel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.IBinder

/**
 * 사이드바 상주 알림 채널 끄기.
 * 서비스는 포그라운드로 계속 돌아야 하므로 알림 자체는 붙어 있어야 하지만, 채널을 꺼 두면 화면에는 안 보인다.
 * ColorOS 설정 화면은 포그라운드 서비스 채널을 못 끄게 막아 두어서,
 * BadgeTool 과 같은 방식(루트 app_process → 시스템 알림 서비스)으로 사용자 설정처럼 꺼 둔다.
 * 실패해도(ROM이 거부해도) 알림이 그대로 보일 뿐 서비스 동작에는 영향 없음.
 */
object StatusChannelTool {
    /** 루트 셸에서 실행 */
    fun hide(ctx: Context, channelId: String, channelName: String) {
        val apk = ctx.applicationInfo.sourceDir
        RootShell.run(
            "CLASSPATH=$apk app_process /system/bin ${StatusChannelTool::class.java.name} " +
                "${ctx.packageName} ${ctx.applicationInfo.uid} ${quote(channelId)} ${quote(channelName)} >/dev/null 2>&1"
        )
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** app_process 로 루트 권한에서 실행되는 부분: args = 패키지, uid, 채널 id, 채널 이름 */
    @JvmStatic
    fun main(args: Array<String>) {
        runCatching {
            val b = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java).invoke(null, "notification") as IBinder
            val inm = Class.forName("android.app.INotificationManager\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, b)!!
            val channel = NotificationChannel(args[2], args[3], NotificationManager.IMPORTANCE_NONE).apply {
                setShowBadge(false)
            }
            inm.javaClass.getMethod(
                "updateNotificationChannelForPackage",
                String::class.java, Int::class.javaPrimitiveType, NotificationChannel::class.java,
            ).invoke(inm, args[0], args[1].toInt(), channel)
        }
    }
}

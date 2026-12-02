package com.mi.onextbox.notipanel

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/** 폰에 온 알림을 받아서 NotificationStore 에 넣어주는 서비스 */
class NotiListenerService : NotificationListenerService() {

    companion object {
        fun hasAccess(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, NotiListenerService::class.java))

        fun bindIfGranted(context: Context) {
            if (OverlayService.instance == null) return
            if (!hasAccess(context)) {
                NotificationStore.service?.let { NotificationStore.binding.disconnected(it) }
                return
            }
            if (NotificationStore.connected) return
            try {
                requestRebind(ComponentName(context, NotiListenerService::class.java))
            } catch (_: SecurityException) {
                // Access was revoked between the check and the bind request.
            }
        }

    }

    internal fun unbindFromSystem() {
        try {
            requestUnbind()
        } catch (failure: RuntimeException) {
            Log.w("ONextBox-NotiPanel", "Unable to unbind notification listener", failure)
        }
    }

    override fun onListenerConnected() {
        NotificationStore.binding.connected(this, OverlayService.instance != null)
    }

    override fun onListenerDisconnected() {
        NotificationStore.binding.disconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    private fun refresh() {
        if (NotificationStore.service === this) NotificationStore.resync()
    }
}

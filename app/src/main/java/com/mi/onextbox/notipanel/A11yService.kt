package com.mi.onextbox.notipanel

import com.mi.onextbox.R

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * 접근성 서비스
 * 1) 지금 화면에 떠 있는 앱이 홈(런처)인지 알려줌 → 홈이 아니면 아이콘을 옆으로 숨김
 * 2) 더블 터치 시 화면 끄기
 */
class A11yService : AccessibilityService() {

    companion object {
        var instance: A11yService? = null
            private set
        private var bound: A11yService? = null
        private val shotExecutor = Dispatchers.Default.asExecutor()

        fun setPanelActive(active: Boolean) {
            bound?.subscribe(active)
        }

        /** 시스템 설정에 접근성이 켜져 있는지 (재부팅 직후 아직 연결 전이어도 true) */
        fun isEnabledInSettings(c: android.content.Context): Boolean {
            val list = android.provider.Settings.Secure.getString(
                c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val full = "${c.packageName}/${A11yService::class.java.name}"
            val short = "${c.packageName}/.notipanel.A11yService"
            return list.split(':').any { it.equals(full, true) || it.equals(short, true) }
        }

        /** 현재 홈 화면인지 */
        var onHome = true
            private set

        /** 루트 예비 감지 결과 반영 (접근성이 꺼져 있을 때만) */
        var rootLastPkg = "-"
            private set

        fun reportFromRoot(pkg: String, homePkgs: Set<String>) {
            if (instance != null) return
            if (pkg == "com.mi.onextbox" || pkg == "com.android.systemui") return
            val changedPkg = pkg != rootLastPkg
            rootLastPkg = pkg
            if (changedPkg) pkgListener?.invoke()
            val home = pkg in homePkgs
            if (home != onHome) {
                onHome = home
                listeners.toList().forEach { it(home) }
            }
        }

        /** 설정 화면 표시용 */
        fun status(c: android.content.Context): String {
            val yn = c.getString(if (onHome) R.string.np_yes else R.string.np_no)
            val i = instance ?: return c.getString(R.string.np_a11y_status_off, rootLastPkg, yn)
            return c.getString(R.string.np_a11y_status_on, i.lastPkg, yn, i.homePkgs.joinToString())
        }

        private val listeners = mutableSetOf<(Boolean) -> Unit>()

        /** 상단 알림창/빠른 설정이 내려와 있는지 */
        var shadeOpen = false
            private set

        /** 앞 화면 앱이 바뀔 때 (상태 알림 갱신용) */
        var pkgListener: (() -> Unit)? = null
        /** 화면이 스크롤될 때 */
        var scrollListener: (() -> Unit)? = null

        fun currentPkg(): String = instance?.lastPkg ?: rootLastPkg

        /** 접근성 켜짐/꺼짐 알림 (터치 아이콘 창을 다시 붙이기 위해) */
        var onConnectionChanged: (() -> Unit)? = null
        fun addListener(l: (Boolean) -> Unit) { listeners += l }
        fun removeListener(l: (Boolean) -> Unit) { listeners -= l }

        /** 화면 끄기: 접근성 → 실패 시 루트 */
        fun lockScreen(): Boolean {
            if (instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true) return true
            return runCatching {
                Runtime.getRuntime().exec(arrayOf("su", "-c", "input keyevent 223")).waitFor() == 0
            }.getOrDefault(false)
        }
    }

    private var homePkgs = setOf<String>()
    @Volatile private var captureSession: Any? = null

    // 이 앱들이 앞에 와도 홈 상태를 바꾸지 않음 (알림창, 키보드, 우리 패널)
    private val ignore = setOf("com.android.systemui", "android")

    override fun onServiceConnected() {
        bound = this
        subscribe(OverlayService.instance != null)
    }

    private fun subscribe(active: Boolean) {
        if (!active) {
            mainHandler.removeCallbacksAndMessages(null)
            forgetActiveConnection()
        }
        // Android keeps the user's enabled service bound. A zero mask and no interactive
        // windows flag let the system stop delivering window/scroll events while inactive.
        try {
            setCacheEnabled(active)
            val info = serviceInfo ?: return
            val mask = if (active) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED else 0
            val windowFlag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            val flags = if (active) info.flags or windowFlag else info.flags and windowFlag.inv()
            if (info.eventTypes != mask || info.flags != flags) {
                info.eventTypes = mask
                info.flags = flags
                serviceInfo = info
            }
        } catch (failure: RuntimeException) {
            Log.w("ONextBox-NotiPanel", "Unable to update accessibility subscription", failure)
            return
        }
        if (active) {
            if (instance === this) return
            captureSession = Any()
            instance = this
            homePkgs = findHomePackages()
            onHome = homeVisibleNow()
            shadeOpen = isShadeOpen()
            onConnectionChanged?.invoke()
        }
    }

    private fun forgetActiveConnection() {
        captureSession = null
        if (instance !== this) return
        instance = null
        onHome = true
        shadeOpen = false
        lastPkg = "-"
        if (OverlayService.instance != null) onConnectionChanged?.invoke()
    }

    private fun disconnect() {
        if (bound === this) bound = null
        forgetActiveConnection()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun findHomePackages(): Set<String> = queryHomePackages(this)

    /** 설정 화면 표시용: 마지막으로 감지한 앞 화면 앱 */
    var lastPkg: String = "-"
        private set

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (instance !== this || e == null) return
        // 스크롤: 사이드바 명암 다시 재기용 신호만 보내고 끝 (가벼움)
        if (e.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) { scrollListener?.invoke(); return }
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            e.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return

        // 1순위: 실제 화면에 떠 있는 맨 위 '앱' 창의 패키지
        // 2순위: 이벤트를 보낸 패키지
        // 상단 알림창이 내려왔는지 먼저 확인 (알림창은 시스템UI라 아래에서 걸러지므로)
        val shade = isShadeOpen()
        if (shade != shadeOpen) {
            shadeOpen = shade
            listeners.toList().forEach { it(onHome) }
        }

        val evPkg = e.packageName?.toString()
        if (homePkgs.isEmpty()) homePkgs = findHomePackages()
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && evPkg != null && evPkg in homePkgs) {
            lastPkg = evPkg
            if (!onHome) { onHome = true; listeners.toList().forEach { it(true) } }
            return
        }

        val pkg = topAppPackage() ?: evPkg ?: return
        if (pkg == packageName || pkg in ignore) return
        if (isIme(pkg)) return
        val changedPkg = pkg != lastPkg
        lastPkg = pkg
        if (changedPkg) pkgListener?.invoke()
        if (homePkgs.isEmpty()) homePkgs = findHomePackages()
        // 홈 제스처를 시작하는 순간(앱 뒤로 런처 창이 보이기 시작) 바로 홈으로 판단
        val home = pkg in homePkgs || launcherVisible()
        if (home != onHome) {
            onHome = home
            listeners.toList().forEach { it(home) }
        }
    }

    /** 시스템UI 창이 화면 절반 이상을 덮고 있으면 알림창/빠른 설정이 내려온 것 */
    private fun isShadeOpen(): Boolean = runCatching {
        val h = resources.displayMetrics.heightPixels
        val r = android.graphics.Rect()
        windows.any { w ->
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) return@any false
            w.getBoundsInScreen(r)
            if (r.height() < h * 0.5f) return@any false
            w.root?.packageName?.toString() == "com.android.systemui"
        }
    }.getOrDefault(false)

    /** 지금 홈 화면(런처)이 보이는지 바로 확인 */
    fun homeVisibleNow(): Boolean {
        if (homePkgs.isEmpty()) homePkgs = findHomePackages()
        return launcherVisible() || topAppPackage()?.let { it in homePkgs } == true
    }

    /** 런처 창이 화면에 보이는지 (앱 안에 있을 땐 런처 창이 목록에 안 나옴) */
    private fun launcherVisible(): Boolean = runCatching {
        windows.any { w ->
            w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                (w.root?.packageName?.toString() in homePkgs)
        }
    }.getOrDefault(false)

    private fun topAppPackage(): String? = runCatching {
        windows
            .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.layer }
            .firstNotNullOfOrNull { w ->
                val root = w.root
                val p = root?.packageName?.toString()
                @Suppress("DEPRECATION") root?.recycle()
                p?.takeIf { it != packageName && it !in ignore }
            }
    }.getOrNull()

    private fun isIme(pkg: String): Boolean {
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        return imm.enabledInputMethodList.any { it.packageName == pkg }
    }

    override fun onInterrupt() {}

    /** 지금 떠 있는 키보드의 실제 윗선(화면 좌표). 못 찾거나 이상한 값이면 null */
    fun imeTop(): Int? = runCatching {
        val h = resources.displayMetrics.heightPixels
        val w = windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
        } ?: return@runCatching null
        val r = android.graphics.Rect()
        w.getBoundsInScreen(r)
        // 키보드 창이 화면 전체 크기인 경우가 있어서, 실제 키보드 뷰 위치도 확인
        val rr = android.graphics.Rect()
        w.root?.getBoundsInScreen(rr)
        val top = maxOf(r.top, rr.top)
        // 말이 되는 범위(화면 30%~92%)만 믿음
        if (r.height() > 0 && top in (h * 0.30f).toInt()..(h * 0.92f).toInt()) top else null
    }.getOrNull()

    /** 터치를 밑에 있는 앱에 다시 넣기 (탭 또는 짧은 스와이프) */
    fun replay(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long, done: () -> Unit): Boolean {
        val path = android.graphics.Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
            path, 0, durationMs.coerceIn(40, 1500)
        )
        val g = android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: android.accessibilityservice.GestureDescription?) = done()
            override fun onCancelled(d: android.accessibilityservice.GestureDescription?) = done()
        }, null)
    }

    // 캡처 처리는 백그라운드에서 (화면 끊김 방지)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** 화면 전체 캡처 (패널 배경용). 실패하면 한 번 더 시도 후 null */
    fun captureScreen(cb: (android.graphics.Bitmap?) -> Unit, retry: Boolean = true) {
        val session = captureSession
        if (session == null || android.os.Build.VERSION.SDK_INT < 30) { cb(null); return }
        runCatching {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) {
                        val bmp = r.hardwareBuffer.use { buffer ->
                            if (captureSession !== session) return
                            android.graphics.Bitmap.wrapHardwareBuffer(buffer, r.colorSpace)
                        }
                        cb(bmp)
                    }
                    override fun onFailure(errorCode: Int) {
                        if (captureSession !== session) return
                        // 너무 자주 찍으면 실패 → 잠깐 뒤 한 번 더
                        if (retry) mainHandler.postDelayed({
                            if (captureSession === session) captureScreen(cb, false)
                        }, 350) else cb(null)
                    }
                })
        }.onFailure { cb(null) }
    }

    /** 화면 캡처 → 원하는 영역 평균 밝기(0~1). 실패하면 null */
    fun sampleLuminance(area: android.graphics.Rect, cb: (Float?) -> Unit) {
        val session = captureSession
        if (session == null || android.os.Build.VERSION.SDK_INT < 30) { cb(null); return }
        runCatching {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, shotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(r: ScreenshotResult) {
                        val bmp = r.hardwareBuffer.use { buffer ->
                            if (captureSession !== session) return
                            val hw = android.graphics.Bitmap.wrapHardwareBuffer(buffer, r.colorSpace)
                            try { hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) }
                            finally { hw?.recycle() }
                        }
                        if (bmp == null) {
                            mainHandler.post { if (captureSession === session) cb(null) }
                            return
                        }
                        var sum = 0f; var n = 0
                        val step = 6
                        val x0 = area.left.coerceIn(0, bmp.width - 1)
                        val x1 = area.right.coerceIn(0, bmp.width - 1)
                        val y0 = area.top.coerceIn(0, bmp.height - 1)
                        val y1 = area.bottom.coerceIn(0, bmp.height - 1)
                        var y = y0
                        while (y <= y1) {
                            var x = x0
                            while (x <= x1) {
                                val c = bmp.getPixel(x, y)
                                sum += (0.2126f * android.graphics.Color.red(c) +
                                        0.7152f * android.graphics.Color.green(c) +
                                        0.0722f * android.graphics.Color.blue(c)) / 255f
                                n++
                                x += step
                            }
                            y += step
                        }
                        bmp.recycle()
                        val res = if (n > 0) sum / n else null
                        mainHandler.post { if (captureSession === session) cb(res) }
                    }
                    override fun onFailure(errorCode: Int) {
                        mainHandler.post { if (captureSession === session) cb(null) }
                    }
                })
        }.onFailure { cb(null) }
    }
}

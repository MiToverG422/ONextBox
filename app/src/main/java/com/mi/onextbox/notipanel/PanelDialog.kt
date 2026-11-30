package com.mi.onextbox.notipanel

import com.mi.onextbox.R

import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.app.Dialog
import android.app.Notification
import android.content.Context
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * 블러 배경 알림 패널.
 *
 * 성능: 창 크기/위치는 처음에 한 번만 정한다. 열고 닫는 애니메이션은
 * 화면 변형(크기·투명도)과 블러 세기만 바꿔서 GPU에서 부드럽게 돈다.
 */
class PanelDialog(
    private val ctx: Context,
    private val anchorY: Int,      // 사이드바 중앙 높이 (펼쳐지는 기준점)
    private val barBottom: Int,    // 패널 아래 끝 위치 (고정)
    private val blurRadius: Int,
    private val anchorX: Int = -1,     // 펼쳐지는 기준 가로 위치 (사이드바/버튼)
    private val shot: android.graphics.Bitmap? = null,   // 열 때 찍은 뒤 화면 (뿌옇게 깔 배경)
    private val clearness: Int = 40    // 패널 투명도 0~100 (높을수록 뒤가 잘 비침)
) : Dialog(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar) {

    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val screenW: Int
    private val screenH: Int
    private val corner = 28 * density

    private lateinit var content: View
    private lateinit var list: RecyclerView
    private lateinit var adapter: NotiAdapter
    private lateinit var emptyView: TextView
    private lateinit var focusSink: View
    private val useShot: Boolean
    private val stackOn = Prefs.stackOn(ctx)
    private val hideOngoing = Prefs.hideOngoing(ctx)
    /** 패널에 보여줄 알림 (설정에 따라 고정 알림 제외) */
    private fun shownItems() = NotificationStore.items.let { all ->
        if (hideOngoing) all.filter { it.isClearable && it.notification.flags and Notification.FLAG_ONGOING_EVENT == 0 } else all
    }
    private var shotView: android.widget.ImageView? = null
    /** 열 때 다른 앱의 키보드가 떠 있었으면 true → 포커스 안 뺏음 */
    /** 실시간 블러(화면 전체, 창 뒤 블러) 사용 중 */
    private val behindBlur = Prefs.sysBlur(ctx) && Build.VERSION.SDK_INT >= 31
    private var keepOtherIme = (A11yService.instance?.imeTop() ?: 0) > 0

    private var closing = false
    private var blurAnim: ValueAnimator? = null
    private val blurOk: Boolean
    private val main = Handler(Looper.getMainLooper())

    // 패널 위치 (화면 좌표)
    private val left: Int
    private val right: Int
    private val bottom: Int
    private var top: Int
    private var baseY = 0

    private val storeListener: () -> Unit = { scheduleRefresh() }

    /**
     * 알림을 지워 패널이 작아질 때: 창 크기는 그대로 두고 위쪽을 가려서 작아 보이게 함 (가린 높이)
     * → 창 크기·위치를 바꿀 때 내용과 한 박자 어긋나며 위로 튀는 현상이 없음
     * (창 영역 전체가 뿌옇게 되는 '창 뒤 블러' 방식일 때만 예전처럼 창 크기를 바꿈)
     */
    private var inset = 0f
    /** 윗선이 내려오는 중 (카드 이동과 같은 시계 moveT로 움직임) */
    private var insetActive = false
    private var insetFrom = 0f
    private lateinit var root: FrameLayout
    private lateinit var tintView: View
    private val canInset get() = !(blurOk && !behindBlur)

    init {
        val wm = ctx.getSystemService(WindowManager::class.java)
        val b = wm.currentWindowMetrics.bounds
        screenW = b.width(); screenH = b.height()
        left = dp(14); right = screenW - dp(14)
        bottom = barBottom
        top = bottom - maxHeight()
        if (cachedImeHeight <= 0) cachedImeHeight = (screenH * 0.42f).toInt()
        useShot = shot != null && Build.VERSION.SDK_INT >= 31
        blurOk = !useShot && Build.VERSION.SDK_INT >= 31 && wm.isCrossWindowBlurEnabled && blurRadius > 0
        if (Prefs.sysBlur(ctx) && Build.VERSION.SDK_INT >= 31) {
            // 시험 결과를 바로 알 수 있게 안내
            if (!wm.isCrossWindowBlurEnabled) android.widget.Toast.makeText(ctx, ctx.getString(R.string.np_toast_live_blur_off), android.widget.Toast.LENGTH_SHORT).show()
        }

        root = FrameLayout(ctx)
        // 둥근 패널 모양으로 안쪽 전부 자르기 (위쪽 가린 높이만큼은 빼고)
        root.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) =
                o.setRoundRect(0, inset.toInt(), v.width, v.height, corner)
        }
        root.clipToOutline = true
        if (useShot) {
            // 뒤 화면 캡처를 깔고 뿌옇게 → 시스템 블러가 안 돼도 항상 뿌연 유리
            shotView = android.widget.ImageView(ctx).apply {
                setImageBitmap(shot)
                scaleType = android.widget.ImageView.ScaleType.MATRIX
                if (blurRadius > 0) setRenderEffect(
                    RenderEffect.createBlurEffect(blurRadius.toFloat(), blurRadius.toFloat(), Shader.TileMode.CLAMP)
                )
            }
            root.addView(shotView, FrameLayout.LayoutParams(screenW, screenH, Gravity.TOP or Gravity.START))
        }
        // 색 막: 투명도가 낮을수록 진한 회색이 덮임 + 얇은 빛 테두리
        val tintA = ((100 - clearness.coerceIn(0, 100)) * 2.3f).toInt()
        val tintBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(tintA, 95, 95, 95), Color.argb((tintA + 15).coerceAtMost(255), 55, 55, 55))
        ).apply {
            cornerRadius = corner
            setStroke((1 * density).toInt().coerceAtLeast(1), Color.argb(70, 255, 255, 255))
        }
        // 색 막은 직접 그림: 위쪽 가린 높이만큼 내려서 그려야 테두리·둥근 모서리가 함께 내려옴
        tintView = object : View(ctx) {
            override fun onDraw(c: android.graphics.Canvas) {
                tintBg.setBounds(0, inset.toInt(), width, height)
                tintBg.draw(c)
            }
        }.apply { setWillNotDraw(false) }
        root.addView(tintView, FrameLayout.LayoutParams(-1, -1))
        content = LayoutInflater.from(ctx).inflate(R.layout.np_panel, root, false)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        // 입력칸에서 포커스를 뺄 때 받아줄 빈 칸 (목록에 주면 다시 입력칸으로 넘어가 버림)
        focusSink = View(ctx).apply { isFocusable = true; isFocusableInTouchMode = true }
        root.addView(focusSink, FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        setCanceledOnTouchOutside(false)
        setupList()
        setupWindow()
    }

    /** 접힌 알림 3개 + 간격 + X 버튼 영역 높이 (딱 맞아서 스크롤이 생기지 않음) */
    private fun threeCardHeight(): Int {
        val gap = dp(10)
        var cardH = 0
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(c)
            if (pos != RecyclerView.NO_POSITION && !adapter.isExpanded(pos)) { cardH = c.height; break }
        }
        if (cardH <= 0) cardH = dp(80)
        return (dp(12) + (cardH + gap) * 3 + list.paddingBottom).coerceAtMost(maxHeight())
    }

    /** 지금 목록 전체가 들어가는 높이 (묶음을 펼쳤을 때 패널을 그만큼 키움) */
    private fun allRowsHeight(): Int {
        var sum = 0
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            if (list.getChildAdapterPosition(c) == RecyclerView.NO_POSITION) continue
            val lp = c.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            sum += c.height + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
        }
        return dp(12) + sum + list.paddingBottom
    }

    /** 중간·아래에 있는 카드를 펼쳤을 때: 접힌 카드 3장 자리 중 하나가 펼친 카드 크기만큼 커진 높이 */
    private fun expandedSlotHeight(): Int {
        var cardH = 0
        var expH = 0
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(c)
            if (pos == RecyclerView.NO_POSITION) continue
            if (adapter.isExpanded(pos)) expH = maxOf(expH, c.height)
            else if (cardH == 0) cardH = c.height
        }
        if (expH == 0) return 0
        if (cardH <= 0) cardH = dp(80)
        return threeCardHeight() + (expH - cardH)
    }

    /** 맨 위 카드 3장(펼친 카드 포함)이 전부 들어가는 높이 */
    private fun firstThreeHeight(): Int? {
        val gap = dp(10)
        var sum = 0
        var found = 0
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(c)
            if (pos in 0..2) { sum += c.height + gap; found++ }
        }
        if (found < 3) return null
        return dp(12) + sum + list.paddingBottom
    }

    /** 기본(최대) 패널 높이: 화면의 61.6% (예전 56%에서 10% 키움) */
    /** 캡처 배경을 창 위치만큼 반대로 옮겨서, 패널 뒤 화면과 정확히 겹치게 */
    private fun syncShot(y: Int) {
        val v = shotView ?: return
        v.translationX = -left.toFloat()
        v.translationY = -y.toFloat()
    }

    /** 사이드바/버튼 쪽에서 펼쳐지도록 기준 가로 위치 (기본: 오른쪽 끝) */
    private fun pivotXFor(): Float =
        if (anchorX < 0) (right - left).toFloat()
        else (anchorX - left).toFloat().coerceIn(0f, (right - left).toFloat())

    private fun maxHeight() = (screenH * 0.616f).toInt()

    private fun setupWindow() {
        val w = window ?: return
        w.setType(
            if (ctx is android.accessibilityservice.AccessibilityService)
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        )
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.addFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        w.setWindowAnimations(0)
        w.setElevation(0f)
        w.setGravity(Gravity.TOP or Gravity.START)
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        // 다른 앱에서 키보드가 떠 있을 때 열면: 패널이 입력 포커스를 뺏지 않게 해서 키보드 유지
        // (바깥 터치는 OUTSIDE 신호로 받아서 닫음. 답장을 누르면 그때 포커스를 받음)
        if (keepOtherIme) {
            w.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            )
        }

        // 시스템 블러 시험: 반투명 창 형식 명시 + '창 뒤 전체 블러'(BLUR_BEHIND)도 함께 시도
        val sysBlurTest = Prefs.sysBlur(ctx) && Build.VERSION.SDK_INT >= 31
        if (sysBlurTest) {
            w.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.attributes = w.attributes.apply { blurBehindRadius = 0 }   // 열릴 때 0 → 설정값으로 점점
        }

        // 창 자체는 투명 (뿌연 배경·색 막·테두리는 안쪽 뷰들이 담당)
        w.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = corner
            setColor(if (sysBlurTest) Color.argb(1, 0, 0, 0) else Color.TRANSPARENT)
        })
        if (blurOk && !behindBlur) w.setBackgroundBlurRadius(0)
        w.decorView.setPadding(0, 0, 0, 0)
        w.decorView.alpha = 0f
        placeWindow(top, bottom - top)

        // 키보드가 올라오면 패널을 키보드 위로 올림
        w.decorView.setOnApplyWindowInsetsListener { v, insets ->
            val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
            moveAboveKeyboard(ime)
            v.onApplyWindowInsets(insets)
        }
    }

    private fun placeWindow(y: Int, h: Int) {
        val w = window ?: return
        if (inset != 0f || insetActive) {   // 창을 실제로 바꾸면 가림은 풀고 원래대로
            insetActive = false
            applyInset(0f)
        }
        val lp = w.attributes
        lp.x = left
        lp.y = y
        lp.width = right - left
        lp.height = h
        w.attributes = lp
        baseY = y
        content.requestLayout()
        syncShot(y)
    }

    // ───────── 키보드 따라 패널 올리기 (키보드 애니메이션과 같은 시간·곡선) ─────────
    private var keyboardWatch = false
    private var imeSeen = false
    private var watchStart = 0L
    private var posAnim: ValueAnimator? = null
    private val imeInterp = PathInterpolator(0.2f, 0f, 0f, 1f)   // 키보드 애니메이션과 비슷한 곡선

    private var replyAnchor: View? = null
    private var savedH = 0

    /** 안쪽 뷰가 속한 목록 카드 */
    private fun cardOf(v: View?): View? {
        var cur: View? = v
        while (cur != null && cur.parent !== list) cur = cur.parent as? View
        return cur
    }

    /** 답장 중인 카드의 아래 끝(창 안 좌표) */
    private fun anchorBottomInWindow(): Int? {
        val v = replyAnchor ?: return null
        if (!v.isAttachedToWindow) return null
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        return loc[1] + v.height
    }

    private var anchorCard: View? = null
    private var anchorLayoutListener: View.OnLayoutChangeListener? = null
    private var lastImeTopForFit: Int? = null

    /** 창 아래 끝 = 답장 카드 아래 끝 + 12dp (위·옆 간격과 같게) */
    private fun fitToAnchor(slide: Boolean = false) {
        val w = window ?: return
        val ab = anchorBottomInWindow() ?: return
        val newH = (ab + dp(12)).coerceIn(dp(120), maxOf(savedH, ab + dp(12)))
        if (newH == w.attributes.height) return
        val lp = w.attributes
        lp.height = newH
        w.attributes = lp
        if (slide) {
            // 키보드 바로 위 자리는 그대로 유지
            val imeTop = lastImeTopForFit ?: (screenH - cachedImeHeight)
            slideWindowTo(targetYFor(imeTop), 120)
        }
    }

    /** 답장 카드 아래 끝이 키보드 위 '카드 간격(10dp)' 자리에 오도록 하는 창 위치 */
    private fun targetYFor(imeTop: Int): Int {
        val h = window?.attributes?.height ?: 0
        return (imeTop - dp(10) - h).coerceAtLeast(dp(30))
    }

    /** 입력칸 열림/닫힘: 키보드가 움직이기 시작하는 순간 같이 움직임 */
    fun watchKeyboard(on: Boolean, anchor: View? = null) {
        keyboardWatch = on
        main.removeCallbacks(keyboardTick)
        val w = window ?: return
        val closeBtn = content.findViewById<View>(R.id.np_close)
        if (on) {
            // 가려서 작게 보이던 상태면 먼저 창을 실제 크기로 맞춤 (키보드 따라 움직일 때 어긋남 방지)
            if (inset != 0f || insetActive) placeWindow(top, bottom - top)
            imeSeen = false
            lastIme = 0
            replyAnchor = anchor
            // 답장 카드 윗부분이 잘려 있으면 먼저 그만큼 목록을 내려서 카드 전체가 보이게
            cardOf(anchor)?.let { card -> if (card.top < 0) list.scrollBy(0, card.top) }
            // 창을 답장 카드 바로 아래까지만 남기고 자름 (그 아래 카드·X가 키보드 위를 덮지 않게)
            savedH = w.attributes.height
            fitToAnchor()
            // 버튼 줄 → 입력칸으로 바뀌며 카드 크기가 변해도 아래 간격이 위·옆과 같게(12dp) 계속 맞춤
            cardOf(anchor)?.let { card ->
                anchorLayoutListener?.let { l -> anchorCard?.removeOnLayoutChangeListener(l) }
                val l = View.OnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
                    if (keyboardWatch && (b - t) != (ob - ot)) fitToAnchor(slide = true)
                }
                card.addOnLayoutChangeListener(l)
                anchorCard = card; anchorLayoutListener = l
            }
            closeBtn.animate().alpha(0f).setDuration(150).start()
            slideWindowTo(targetYFor(screenH - cachedImeHeight), 285)
            main.postDelayed(keyboardTick, 120)
        } else {
            replyAnchor = null
            anchorLayoutListener?.let { l -> anchorCard?.removeOnLayoutChangeListener(l) }
            anchorCard = null; anchorLayoutListener = null
            // 저장해 둔 값 대신 '고정 아래 끝 + 지금 패널 크기'로 정확히 복귀
            val wantH = bottom - top
            if (w.attributes.height != wantH) {
                val lp = w.attributes
                lp.height = wantH
                w.attributes = lp
                content.requestLayout()
            }
            baseY = top
            closeBtn.animate().alpha(1f).setDuration(200).start()
            slideWindowTo(top, 250)
            if (refreshPending) scheduleRefresh()   // 답장하는 동안 미뤄둔 새 알림 반영
        }
    }

    private val keyboardTick = object : Runnable {
        override fun run() {
            if (!keyboardWatch || closing) return
            val a11y = ctx as? A11yService ?: A11yService.instance
            if (a11y != null) {
                val imeTop = a11y.imeTop()
                if (imeTop != null) {
                    imeSeen = true
                    lastImeTopForFit = imeTop
                    cachedImeHeight = screenH - imeTop
                    val want = targetYFor(imeTop)
                    val cur = window?.attributes?.y ?: want
                    // 예상과 실제가 다를 때만 살짝 보정
                    if (kotlin.math.abs(cur - want) > dp(6) && posAnim?.isRunning != true) slideWindowTo(want, 160)
                } else if (imeSeen) {
                    // 키보드만 닫힘 → 입력칸을 버튼으로 되돌리고 패널도 내려감
                    dropFocus()
                    return
                }
            }
            main.postDelayed(this, 80)
        }
    }

    /** 창 위치만(크기는 그대로) 이동 → 가벼움 */
    private fun slideWindowTo(y: Int, ms: Long) {
        val w = window ?: return
        val from = w.attributes.y
        posAnim?.cancel()
        if (from == y) return
        posAnim = ValueAnimator.ofInt(from, y).apply {
            duration = ms
            interpolator = imeInterp
            addUpdateListener {
                val lp = w.attributes
                lp.y = it.animatedValue as Int
                w.attributes = lp
                syncShot(lp.y)
            }
            start()
        }
    }

    /** 입력칸에서 포커스 빼기 (입력칸으로 다시 돌아가지 않도록 목록에 포커스를 줌) */
    private fun dropFocus() {
        if (currentFocus !is android.widget.EditText) return
        focusSink.requestFocus()
    }

    private var imeShift = 0
    private var lastIme = 0
    private fun moveAboveKeyboard(ime: Int) {
        // 접근성이 있으면 키보드 추적은 그쪽이 담당 (여기선 접근성 없을 때만)
        if (A11yService.instance == null && keyboardWatch && lastIme > 0 && ime == 0) dropFocus()
        lastIme = ime
        if (keyboardWatch) return   // 직접 추적 중이면 그쪽이 담당
        val w = window ?: return
        val h = w.attributes.height
        val wantBottom = if (ime > 0) screenH - ime - dp(8) else bottom
        val shift = (wantBottom - (baseY + h)).coerceAtMost(0)
        if (shift == imeShift) return
        imeShift = shift
        val lp = w.attributes
        lp.y = (baseY + shift).coerceAtLeast(dp(30))
        w.attributes = lp
    }

    // ───────── 열기 ─────────
    fun showAnimated() {
        show()
        var started = false
        val go = {
            if (!started) {
                started = true
                fitHeight()
                // 창 크기 반영 후 다음 프레임에 애니메이션 시작
                content.post { animateOpen() }
            }
        }
        list.viewTreeObserver.addOnGlobalLayoutListener(object :
            android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                list.viewTreeObserver.removeOnGlobalLayoutListener(this)
                go()
            }
        })
        main.postDelayed({ go() }, 150)
    }

    /**
     * 패널 높이를 내용에 맞춤: 첫 알림 전체 + 두 번째 알림 + 뒤에 쌓인 카드 여유 + X 버튼.
     * 아래 끝은 고정, 위쪽을 맞춘다. 창 크기는 여기서 한 번만 바뀐다.
     */
    /** @return true = 창을 가림 방식으로 줄였음 (호출한 쪽에서 목록 위치 보정 안 함) */
    private fun fitHeight(onlyIfChangedBy: Int = 0, growOnly: Boolean = false, viaInset: Boolean = false): Boolean {
        if (keyboardWatch) return false   // 답장 중(키보드 위로 옮긴 상태)엔 크기·위치 유지
        // 다 지워서 닫히는 중: 빈 패널 기본 크기(200dp)로 바뀌지 않게 지금 크기 그대로 닫음
        if (closing || emptyClosing) return false
        val gap = dp(10)
        // 지워지는 중인 카드(위치 없음)는 빼고, 실제 0·1번 카드로 계산
        var first: View? = null
        var second: View? = null
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            when (list.getChildAdapterPosition(c)) { 0 -> first = c; 1 -> second = c }
        }
        // 알림 1~2개: 카드 아래와 X 사이 간격 = 위쪽 여백(12dp), 펼치면 그만큼 커짐
        val need = if (first == null) dp(200)
        else dp(12) + first.height + (second?.let { gap + it.height } ?: 0) + dp(12) + dp(36 + 12)
        // 알림이 3개 이상이면: 접힌 알림 3개 + X 버튼이 딱 들어가는 크기로 고정
        // 3개 이상: 기본은 접힌 카드 3장 높이, 위 3장 중 펼친 게 있으면 그만큼 위로 커짐
        val h = if (adapter.itemCount >= 3)
            maxOf(threeCardHeight(), firstThreeHeight() ?: 0, expandedSlotHeight(),
                if (adapter.hasSplit) allRowsHeight() else 0).coerceAtMost(maxHeight())
        else need.coerceIn(dp(100), maxHeight())
        // 보이는 크기 기준 (위쪽 가린 부분 제외, 가리는 중이면 최종 목표 기준)
        val target = insetTarget()
        val winH = window?.attributes?.height ?: (bottom - top)
        val curH = winH - target.toInt()
        val curY = (window?.attributes?.y ?: top) + target.toInt()
        if (onlyIfChangedBy > 0 && kotlin.math.abs(h - curH) < onlyIfChangedBy &&
            kotlin.math.abs((curY + curH) - bottom) < onlyIfChangedBy) return false
        if (growOnly && h <= bottom - top) return false
        // 작아질 때: 창은 그대로, 위쪽만 부드럽게 가림
        if (viaInset && canInset && !closing && h < curH && h <= winH) {
            top = bottom - h
            animateInset((winH - h).toFloat())
            return true
        }
        top = bottom - h
        placeWindow(top, h)
        return false
    }

    private var insetGoal = 0f
    private fun insetTarget() = if (insetActive) insetGoal else inset

    /** 가린 높이 적용: 테두리·배경·목록을 함께 내림 (창은 그대로) */
    private fun applyInset(v: Float) {
        inset = v
        list.translationY = v
        root.invalidateOutline()
        tintView.invalidate()
        list.invalidate()
    }

    /**
     * 패널 윗선을 내림: 따로 애니메이션을 돌리지 않고 카드 이동 진행도(moveT)에 묶음
     * → 카드 이동이 몇 화면 늦게 시작돼도 윗선도 같이 기다림 (카드만 꺼졌다 올라오는 현상 없음)
     */
    private fun animateInset(to: Float) {
        insetFrom = inset
        insetGoal = to
        insetActive = true
        // 이어지는 카드 이동이 없으면(마무리 단계에서 크기만 바뀐 경우) 시계를 새로 돌림
        if (pendingOld == null && moveAnim?.isRunning != true) startMove()
        else syncInset()
    }

    /** 지금 카드 이동 진행도에 맞춰 윗선 위치 적용 */
    private fun syncInset() {
        if (!insetActive) return
        applyInset(insetFrom + (insetGoal - insetFrom) * moveInterp.getInterpolation(moveT))
    }

    private fun animateOpen() {
        val d = window?.decorView ?: return
        val h = bottom - top
        // 사이드바 쪽(오른쪽, 사이드바 높이)에서 왼쪽 위로 펼쳐짐
        d.pivotX = pivotXFor()
        d.pivotY = (anchorY - top).toFloat().coerceIn(0f, h.toFloat())
        d.scaleX = 0.2f; d.scaleY = 0.2f; d.alpha = 0f
        d.animate().scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(340).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
            .withLayer()
            .start()
        animateBlur(0, blurRadius, 340)
        staggerIn()
    }

    private fun animateBlur(from: Int, to: Int, ms: Long, end: () -> Unit = {}) {
        blurAnim?.cancel()
        if (!blurOk) { main.postDelayed(end, ms); return }
        val w = window ?: return
        blurAnim = ValueAnimator.ofInt(from, to).apply {
            duration = ms
            addUpdateListener {
                val r = it.animatedValue as Int
                if (behindBlur) {
                    val lp = w.attributes
                    if (lp.blurBehindRadius != r) { lp.blurBehindRadius = r; w.attributes = lp }
                } else w.setBackgroundBlurRadius(r)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = end()
            })
            start()
        }
    }

    // ───────── 닫기 ─────────
    fun closeAnimated(reason: Int = R.string.np_close_other) {
        if (closing) return
        closing = true
        OverlayService.lastCloseReason = reason
        hideKeyboard()
        val d = window?.decorView ?: return dismissNow()
        d.animate().cancel()
        // 열릴 때의 반대: 사이드바 쪽(오른쪽 아래)으로 접히며 사라짐
        val h = (window?.attributes?.height ?: (bottom - top)).toFloat()
        d.pivotX = pivotXFor()
        d.pivotY = (anchorY - (window?.attributes?.y ?: top)).toFloat().coerceIn(0f, h)
        d.animate().scaleX(0.2f).scaleY(0.2f).alpha(0f)
            .setDuration(340).setInterpolator(PathInterpolator(0.4f, 0f, 0.8f, 0.4f))
            .withLayer()
            .withEndAction { dismissNow() }
            .start()
        val cur = if (blurOk) blurRadius else 0
        animateBlur(cur, 0, 320)
    }

    fun dismissNow() {
        blurAnim?.cancel()
        posAnim?.cancel()
        keyboardWatch = false
        runCatching {   // 답장 중이었으면 키보드도 같이 내림
            val imm = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            window?.decorView?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
        }
        main.removeCallbacksAndMessages(null)
        if (isShowing) runCatching { dismiss() }
    }

    override fun onStart() {
        super.onStart()
        NotificationStore.addListener(storeListener)
        refreshNow()
    }

    override fun onStop() {
        if (!closing) OverlayService.lastCloseReason = R.string.np_close_system
        NotificationStore.removeListener(storeListener)
        super.onStop()
    }

    /** 키보드 유지 모드였다면, 답장 입력을 위해 이제 포커스를 받음 */
    private fun takeInputFocus() {
        if (!keepOtherIme) return
        keepOtherIme = false
        window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }

    // 패널 바깥을 누르면 닫기
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            closeAnimated(R.string.np_close_outside)
            return true
        }
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            val d = window?.decorView
            if (d != null && (event.x < 0 || event.y < 0 || event.x > d.width || event.y > d.height)) return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val d = window?.decorView ?: return false
            val x = event.x.toInt()
            val y = event.y.toInt()
            // 위쪽 가린 부분(패널 밖으로 보이는 곳)을 눌러도 바깥으로 취급
            if (x < 0 || y < inset.toInt() || x > d.width || y > d.height) {
                closeAnimated(R.string.np_close_outside)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // 뒤로가기: 새 방식(제스처 콜백) + 예전 방식(뒤로 키) 둘 다 처리
    private val backCallback = android.window.OnBackInvokedCallback { handleBack() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
        )
    }

    override fun onDetachedFromWindow() {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        super.onDetachedFromWindow()
    }

    // 앱이 예측형 뒤로가기를 켜지 않은 상태(ONextBox 기본)에서는 뒤로 키로만 들어오므로 필요
    @android.annotation.SuppressLint("GestureBackNavigation")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) handleBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** 뒤로가기: 답장 입력 중이면 입력만 닫고 패널은 유지 */
    private fun handleBack() {
        if (keyboardWatch && currentFocus is android.widget.EditText) {
            dropFocus()
            return
        }
        closeAnimated(R.string.np_close_back)
    }

    val replying get() = keyboardWatch

    // ───────── 목록 ─────────
    private fun setupList() {
        list = content.findViewById(R.id.np_list)
        emptyView = content.findViewById(R.id.np_empty)
        adapter = NotiAdapter(
            ctx,
            onOpen = { openNotification(it) },
            onAction = { a -> sendPending(a.actionIntent) },   // 읽음 등: 패널 유지
            onReply = { a, text -> sendReply(a, text) },
            onReplyOpen = { open, card -> watchKeyboard(open, card) },
            // 묶음을 카드별로 펼치거나 합칠 때: 카드가 미끄러지며 갈라지고 패널도 같이 커지거나 줄어듦
            onStructure = { change -> animateChange(allowShrink = true) { change() } },
            onWantInput = { takeInputFocus() },
            // 화살표로 묶음 펼치기/접기: 나머지 카드는 부드럽게 밀려나고, 필요하면 패널이 커짐
            onToggle = { changed ->
                val apply = {
                    // 펼치면 위로 커지고, 접으면(또는 다른 카드를 펼쳐 자동으로 접히면) 크기가 다시 맞춰짐
                    animateChange(allowShrink = true) { changed.forEach { adapter.notifyItemChanged(it) } }
                    val opened = changed.firstOrNull { adapter.isExpanded(it) }
                    if (opened != null) revealCard(opened)
                }
                if (keyboardWatch) {
                    // 답장 중이면: 먼저 답장 닫고 패널이 원래 자리로 돌아온 뒤 펼침/접힘
                    dropFocus()
                    main.postDelayed({ apply() }, 300)
                } else apply()
            }
        )
        list.layoutManager = object : LinearLayoutManager(ctx) {
            override fun canScrollVertically() = !horizontalLock && super.canScrollVertically()

            // 입력칸에 커서가 들어가도 목록이 저절로 스크롤되지 않게 (카드 윗부분 잘림 방지)
            override fun requestChildRectangleOnScreen(
                parent: RecyclerView, child: View, rect: android.graphics.Rect,
                immediate: Boolean, focusedChildVisible: Boolean
            ) = false

            override fun onRequestChildFocus(
                parent: RecyclerView, state: RecyclerView.State, child: View, focused: View?
            ) = true

            // 패널 아래로 넘친 카드도 미리 만들어 둠 → 처음 열 때부터 X 줄에 쌓인 모습이 보임
            override fun calculateExtraLayoutSpace(
                state: RecyclerView.State, extraLayoutSpace: IntArray
            ) {
                super.calculateExtraLayoutSpace(state, extraLayoutSpace)
                extraLayoutSpace[1] = maxOf(extraLayoutSpace[1], (260 * density).toInt())
            }
        }
        list.adapter = adapter
        list.itemAnimator = null
        list.setRecyclerListener { vh -> resetCard(vh.itemView); ProgressiveBlur.clear(vh.itemView) }
        list.setHasFixedSize(false)
        // 좌우로 미는 동안에는 다른 카드 위치·크기를 그대로 유지 (재계산 안 함)
        list.viewTreeObserver.addOnPreDrawListener {
            if (!horizontalLock && !swiping && !keyboardWatch) applyStack()
            true
        }
        setupBounce()

        // 좌우로 밀어서 알림 지우기
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false

            override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 0.35f
            override fun getSwipeEscapeVelocity(default: Float) = default * 0.6f

            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val g = adapter.groups.getOrNull(vh.bindingAdapterPosition) ?: return 0
                return if (g.items.any { it.isClearable }) super.getSwipeDirs(rv, vh) else 0
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {
                val pos = vh.bindingAdapterPosition
                val g = adapter.groups.getOrNull(pos) ?: return
                animateChange(allowShrink = true) { adapter.removeAt(pos) }
                NotificationStore.dismissMany(g.items.filter { it.isClearable })
                // 마지막 알림을 지웠으면 카드가 빠져나간 뒤 패널 자동으로 닫기
                if (adapter.itemCount == 0) closeWhenEmpty()
            }

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
                super.onSelectedChanged(vh, state)
                swiping = state == ItemTouchHelper.ACTION_STATE_SWIPE
                if (!swiping) {
                    // 밀기가 끝나면 잠금 해제 (삭제 기능이 터치를 가져가서 '손 뗌' 신호가 우리한테 안 옴)
                    horizontalLock = false
                    touching = false
                    list.invalidate()
                    if (refreshPending) scheduleRefresh()
                }
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                horizontalLock = false
                swiping = false
                list.invalidate()
            }
        }).attachToRecyclerView(list)

        content.findViewById<View>(R.id.np_close).setOnClickListener { clearAllAndClose() }
    }

    /**
     * 고무줄 효과: 맨 위에서 아래로(또는 맨 아래에서 위로) 더 끌면 저항감 있게 따라오고,
     * 손을 떼면 스프링처럼 튕기며 제자리로 돌아온다.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupBounce() {
        var lastY = 0f
        var pull = 0f
        var spring: androidx.dynamicanimation.animation.SpringAnimation? = null
        val maxPull = 160 * density
        // 카드가 터치를 먼저 받아도 손가락 위치/누름 상태는 항상 기록
        // + 처음 움직인 방향으로 축 고정 (좌우로 밀기 시작하면 위아래 스크롤·튕김 없음)
        val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var decided = false
        list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastY = e.rawY; spring?.cancel(); touching = true
                        downX = e.rawX; downY = e.rawY
                        decided = false; horizontalLock = false; verticalDecided = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!decided) {
                            val dx = kotlin.math.abs(e.rawX - downX)
                            val dy = kotlin.math.abs(e.rawY - downY)
                            if (dx > slop || dy > slop) {
                                decided = true
                                horizontalLock = dx > dy
                                verticalDecided = !horizontalLock
                                if (verticalDecided) lastY = e.rawY
                            }
                        }
                        if (pull == 0f) lastY = e.rawY
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touching = false
                        if (refreshPending) scheduleRefresh()
                        rv.post { horizontalLock = false }
                    }
                }
                return false
            }
        })
        list.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastY = e.rawY; spring?.cancel(); touching = true }
                MotionEvent.ACTION_MOVE -> {
                    if (horizontalLock || swiping || !verticalDecided) return@setOnTouchListener false
                    val dy = e.rawY - lastY
                    lastY = e.rawY
                    val atTop = !list.canScrollVertically(-1)
                    val atBottom = !list.canScrollVertically(1)
                    if (pull != 0f || (dy > 0 && atTop) || (dy < 0 && atBottom)) {
                        spring?.cancel()
                        // 많이 끌수록 더 뻑뻑하게
                        val resist = 0.5f * (1f - (kotlin.math.abs(pull) / maxPull)).coerceIn(0.1f, 1f)
                        val next = pull + dy * resist
                        // 방향이 바뀌어 0을 지나면 일반 스크롤로 복귀
                        pull = if (pull != 0f && kotlin.math.sign(next) != kotlin.math.sign(pull)) 0f else next
                        list.translationY = inset + pull
                        if (pull != 0f) return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    if (refreshPending) scheduleRefresh()
                    if (pull != 0f) {
                        pull = 0f
                        spring = androidx.dynamicanimation.animation.SpringAnimation(
                            list, androidx.dynamicanimation.animation.DynamicAnimation.TRANSLATION_Y, inset
                        ).apply {
                            this.spring.stiffness = androidx.dynamicanimation.animation.SpringForce.STIFFNESS_LOW
                            this.spring.dampingRatio = 0.55f      // 살짝 튕김
                            start()
                        }
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    /** X: 지울 수 있는 알림을 카드가 옆으로 빠지는 애니메이션과 함께 지우고 패널 닫기 */
    private fun clearAllAndClose() {
        val clearable = shownItems().filter { it.isClearable }
        NotificationStore.removeListener(storeListener)   // 지우는 동안 목록 깜빡임 방지
        main.removeCallbacks(refreshRunnable)             // 이미 예약된 목록 갱신도 취소 (빈 패널 크기로 바뀌는 것 방지)
        emptyClosing = true
        var delay = 0L
        for (i in list.childCount - 1 downTo 0) {
            val c = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(c)
            val g = adapter.groups.getOrNull(pos) ?: continue
            if (g.items.none { it.isClearable }) continue
            c.animate().translationXBy(list.width.toFloat()).alpha(0f)
                .setStartDelay(delay).setDuration(200).withLayer().start()
            delay += 40
        }
        NotificationStore.dismissMany(clearable)
        val remain = shownItems().size - clearable.size
        if (clearable.isEmpty() && remain > 0) {
            Toast.makeText(ctx, ctx.getString(R.string.np_toast_pinned_left), Toast.LENGTH_SHORT).show()
        }
        main.postDelayed({ closeAnimated(R.string.np_close_x) }, delay + 180)
    }

    /**
     * 카드 배치:
     * - 첫 번째, 두 번째 카드는 절대 위로 끌어올리지 않음 (겹침 금지)
     * - 세 번째부터는 두 번째 카드 아래에 작아지며 겹겹이 쌓이고, 뒤로 갈수록 블러
     * - 쌓인 카드는 X 버튼 영역을 침범하지 않음
     */
    private fun applyStack() {
        val step = STACK_STEP_DP * density
        val floor = list.height - dp(8)                          // 쌓인 카드는 X 밑까지
        var secondBottom = -1f
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            if (STACK_FROM != Int.MAX_VALUE && list.getChildAdapterPosition(c) == STACK_FROM - 1) secondBottom = c.bottom.toFloat()
        }
        // 쌓이기 시작하는 선: 두 번째 카드 아래
        val limit = maxOf(secondBottom, floor - step * 3)
        val xTop = list.height - dp(12 + 36 + 4)                // X 버튼 윗선
        // 맨 아래에 가까워질수록 쌓기 효과를 풀어서, 끝에서는 원래 간격(10dp) 그대로
        val toBottom = (list.computeVerticalScrollRange() - list.computeVerticalScrollOffset() -
            list.computeVerticalScrollExtent()).toFloat()
        // 카드가 실제로 패널 아래로 넘칠 때만 쌓기 (공간이 남으면 모두 제 간격으로)
        var overflow = false
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            if (list.getChildAdapterPosition(c) >= STACK_FROM && c.bottom > floor) { overflow = true; break }
        }
        val stackW = if (!overflow) 0f else (toBottom / (90 * density)).coerceIn(0f, 1f)

        val frontShapes = HashMap<Int, android.graphics.RectF>()   // 위치별 카드가 보이는 사각형(목록 좌표)
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            val pos = list.getChildAdapterPosition(c)
            val h = c.height.coerceAtLeast(1).toFloat()
            var stackedBehind = false
            c.pivotX = c.width / 2f
            c.pivotY = c.height.toFloat()
            // 상태바 알림창 같은 쌓기 (세 번째 카드가 맨 앞):
            // 네 번째 카드는 세 번째 카드 뒤에 숨어서 '아랫부분 30%쯤'만 보이고(X 버튼 위),
            // 다섯 번째는 그 밑으로 띠만, 그 뒤는 안 보임 (스크롤하면 하나씩 올라옴)
            // 스크롤해서 올라오면: 세 번째 카드 뒤에서 윗부분이 점점 드러나며 제자리로
            val peek = 8 * density
            val slot = (c.height + dp(10)).coerceAtLeast(1).toFloat()
            val sLine = (list.height - list.paddingBottom).toFloat()        // 네 번째 카드의 원래 윗선
            val visBottom = list.height - dp(25).toFloat()                   // 네 번째 카드 아래 끝 (X 버튼 2/3 높이)
            val d = if (stackOn) (c.top - sLine) / slot else -9f
            setClipHeight(c, -1)
            if (stackOn && d > -1f) {
                val stackTop = visBottom - h                                  // 네 번째 자리의 윗선
                c.pivotX = c.width / 2f
                c.pivotY = 0f
                c.scaleY = 1f
                if (d <= 0f) {
                    // 세 번째 자리 → 네 번째 자리로 (세 번째 카드 뒤로 천천히 숨음)
                    c.translationY = (d + 1f) * (stackTop - sLine)
                    c.scaleX = 1f - 0.06f * (d + 1f)
                    c.alpha = 1f
                    setContentAlpha(c, 1f)
                } else {
                    // 네 번째 → 다섯 번째(띠) → 안 보임
                    val dd = d.coerceAtMost(2f)
                    c.translationY = (stackTop + dd * peek) - c.top
                    c.scaleX = 1f - 0.06f * (1f + dd)
                    c.alpha = if (d <= 1f) 1f else (2f - d).coerceIn(0f, 1f)
                    setContentAlpha(c, (1f - d).coerceIn(0f, 1f))
                    stackedBehind = d >= 0.5f
                }
                c.translationZ = -(d + 1f)
            } else if (c.top < 0) {
                setContentAlpha(c, 1f)
                val p = (-c.top / h).coerceIn(0f, 1f)
                c.translationY = 0f
                c.scaleX = 1f - 0.06f * p; c.scaleY = c.scaleX
                c.alpha = 1f - p
                c.translationZ = 0f
            } else {
                setContentAlpha(c, 1f)
                c.translationY = 0f
                c.scaleX = 1f; c.scaleY = 1f
                c.alpha = 1f
                c.translationZ = 0f
            }

            // 이 카드가 보이는 모양 기록 (뒤 카드가 이 카드에 가려지는 부분을 계산할 때 씀)
            run {
                val sx = c.scaleX
                val vl = c.left + c.width * (1f - sx) / 2f
                val vt = c.top + c.translationY
                val ch = (c.getTag(R.id.np_clip_h) as? Int)?.takeIf { it > 0 } ?: c.height
                frontShapes[pos] = android.graphics.RectF(vl, vt, vl + c.width * sx, vt + ch)
            }
            // 쌓인 뒤 카드: 앞 카드에 가려지는 부분은 아예 안 그림 (반투명 유리 너머로 비치지 않게)
            val front = frontShapes[pos - 1]
            if (stackOn && d > -1f && front != null && Build.VERSION.SDK_INT >= 33) {
                val sx = c.scaleX
                val ox = c.left + c.width * (1f - sx) / 2f
                val oy = c.top + c.translationY
                val ch = (c.getTag(R.id.np_clip_h) as? Int)?.takeIf { it > 0 } ?: c.height
                val r = minOf(26 * density, ch / 2f)
                val back = android.graphics.Path().apply {
                    addRoundRect(0f, 0f, c.width.toFloat(), ch.toFloat(), r, r, android.graphics.Path.Direction.CW)
                }
                // 앞 카드 모양을 이 카드 안쪽 좌표로 (가로는 이 카드의 축소 비율 반영)
                val fl = (front.left - ox) / sx
                val fr = (front.right - ox) / sx
                val fb = front.bottom - oy
                val fr2 = minOf(26 * density, front.height() / 2f)
                val cover = android.graphics.Path().apply {
                    addRoundRect(fl, -10000f, fr, fb, floatArrayOf(0f, 0f, 0f, 0f, fr2 / sx, fr2, fr2 / sx, fr2),
                        android.graphics.Path.Direction.CW)
                }
                back.op(cover, android.graphics.Path.Op.DIFFERENCE)
                setClipPath(c, back)
            } else setClipPath(c, null)

            val (off, a) = enterOffset(i)
            c.translationY += off
            c.alpha *= a

            // 목록이 바뀐 직후: 예전 자리에서 새 자리로 미끄러지기
            val id = list.getChildItemId(c)
            pendingOld?.let { old ->
                val now = c.top + c.translationY
                moveDelta[id] = (old[id] ?: (now + 40 * density)) - now
                if (old[id] == null) newIds += id
            }
            val dlt = moveDelta[id]
            if (dlt != null && moveT < 1f) {
                val k = 1f - moveInterp.getInterpolation(moveT)
                c.translationY += dlt * k
                if (id in newIds) c.alpha *= 1f - k
                // 펼쳐서 커진 카드: 예전 높이에서 점점 늘어남
                val oh = oldHeights[id]
                if (oh != null && oh in 1 until c.height) setClipHeight(c, (oh + (c.height - oh) * (1f - k)).toInt())
            }

            // X 버튼과 겹치는 부분부터 아래로 점점 진해지는 블러
            // (첫 카드 제외, 카드의 둥근 모양 안에서만, 겹치지 않는 윗부분은 선명)
            if (stackedBehind) {
                ProgressiveBlur.apply(c, -2f, -1f, 16 * density)     // 카드 전체 블러
            } else if (pos >= 1 && !(stackOn && d > -1f)) {
                val s = c.scaleY.coerceAtLeast(0.5f)
                val ty = c.translationY
                val hh = c.height.toFloat()
                // 목록 좌표의 높이 Y → 카드 안쪽 좌표 (아래 기준으로 축소된 것 반영)
                fun local(yInList: Float) = hh - (c.top + ty + hh - yInList) / s
                val xTopHere = xTop - list.translationY      // 목록이 튕기며 움직여도 X 기준 유지
                val fade = 30 * density
                val visBottom = c.top + ty + hh
                if (visBottom > xTopHere - fade) {
                    ProgressiveBlur.apply(c, local(xTopHere - fade), local(xTopHere + 10 * density), 14 * density)
                } else ProgressiveBlur.clear(c)
            } else ProgressiveBlur.clear(c)
        }
        if (pendingOld != null) {
            pendingOld = null
            startMove()
        }
    }

    /** 펼친 카드가 X 버튼 위로 전부 보이도록 목록을 부드럽게 스크롤 (다른 카드는 위로 밀려남) */
    private fun revealCard(pos: Int) {
        list.postDelayed({
            val c = list.findViewHolderForAdapterPosition(pos)?.itemView ?: run {
                list.smoothScrollToPosition(pos); return@postDelayed
            }
            val limit = list.height - dp(12 + 36 + 10) - inset.toInt()     // X 버튼 윗선 (위쪽 가림만큼 목록이 내려가 있음)
            val over = c.bottom - limit
            when {
                c.top < 0 -> list.smoothScrollBy(0, c.top)
                over > 0 -> list.smoothScrollBy(0, minOf(over, c.top).coerceAtLeast(0))   // 길면 윗부분(제목)부터 보이게
            }
        }, 380)
    }

    // ───────── 목록 변경 애니메이션 ─────────
    private var pendingOld: Map<Long, Float>? = null
    private val moveDelta = HashMap<Long, Float>()
    private val newIds = HashSet<Long>()
    private val oldHeights = HashMap<Long, Int>()
    private var moveT = 1f
    private val moveInterp = PathInterpolator(0.2f, 0f, 0f, 1f)
    private var moveAnim: ValueAnimator? = null

    /** 지금 카드 위치를 기억하고 목록을 바꾼 뒤, 다음 화면에서 예전 위치→새 위치로 미끄러지게 */
    private fun animateChange(allowShrink: Boolean = false, change: () -> Unit) {
        val old = HashMap<Long, Float>()
        oldHeights.clear()
        for (i in 0 until list.childCount) {
            val c = list.getChildAt(i)
            old[list.getChildItemId(c)] = c.top + c.translationY
            oldHeights[list.getChildItemId(c)] = c.height
        }
        moveDelta.clear(); newIds.clear()
        pendingOld = old
        // 첫 화면부터 '예전 자리'에서 시작하도록 진행도를 미리 0으로
        // (예전엔 첫 화면이 이동 끝(1) 상태로 그려져 카드가 새 자리로 한 번 튀었다 돌아옴)
        moveAnim?.cancel(); moveAnim = null
        moveT = 0f
        // 윗선이 내려오는 중이었으면 지금 위치에서 이어서 (카드도 지금 보이는 자리에서 다시 출발)
        if (insetActive) insetFrom = inset
        change()
        refitAfterLayout(allowShrink)
    }

    /** 목록이 바뀐 뒤 최종 배치 확정: 남아 있던 잘림·쌓임 흔적을 지우고 다시 계산 */
    private fun settle() {
        if (closing) return
        moveDelta.clear(); newIds.clear(); oldHeights.clear()
        content.requestLayout()
        list.requestLayout()
        list.post {
            for (i in 0 until list.childCount) resetCard(list.getChildAt(i))
            applyStack()
            list.invalidate()
            if (!keyboardWatch) {
                val oldTop = top
                val viaInset = fitHeight(onlyIfChangedBy = dp(6), viaInset = true)
                val shift = (oldTop - top).toFloat()
                if (shift != 0f && !viaInset) {
                    list.translationY += shift
                    ValueAnimator.ofFloat(list.translationY, 0f).apply {
                        duration = 300; interpolator = moveInterp
                        addUpdateListener { list.translationY = it.animatedValue as Float }
                        start()
                    }
                }
            }
        }
    }

    /** 카드에 걸어둔 변형·잘림·블러를 원래대로 */
    private fun resetCard(c: View) {
        c.translationY = 0f; c.translationZ = 0f
        c.scaleX = 1f; c.scaleY = 1f; c.alpha = 1f
        setContentAlpha(c, 1f)
        if ((c.getTag(R.id.np_clip_h) as? Int ?: -1) != -1) { c.setTag(R.id.np_clip_h, -1); c.invalidateOutline() }
        if (c.getTag(R.id.np_clip_path) != null) { c.setTag(R.id.np_clip_path, null); c.invalidateOutline() }
    }

    private fun startMove() {
        moveAnim?.cancel()
        moveT = 0f
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            addUpdateListener {
                moveT = it.animatedValue as Float
                syncInset()
                if (winShift != 0f && shiftAnim == null)
                    list.translationY = winShift * (1f - moveInterp.getInterpolation(moveT))
                list.invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) {
                    // 새 이동이 이어받아 취소된 경우: 정리(settle)하면 새로 잡은 이동값이 지워져 카드가 툭 튐 → 건너뜀
                    if (cancelled) return
                    if (insetActive) { applyInset(insetGoal); insetActive = false }
                    if (shiftAnim == null && winShift != 0f) { list.translationY = 0f; winShift = 0f }
                    settle()
                }
            })
            start()
        }
    }

    /**
     * 목록이 바뀐 뒤 패널 높이 맞추기
     * - 새 배치가 그려지기 직전에 창 크기를 바꾸고, 그 화면은 건너뜀 → 창 크기와 내용 위치가 같은 화면에 함께 바뀜 (튀는 화면 없음)
     * - 내용 보정 이동은 카드 이동과 같은 시계(moveT)로 움직여서 아래 카드가 흔들리지 않음
     */
    private var winShift = 0f
    private var shiftAnim: ValueAnimator? = null

    private fun refitAfterLayout(allowShrink: Boolean = false) {
        val vto = list.viewTreeObserver
        vto.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (list.viewTreeObserver.isAlive) list.viewTreeObserver.removeOnPreDrawListener(this)
                val oldTop = top
                val viaInset = fitHeight(onlyIfChangedBy = dp(6), growOnly = !allowShrink, viaInset = true)
                if (viaInset) return true   // 창은 그대로 → 건너뛸 화면 없음
                val shift = (oldTop - top).toFloat()   // 위로 커지면 +, 작아지면 -
                if (shift == 0f) return true
                winShift = shift
                shiftAnim?.cancel(); shiftAnim = null
                if (moveT < 1f) {
                    // 카드 이동 애니메이션이 진행 중: 같은 진행도로 함께 이동
                    list.translationY = winShift * (1f - moveInterp.getInterpolation(moveT))
                } else {
                    list.translationY = winShift
                    shiftAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 300; interpolator = moveInterp
                        addUpdateListener { list.translationY = winShift * (1f - it.animatedValue as Float) }
                        addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationEnd(a: android.animation.Animator) { winShift = 0f; shiftAnim = null }
                        })
                        start()
                    }
                }
                return false   // 이번 화면은 건너뛰고, 창 크기가 바뀐 다음 화면에 그림
            }
        })
    }

    /** 카드 아래를 둥글게 잘라 h 높이만 보이게 (h<0 이면 원래대로) */
    private val clipOutline = object : android.view.ViewOutlineProvider() {
        override fun getOutline(v: View, o: android.graphics.Outline) {
            val path = v.getTag(R.id.np_clip_path) as? android.graphics.Path
            if (path != null && Build.VERSION.SDK_INT >= 33) { o.setPath(path); return }
            val ch = (v.getTag(R.id.np_clip_h) as? Int) ?: -1
            val h = if (ch in 1 until v.height) ch else v.height
            val r = minOf(26 * density, h / 2f)
            o.setRoundRect(0, 0, v.width, h, r)
        }
    }

    /** 앞 카드에 가려지는 부분을 뺀 모양으로 자르기 (null 이면 해제) */
    private fun setClipPath(c: View, p: android.graphics.Path?) {
        if (p == null && c.getTag(R.id.np_clip_path) == null) return
        if (c.outlineProvider !== clipOutline) {
            c.outlineProvider = clipOutline
            c.clipToOutline = true
        }
        c.setTag(R.id.np_clip_path, p)
        c.invalidateOutline()
    }

    private fun setClipHeight(c: View, h: Int) {
        val nh = if (h <= 0 || h >= c.height) -1 else maxOf(h, dp(14))
        if (c.outlineProvider !== clipOutline) {
            c.outlineProvider = clipOutline
            c.clipToOutline = true
        }
        if ((c.getTag(R.id.np_clip_h) as? Int ?: -1) != nh) {
            c.setTag(R.id.np_clip_h, nh)
            c.invalidateOutline()
        }
    }

    /** 카드 배경(유리판)은 두고 안쪽 내용만 투명도 조절 */
    private fun setContentAlpha(c: View, a: Float) {
        val g = c as? android.view.ViewGroup ?: return
        for (i in 0 until g.childCount) {
            val v = g.getChildAt(i)
            if (v.alpha != a) v.alpha = a
        }
    }

    /** 카드 블러 (값이 바뀔 때만 다시 설정해서 부담 줄임) */
    private fun setBlur(v: View, r: Int) {
        if (Build.VERSION.SDK_INT < 31) return
        val bucket = (r / 2) * 2
        if ((v.getTag(R.id.np_list) as? Int ?: 0) == bucket) return
        v.setTag(R.id.np_list, bucket)
        v.setRenderEffect(
            if (bucket <= 0) null
            else RenderEffect.createBlurEffect(bucket * density / 2, bucket * density / 2, Shader.TileMode.DECAL)
        )
    }

    // 열릴 때 카드들이 아래에서 차례로 떠오르기
    private var enterT = 1f
    private val enterInterp = PathInterpolator(0.2f, 0f, 0f, 1f)

    private fun enterOffset(index: Int): Pair<Float, Float> {
        if (enterT >= 1f) return 0f to 1f
        val ms = enterT * 600f - 40f - index * 40f
        val p = enterInterp.getInterpolation((ms / 380f).coerceIn(0f, 1f))
        return (1f - p) * 50 * density to p
    }

    private fun staggerIn() {
        enterT = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 600
            addUpdateListener { enterT = it.animatedValue as Float; list.invalidate() }
            start()
        }
    }

    // 알림이 자주 바뀌어도(녹화·만보기 등) 0.4초에 한 번, 내용이 바뀐 경우에만 다시 그림
    private var lastSig = ""
    private val refreshRunnable = Runnable { refreshNow() }

    private var swiping = false
    private var horizontalLock = false     // 좌우로 미는 중 → 세로 스크롤 잠금
    private var verticalDecided = false    // 위아래로 움직이기로 확정됨 → 튕김 허용
    private var touching = false
    private var refreshPending = false

    private fun scheduleRefresh() {
        main.removeCallbacks(refreshRunnable)
        // 밀거나 끄는 중에는 목록을 건드리지 않고 손 뗀 뒤에 반영
        if (swiping || touching || keyboardWatch) { refreshPending = true; return }
        refreshPending = false
        main.postDelayed(refreshRunnable, 250)
    }

    private fun refreshNow() {
        if (!NotificationStore.connected) {
            adapter.submit(emptyList())
            emptyView.text = ctx.getString(R.string.np_empty_need_access)
            emptyView.visibility = View.VISIBLE
            return
        }
        val items = shownItems()
        val sig = items.joinToString("|") {
            val ex = it.notification.extras
            "${it.key}:${ex.getCharSequence(Notification.EXTRA_TITLE)}:${ex.getCharSequence(Notification.EXTRA_TEXT)}"
        }
        if (sig == lastSig && adapter.itemCount > 0) return
        val first = lastSig.isEmpty()
        lastSig = sig
        val hadItems = adapter.itemCount > 0
        if (first) adapter.submit(NotiAdapter.group(items))
        else animateChange { adapter.submit(NotiAdapter.group(items)) }
        emptyView.text = ctx.getString(R.string.np_empty_no_noti)
        // 다른 곳(상단 알림창, 알림 열기 등)에서 마지막 알림이 사라져도 자동으로 닫기
        if (hadItems && adapter.itemCount == 0) { closeWhenEmpty(); return }
        emptyView.visibility = if (adapter.groups.isEmpty()) View.VISIBLE else View.GONE
    }

    /** 알림이 하나도 안 남았을 때: '알림 없음' 문구 없이 잠깐 뒤 닫힘 애니메이션 */
    /** 알림을 다 지워서 곧 닫힘 (크기 변경 막기) */
    private var emptyClosing = false

    private fun closeWhenEmpty() {
        if (closing) return
        emptyClosing = true
        main.removeCallbacks(refreshRunnable)
        emptyView.visibility = View.GONE
        main.postDelayed({ if (adapter.itemCount == 0) closeAnimated(R.string.np_close_last_cleared) }, 220)
    }

    private fun sendPending(pi: android.app.PendingIntent?, fill: android.content.Intent? = null) {
        pi ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                pi.send(ctx, 0, fill, null, null, null, opts.toBundle())
            } else {
                pi.send(ctx, 0, fill)
            }
        }
    }

    /** 바로 답장 보내기 (카톡·문자·텔레그램 등) */
    private fun sendReply(a: Notification.Action, text: CharSequence) {
        val inputs = a.remoteInputs ?: return
        val fill = android.content.Intent()
        val results = android.os.Bundle()
        inputs.forEach { results.putCharSequence(it.resultKey, text) }
        android.app.RemoteInput.addResultsToIntent(inputs, fill, results)
        sendPending(a.actionIntent, fill)
        Toast.makeText(ctx, ctx.getString(R.string.np_toast_sent), Toast.LENGTH_SHORT).show()
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        window?.decorView?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
        dropFocus()
    }

    private fun openNotification(sbn: StatusBarNotification) {
        sendPending(sbn.notification.contentIntent)
        if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) {
            NotificationStore.dismiss(sbn)
        }
        closeAnimated(R.string.np_close_open_noti)
    }

    companion object {
        const val STACK_STEP_DP = 8
        /** 카드 쌓기 끔: 모든 카드가 제 간격대로 (넘치는 카드는 X 뒤로 블러되며 이어짐) */
        const val STACK_FROM = Int.MAX_VALUE
        /** 마지막으로 잰 키보드 높이 (다음에 키보드와 동시에 움직일 때 사용) */
        var cachedImeHeight = 0
    }
}

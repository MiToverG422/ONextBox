package com.mi.onextbox.notipanel

import android.content.Context
import android.content.SharedPreferences

/** 설정값 모음 */
object Prefs {
    const val FILE = "notipanel_settings"
    const val KEY_ENABLED = "enabled"
    const val KEY_OPACITY = "bar_opacity"   // 사이드바 진하기 50~100 (예전 아이콘 값과 분리)
    const val KEY_SIZE = "size_dp"      // 터치 아이콘 크기(dp)
    const val KEY_BLUR = "blur"
    const val KEY_CARD = "card_dark"
    const val KEY_CLEAR = "panel_clear"  // 패널 투명도 0~100
    const val KEY_STACK = "stack_on"     // 아래 카드 겹치기 효과     // 노티바(카드) 진하기 0~100         // 패널 블러 강도(px)
    const val KEY_BAR_POS = "bar_pos"     // 사이드바 세로 위치(화면 위에서 %, 중심 기준)
    const val KEY_BAR_LEN = "bar_len"     // 사이드바 길이(화면 높이 %)
    const val KEY_BAR_W = "bar_w"         // 사이드바 두께(dp)
    const val KEY_SIDE_LEFT = "side_left"   // 사이드바를 왼쪽에
    const val KEY_BUTTON_MODE = "button_mode" // 버튼식(떠 있는 동그란 버튼)
    const val KEY_BTN_X = "btn_x"
    const val KEY_BTN_Y = "btn_y"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"

    fun get(c: Context): SharedPreferences = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(c: Context) = get(c).getBoolean(KEY_ENABLED, false)
    fun opacity(c: Context) = get(c).getInt(KEY_OPACITY, 100)
    fun sizeDp(c: Context) = get(c).getInt(KEY_SIZE, 64)
    fun stackOn(c: Context) = get(c).getBoolean(KEY_STACK, true)
    const val KEY_SHOW_NOTI_ONLY = "show_noti_only"   // 사이드바: 알림이 있을 때만 보이기
    fun showNotiOnly(c: Context) = get(c).getBoolean(KEY_SHOW_NOTI_ONLY, false)
    const val KEY_SYS_BLUR = "sys_blur"      // 시험: 캡처 대신 시스템(실시간) 블러
    fun sysBlur(c: Context) = get(c).getBoolean(KEY_SYS_BLUR, false)
    const val KEY_PANEL_SHOT = "panel_shot"  // 패널 뒤 화면 캡처해서 뿌옇게
    fun panelShot(c: Context) = get(c).getBoolean(KEY_PANEL_SHOT, true)
    const val KEY_AUTO_TONE = "auto_tone"   // 배경 따라 사이드바 명암 자동 조절
    fun autoTone(c: Context) = get(c).getBoolean(KEY_AUTO_TONE, true)
    const val KEY_HIDE_ONGOING = "hide_ongoing"   // 고정 알림(지울 수 없는 알림) 숨기기
    fun hideOngoing(c: Context) = get(c).getBoolean(KEY_HIDE_ONGOING, false)
    fun panelClear(c: Context) = get(c).getInt(KEY_CLEAR, 45)
    fun cardDark(c: Context) = get(c).getInt(KEY_CARD, 0)
    fun blur(c: Context) = get(c).getInt(KEY_BLUR, 80)
    fun barPos(c: Context) = get(c).getInt(KEY_BAR_POS, 73)
    fun barLen(c: Context) = get(c).getInt(KEY_BAR_LEN, 10)
    fun barW(c: Context) = get(c).getInt(KEY_BAR_W, 5)
    fun sideLeft(c: Context) = get(c).getBoolean(KEY_SIDE_LEFT, false)
    fun buttonMode(c: Context) = get(c).getBoolean(KEY_BUTTON_MODE, false)
    fun btnX(c: Context) = get(c).getInt(KEY_BTN_X, -1)
    fun btnY(c: Context) = get(c).getInt(KEY_BTN_Y, -1)
    fun posX(c: Context) = get(c).getInt(KEY_POS_X, -1)
    fun posY(c: Context) = get(c).getInt(KEY_POS_Y, -1)
}

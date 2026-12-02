package com.mi.onextbox.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mi.onextbox.R
import com.mi.onextbox.notipanel.A11yService
import com.mi.onextbox.notipanel.NotiListenerService
import com.mi.onextbox.notipanel.OverlayService
import com.mi.onextbox.notipanel.PermissionFixer
import com.mi.onextbox.notipanel.Prefs
import com.mi.onextbox.ui.settings.SettingsCardRow
import com.mi.onextbox.ui.settings.SettingsDivider
import com.mi.onextbox.ui.settings.SettingsGroup
import com.mi.onextbox.ui.settings.SettingsSection
import com.mi.onextbox.ui.settings.SettingsToggleRow
import com.mi.onextbox.ui.settings.SettingsWindowDropdownPreference
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/** NotiPanel(떠 있는 알림 패널) 설정 — ONextBox 디자인 */
@Composable
internal fun NotiPanelPage() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember(context) { Prefs.get(context) }

    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var listenerOk by remember { mutableStateOf(listenerEnabled(context)) }
    var a11yOk by remember { mutableStateOf(A11yService.isEnabledInSettings(context)) }
    var rooted by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(Prefs.enabled(context) && overlayOk) }
    var homeInfo by remember { mutableStateOf(A11yService.status(context)) }

    fun refresh() {
        overlayOk = Settings.canDrawOverlays(context)
        listenerOk = listenerEnabled(context)
        a11yOk = A11yService.isEnabledInSettings(context)
        homeInfo = A11yService.status(context)
        enabled = Prefs.enabled(context) && overlayOk
        if (enabled) OverlayService.start(context)
        PermissionFixer.checkRoot { ok -> android.os.Handler(android.os.Looper.getMainLooper()).post { rooted = ok } }
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ── 켜기 ──
    SettingsGroup {
        SettingsToggleRow(
            title = stringResource(R.string.np_set_enable),
            summary = "",
            checked = enabled,
            onCheckedChange = { on ->
                if (on && !Settings.canDrawOverlays(context)) {
                    Toast.makeText(context, R.string.np_toast_need_overlay, Toast.LENGTH_SHORT).show()
                    return@SettingsToggleRow
                }
                enabled = on
                prefs.edit().putBoolean(Prefs.KEY_ENABLED, on).apply()
                if (on) OverlayService.start(context) else OverlayService.stop(context)
            },
            hasDividerBelow = true,
        )
        SettingsDivider()
        SettingsCardRow(
            title = stringResource(R.string.np_set_show5),
            summary = stringResource(R.string.np_set_show5_sub),
            showArrow = true,
            hasDividerAbove = true,
            onClick = {
                val svc = OverlayService.instance
                if (svc == null) Toast.makeText(context, R.string.np_toast_enable_first, Toast.LENGTH_SHORT).show()
                else svc.testShow()
            },
        )
    }

    // ── 권한 ──
    SettingsSection(stringResource(R.string.np_sec_perm))
    SettingsGroup {
        SettingsCardRow(
            title = stringResource(R.string.np_perm_overlay),
            summary = "",
            trailing = stringResource(if (overlayOk) R.string.np_allowed else R.string.np_need_allow),
            hasDividerBelow = true,
            onClick = {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            },
        )
        SettingsDivider()
        SettingsCardRow(
            title = stringResource(R.string.np_perm_listener),
            summary = "",
            trailing = stringResource(if (listenerOk) R.string.np_allowed else R.string.np_need_allow),
            hasDividerAbove = true,
            hasDividerBelow = true,
            onClick = { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        )
        SettingsDivider()
        SettingsCardRow(
            title = stringResource(R.string.np_perm_a11y),
            summary = stringResource(R.string.np_perm_a11y_sub),
            trailing = stringResource(if (a11yOk) R.string.np_state_on else R.string.np_state_off),
            hasDividerAbove = true,
            hasDividerBelow = rooted,
            onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        )
        if (rooted) {
            SettingsDivider()
            SettingsCardRow(
                title = stringResource(R.string.np_perm_fix),
                summary = stringResource(R.string.np_perm_fix_sub),
                showArrow = true,
                hasDividerAbove = true,
                onClick = {
                    Toast.makeText(context, R.string.np_toast_fixing, Toast.LENGTH_SHORT).show()
                    PermissionFixer.restore(context) { ok ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(
                                context,
                                if (ok) R.string.np_toast_fix_ok else R.string.np_toast_fix_fail,
                                Toast.LENGTH_LONG,
                            ).show()
                            refresh()
                        }
                    }
                },
            )
        }
    }
    NotiPanelFooter(
        when {
            PermissionFixer.hasSecureSettings(context) -> stringResource(R.string.np_keep_secure)
            rooted -> stringResource(R.string.np_keep_root)
            else -> stringResource(R.string.np_keep_adb, context.packageName)
        }
    )

    // ── 모양 ──
    var buttonMode by remember { mutableStateOf(Prefs.buttonMode(context)) }
    var sideLeft by remember { mutableStateOf(Prefs.sideLeft(context)) }
    SettingsSection(stringResource(R.string.np_sec_look))
    SettingsGroup {
        SettingsWindowDropdownPreference(
            title = stringResource(R.string.np_sec_look),
            items = listOf(stringResource(R.string.np_mode_bar), stringResource(R.string.np_mode_button)),
            selectedIndex = if (buttonMode) 1 else 0,
            onSelectedIndexChange = { i ->
                buttonMode = i == 1
                prefs.edit().putBoolean(Prefs.KEY_BUTTON_MODE, buttonMode).apply()
            },
        )
        SettingsDivider()
        SettingsToggleRow(
            title = stringResource(R.string.np_set_left),
            summary = "",
            checked = sideLeft,
            enabled = !buttonMode,
            onCheckedChange = { c ->
                sideLeft = c
                prefs.edit().putBoolean(Prefs.KEY_SIDE_LEFT, c).apply()
            },
            hasDividerAbove = true,
        )
    }
    NotiPanelFooter(stringResource(if (buttonMode) R.string.np_mode_button_info else R.string.np_mode_bar_info))

    // ── 언제 보일지 ──
    var notiOnly by remember { mutableStateOf(Prefs.showNotiOnly(context)) }
    SettingsSection(stringResource(R.string.np_sec_display))
    SettingsGroup {
        SettingsWindowDropdownPreference(
            title = stringResource(R.string.np_sec_display),
            items = listOf(stringResource(R.string.np_show_always), stringResource(R.string.np_show_noti_only)),
            selectedIndex = if (notiOnly) 1 else 0,
            onSelectedIndexChange = { i ->
                notiOnly = i == 1
                prefs.edit().putBoolean(Prefs.KEY_SHOW_NOTI_ONLY, notiOnly).apply()
            },
        )
    }
    NotiPanelFooter(stringResource(R.string.np_footer_noti_only))

    // ── 사이드바 ──
    SettingsSection(stringResource(R.string.np_sec_sidebar))
    SettingsGroup {
        NotiPanelSwitch(R.string.np_auto_tone, R.string.np_auto_tone_sub, Prefs.KEY_AUTO_TONE, Prefs.autoTone(context),
            hasDividerBelow = true)
        NotiPanelSlider(R.string.np_opacity, Prefs.KEY_OPACITY, 50, 100, 100, Prefs.opacity(context)) { "$it%" }
        NotiPanelSlider(R.string.np_position, Prefs.KEY_BAR_POS, 5, 95, 73, Prefs.barPos(context),
            subRes = R.string.np_position_sub) { "$it%" }
        NotiPanelSlider(R.string.np_length, Prefs.KEY_BAR_LEN, 3, 30, 10, Prefs.barLen(context),
            subRes = R.string.np_length_sub) { "$it%" }
        NotiPanelSlider(R.string.np_thickness, Prefs.KEY_BAR_W, 2, 14, 5, Prefs.barW(context)) { "${it}dp" }
    }

    // ── 패널 ──
    SettingsSection(stringResource(R.string.np_sec_panel))
    SettingsGroup {
        NotiPanelSwitch(R.string.np_stack, R.string.np_stack_sub, Prefs.KEY_STACK, Prefs.stackOn(context),
            hasDividerBelow = true)
        SettingsDivider()
        NotiPanelSwitch(R.string.np_hide_ongoing, R.string.np_hide_ongoing_sub, Prefs.KEY_HIDE_ONGOING,
            Prefs.hideOngoing(context), hasDividerAbove = true)
    }

    // ── 블러 ──
    var sysBlur by remember { mutableStateOf(Prefs.sysBlur(context)) }
    var panelShot by remember { mutableStateOf(Prefs.panelShot(context) && !sysBlur) }
    SettingsSection(stringResource(R.string.np_sec_blur))
    SettingsGroup {
        // 실시간 블러와 캡처 블러는 둘 중 하나만 (둘 다 끄면 반투명 배경)
        SettingsToggleRow(
            title = stringResource(R.string.np_sys_blur),
            summary = stringResource(R.string.np_sys_blur_sub),
            checked = sysBlur,
            onCheckedChange = { c ->
                sysBlur = c
                if (c) panelShot = false
                val edit = prefs.edit().putBoolean(Prefs.KEY_SYS_BLUR, c)
                if (c) edit.putBoolean(Prefs.KEY_PANEL_SHOT, false)
                edit.apply()
            },
            hasDividerBelow = true,
        )
        SettingsDivider()
        SettingsToggleRow(
            title = stringResource(R.string.np_panel_shot),
            summary = stringResource(R.string.np_panel_shot_sub),
            checked = panelShot,
            onCheckedChange = { c ->
                panelShot = c
                if (c) sysBlur = false
                val edit = prefs.edit().putBoolean(Prefs.KEY_PANEL_SHOT, c)
                if (c) edit.putBoolean(Prefs.KEY_SYS_BLUR, false)
                edit.apply()
            },
            hasDividerAbove = true,
            hasDividerBelow = true,
        )
        NotiPanelSlider(R.string.np_card_dark, Prefs.KEY_CARD, 0, 100, 0, Prefs.cardDark(context),
            subRes = R.string.np_card_dark_sub) { "$it%" }
        NotiPanelSlider(R.string.np_panel_blur, Prefs.KEY_BLUR, 0, 150, 80, Prefs.blur(context)) { "$it" }
        NotiPanelSlider(R.string.np_panel_clear, Prefs.KEY_CLEAR, 0, 100, 45, Prefs.panelClear(context),
            subRes = R.string.np_panel_clear_sub) { "$it%" }
    }

    // ── 상태 ──
    SettingsSection(stringResource(R.string.np_sec_status))
    val blurText = run {
        val wm = context.getSystemService(WindowManager::class.java)
        when {
            Build.VERSION.SDK_INT < 31 -> stringResource(R.string.np_blur_old)
            !wm.isCrossWindowBlurEnabled -> stringResource(R.string.np_blur_off)
            else -> stringResource(R.string.np_blur_ok)
        }
    }
    SettingsGroup {
        SettingsCardRow(
            title = blurText,
            summary = homeInfo,
        )
    }
    NotiPanelFooter(stringResource(R.string.np_footer_howto))
}

private fun listenerEnabled(c: Context): Boolean {
    val cn = ComponentName(c, NotiListenerService::class.java).flattenToString()
    return Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")?.contains(cn) == true
}

@Composable
private fun NotiPanelFooter(text: String) {
    Text(
        text = text,
        style = COUITheme.textStyles.footnote1.copy(fontSize = 12.sp, lineHeight = 18.sp),
        color = COUITheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, bottom = 16.dp),
    )
}

@Composable
private fun NotiPanelSwitch(
    titleRes: Int,
    subRes: Int,
    key: String,
    initial: Boolean,
    hasDividerAbove: Boolean = false,
    hasDividerBelow: Boolean = false,
) {
    val context = LocalContext.current
    var checked by remember(key) { mutableStateOf(initial) }
    SettingsToggleRow(
        title = stringResource(titleRes),
        summary = stringResource(subRes),
        checked = checked,
        onCheckedChange = { c ->
            checked = c
            Prefs.get(context).edit().putBoolean(key, c).apply()
        },
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow,
    )
}

@Composable
private fun NotiPanelSlider(
    titleRes: Int,
    key: String,
    from: Int,
    to: Int,
    default: Int,
    initial: Int,
    subRes: Int? = null,
    format: (Int) -> String,
) {
    val context = LocalContext.current
    var value by remember(key) { mutableIntStateOf(initial.coerceIn(from, to)) }
    fun save(v: Int) {
        value = v
        Prefs.get(context).edit().putInt(key, v).apply()
    }
    FeatureSliderRow(
        heading = stringResource(titleRes) + (subRes?.let { " · " + stringResource(it) } ?: ""),
        currentValue = format(value),
        value = value.toFloat(),
        valueRange = from.toFloat()..to.toFloat(),
        steps = (to - from - 1).coerceAtLeast(0),
        onValueChange = { save(it.roundToInt()) },
        onReset = { save(default) },
    )
}

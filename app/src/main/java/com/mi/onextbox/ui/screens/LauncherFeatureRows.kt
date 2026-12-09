package com.mi.onextbox.ui.screens

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mi.onextbox.R
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.LauncherDockCorners
import com.mi.onextbox.lsp.ModernXposedPreferenceSync
import com.mi.onextbox.lsp.LspConfig.LauncherFeature
import com.mi.onextbox.ui.settings.SettingsDivider
import com.mi.onextbox.ui.settings.SettingsToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal data class LauncherFeatureItem(
    val feature: LauncherFeature,
    @param:StringRes val title: Int,
    @param:StringRes val summary: Int = 0,
    val parent: LauncherFeature? = null,
)

internal object LauncherFeatureItems {
    val pages = listOf(
        LauncherFeatureItem(LauncherFeature.RightmostCategories, R.string.launcher_rightmost_categories, R.string.launcher_rightmost_categories_summary),
    )
    val recent = listOf(
        LauncherFeatureItem(LauncherFeature.RecentMemory, R.string.launcher_recent_memory),
        LauncherFeatureItem(LauncherFeature.DisablePreviousTaskAutoFocus, R.string.launcher_disable_previous_task_auto_focus),
        LauncherFeatureItem(LauncherFeature.RecentIconAppDetails, R.string.launcher_recent_icon_app_details),
        LauncherFeatureItem(LauncherFeature.OldClearButton, R.string.launcher_old_clear_button),
        LauncherFeatureItem(LauncherFeature.HideClearButton, R.string.launcher_hide_clear_button),
    )
    val badges = listOf(
        LauncherFeatureItem(LauncherFeature.HideShortcutBadge, R.string.launcher_hide_shortcut_badge, R.string.launcher_hide_shortcut_badge_summary),
        LauncherFeatureItem(LauncherFeature.HideWorkBadge, R.string.launcher_hide_work_badge, R.string.launcher_hide_work_badge_summary),
        LauncherFeatureItem(LauncherFeature.HideCloneBadge, R.string.launcher_hide_clone_badge, R.string.launcher_hide_clone_badge_summary),
        LauncherFeatureItem(LauncherFeature.HideUpdateDot, R.string.launcher_hide_update_dot, R.string.launcher_hide_update_dot_summary),
        LauncherFeatureItem(LauncherFeature.ColorfulNotificationDot, R.string.launcher_colorful_notification_dot, R.string.launcher_colorful_notification_dot_summary),
        LauncherFeatureItem(LauncherFeature.NotificationDotShadow, R.string.launcher_notification_dot_shadow, R.string.launcher_notification_dot_shadow_summary),
        LauncherFeatureItem(LauncherFeature.AllNumberBadge, R.string.launcher_all_number_badge, R.string.launcher_all_number_badge_summary),
    )
    val folder = listOf(
        LauncherFeatureItem(LauncherFeature.FolderReturnHome, R.string.launcher_folder_return_home),
        LauncherFeatureItem(LauncherFeature.FolderFollowIconCorners, R.string.launcher_folder_follow_icon_corners),
        LauncherFeatureItem(LauncherFeature.HideFolderBackground, R.string.launcher_hide_folder_background),
        LauncherFeatureItem(LauncherFeature.HideFolderIndicator, R.string.launcher_hide_folder_indicator),
        LauncherFeatureItem(LauncherFeature.BlockFolderIndicatorTouch, R.string.launcher_block_folder_indicator_touch,
            R.string.launcher_block_folder_indicator_touch_summary, parent = LauncherFeature.HideFolderIndicator),
        LauncherFeatureItem(LauncherFeature.UnlimitedFolderInput, R.string.launcher_unlimited_folder_input, R.string.launcher_unlimited_folder_input_summary),
        LauncherFeatureItem(LauncherFeature.FreeFolder, R.string.launcher_free_folder, R.string.launcher_free_folder_summary),
    )
    val dock = listOf(
        LauncherFeatureItem(LauncherFeature.Dock, R.string.launcher_dock, R.string.launcher_dock_summary),
        LauncherFeatureItem(LauncherFeature.DockBlur, R.string.launcher_dock_blur, R.string.launcher_dock_blur_summary,
            parent = LauncherFeature.Dock),
    )
    val effects = listOf(
        LauncherFeatureItem(LauncherFeature.ForceBlur, R.string.launcher_force_blur_title, R.string.launcher_force_blur_summary),
    )
    val all = pages + recent + badges + folder + dock + effects
}

@Composable
internal fun LauncherFeatureRows(items: List<LauncherFeatureItem>, hasDividerBelow: Boolean = false,
    hasDividerAbove: Boolean = false,
    additionalRows: (FeatureAnimatedGroupScope.(Map<LauncherFeature, Boolean>) -> Unit)? = null) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val writeLock = remember { Mutex() }
    val states = remember(context, items) {
        mutableStateMapOf<LauncherFeature, Boolean>().apply {
            items.forEach { put(it.feature, LspConfig.isLauncherFeatureEnabled(context, it.feature)) }
        }
    }
    DisposableEffect(context, owner, items) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                items.forEach { states[it.feature] = LspConfig.isLauncherFeatureEnabled(context, it.feature) }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    FeatureAnimatedRows(
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow,
        animateChanges = additionalRows != null || items.any { it.parent != null },
    ) {
        items.forEach { item ->
            val rowEnabled = item.parent == null || states[item.parent] == true
            row(item.feature, visible = rowEnabled) { above, below ->
                SettingsToggleRow(
                    title = stringResource(item.title),
                    summary = if (item.summary != 0) stringResource(item.summary) else "",
                    checked = states[item.feature] == true,
                    enabled = rowEnabled,
                    onCheckedChange = { enabled ->
                        if (rowEnabled) {
                            states[item.feature] = enabled
                            scope.launch {
                                writeLock.withLock {
                                    withContext(Dispatchers.IO) {
                                        LspConfig.setLauncherFeatureEnabled(context, item.feature, enabled)
                                    }
                                }
                            }
                        }
                    },
                    hasDividerAbove = above,
                    hasDividerBelow = below,
                )
            }
        }
        additionalRows?.invoke(this, states)
    }
}

@Composable
internal fun LauncherDockRows() {
    val context = LocalContext.current.applicationContext
    val editor = rememberCustomization(setOf(LauncherDockCorners.MODE, LauncherDockCorners.RADIUS), LauncherDockCorners::read)
    val state = editor.state
    val modes = listOf(
        LauncherDockCorners.SYSTEM to stringResource(R.string.custom_system_default),
        LauncherDockCorners.ICON to stringResource(R.string.launcher_dock_follow_icon_radius),
        LauncherDockCorners.CUSTOM to stringResource(R.string.launcher_dock_custom_radius),
    )
    LauncherFeatureRows(LauncherFeatureItems.dock) { states ->
        val enabled = states[LauncherFeature.Dock] == true
        row(LauncherDockCorners.MODE, visible = enabled) { above, below ->
            OptionDropdownRow(title = stringResource(R.string.launcher_dock_corners), summary = "",
                options = modes, selectedLabel = modes.first { it.first == state.mode }.second, selectedValue = state.mode,
                onValueChange = { mode -> editor.save(LauncherDockCorners.MODE, state.copy(mode = mode)) {
                    ModernXposedPreferenceSync.setIntAndSync(context, LauncherDockCorners.MODE, mode)
                } }, interactionEnabled = editor.savingKey == null, hasDividerAbove = above, hasDividerBelow = below)
        }
        row(LauncherDockCorners.RADIUS, visible = enabled && state.mode == LauncherDockCorners.CUSTOM) { above, below ->
            fun save(radius: Int) = editor.save(LauncherDockCorners.RADIUS, editor.state.copy(radiusDp = radius)) {
                ModernXposedPreferenceSync.setIntAndSync(context, LauncherDockCorners.RADIUS, radius)
            }
            FeatureSliderRow(heading = stringResource(R.string.launcher_dock_custom_radius),
                currentValue = "${state.radiusDp} dp", value = state.radiusDp.toFloat(),
                valueRange = 0f..LauncherDockCorners.MAX_DP.toFloat(), steps = LauncherDockCorners.MAX_DP - 1,
                onValueChange = { editor.state = editor.state.copy(radiusDp = it.roundToInt()) },
                onValueChangeFinished = { save(editor.state.radiusDp) }, onReset = { save(LauncherDockCorners.DEFAULT_DP) },
                interactionEnabled = editor.savingKey == null, hasDividerAbove = above, hasDividerBelow = below)
        }
    }
}

package com.mi.onextbox.ui.screens

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mi.onextbox.ui.common.rememberSystemAdaptationVersion
import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.R
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.LauncherSearchWidth
import com.mi.onextbox.lsp.LauncherIndicatorTap
import com.mi.onextbox.lsp.FeatureSliderRules
import com.mi.onextbox.ui.common.AssistantScreenOption
import com.mi.onextbox.ui.settings.SettingsDivider
import com.mi.onextbox.ui.settings.SettingsGroup
import com.mi.onextbox.ui.settings.SettingsSection
import com.mi.onextbox.ui.settings.SettingsToggleRow
import com.mi.onextbox.ui.settings.SettingsWindowDropdownPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun DesktopFeaturesPage(
    mode: FeaturePageMode,
    launcherLayoutUnlocked: Boolean,
    onLauncherLayoutUnlockedChange: (Boolean) -> Unit,
    assistantScreenOption: AssistantScreenOption,
    onAssistantScreenOptionChange: (AssistantScreenOption) -> Unit,
    recentTaskRadiusEnabled: Boolean,
    onRecentTaskRadiusEnabledChange: (Boolean) -> Unit,
    recentTaskRadiusDp: Int,
    onRecentTaskRadiusDpChange: (Int) -> Unit,
    onOpenSubPage: (FeaturePageMode) -> Unit,
) {
    val oxygen15 = rememberSystemAdaptationVersion() == SystemAdaptationVersion.OxygenOs15
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hideWidgetLabelsEnabled by rememberSaveable {
        mutableStateOf(LspConfig.isLauncherHideWidgetLabelsEnabled(context))
    }
    var launcherSearchBarMode by rememberSaveable {
        mutableStateOf(LspConfig.getLauncherSearchBarMode(context))
    }
    var launcherSearchCompatibility by rememberSaveable {
        mutableStateOf(LspConfig.isLauncherSearchCompatibilityEnabled(context))
    }

    if (mode == FeaturePageMode.DesktopPages) {
        SettingsSection(title = stringResource(R.string.feature_group_minus_one))
        SettingsGroup {
            AssistantScreenRow(
                title = stringResource(R.string.event_page_tool_title),
                summary = stringResource(R.string.event_page_tool_summary),
                selectedOption = assistantScreenOption,
                onOptionChange = onAssistantScreenOptionChange,
                hasDividerAbove = false,
                hasDividerBelow = false,
            )
        }

        if (oxygen15) return
        SettingsSection(title = stringResource(R.string.launcher_group_pages))
        SettingsGroup { LauncherFeatureRows(LauncherFeatureItems.pages) }
    }

    if (mode == FeaturePageMode.DesktopLayout) {
        SettingsSection(title = stringResource(R.string.feature_group_layout))
        SettingsGroup {
            SettingsToggleRow(
                title = stringResource(R.string.feature_launcher_layout_unlock_title),
                summary = stringResource(R.string.feature_launcher_layout_unlock_summary),
                checked = launcherLayoutUnlocked,
                onCheckedChange = onLauncherLayoutUnlockedChange,
                hasDividerAbove = false,
                hasDividerBelow = true,
            )
            SettingsDivider()
            LauncherGridSettingsGroup()
        }

        SettingsSection(title = stringResource(R.string.launcher_group_widgets))
        SettingsGroup {
            SettingsToggleRow(
                title = stringResource(R.string.feature_launcher_hide_widget_labels_title),
                summary = stringResource(R.string.feature_launcher_hide_widget_labels_summary),
                checked = hideWidgetLabelsEnabled,
                onCheckedChange = { enabled ->
                    hideWidgetLabelsEnabled = enabled
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            LspConfig.setLauncherHideWidgetLabelsEnabled(context, enabled)
                        }
                    }
                },
                hasDividerAbove = false,
                hasDividerBelow = false,
            )
        }

        if (oxygen15) return
        SettingsSection(title = stringResource(R.string.desktop_category_search))
        FeatureAnimatedGroup {
        row(0) { above, below ->
            LauncherSearchBarModeRow(
                title = stringResource(R.string.feature_launcher_taskbar_search_box_title),
                summary = stringResource(R.string.feature_launcher_taskbar_search_box_summary),
                selectedMode = launcherSearchBarMode,
                onModeChange = { mode ->
                    launcherSearchBarMode = mode
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            LspConfig.setLauncherSearchBarMode(context, mode)
                        }
                    }
                },
                hasDividerAbove = above,
                hasDividerBelow = below,
            )
        }
        row(1, visible = launcherSearchBarMode == LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA) { above, below ->
            LauncherSearchWidthRow(LauncherSearchWidth.CHINA, R.string.launcher_search_width_china, above, below)
        }
        row(2, visible = launcherSearchBarMode == LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL) { above, below ->
            LauncherSearchWidthRow(LauncherSearchWidth.GOOGLE, R.string.launcher_search_width_google, above, below)
        }
        row(3, visible = launcherSearchBarMode != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF) { above, below ->
            SettingsToggleRow(
                title = stringResource(R.string.feature_launcher_search_compatibility_title),
                summary = stringResource(R.string.feature_launcher_search_compatibility_summary),
                checked = launcherSearchCompatibility,
                enabled = launcherSearchBarMode != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF,
                onCheckedChange = { enabled ->
                    if (launcherSearchBarMode != LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF) {
                        launcherSearchCompatibility = enabled
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                LspConfig.setLauncherSearchCompatibilityEnabled(context, enabled)
                            }
                        }
                    }
                },
                hasDividerAbove = above,
                hasDividerBelow = below,
            )
        }
    }

        SettingsSection(title = stringResource(R.string.launcher_group_page_indicator))
        SettingsGroup { PageIndicatorTapRow() }

        SettingsSection(title = stringResource(R.string.launcher_group_dock))
        SettingsGroup { LauncherDockRows() }

        SettingsSection(title = stringResource(R.string.launcher_group_effects))
        SettingsGroup { LauncherFeatureRows(LauncherFeatureItems.effects) }
    }

    if (mode == FeaturePageMode.DesktopRecent) {
        SettingsSection(title = stringResource(R.string.launcher_group_app_management))
        SettingsGroup {
            com.mi.onextbox.ui.settings.SettingsCardRow(
                title = stringResource(R.string.hide_recent_apps_title),
                summary = stringResource(R.string.hide_recent_apps_summary),
                showArrow = true, onClick = { onOpenSubPage(FeaturePageMode.DesktopHiddenApps) })
        }
        LauncherSwipeTopSettingsGroup()
        SettingsSection(title = stringResource(R.string.launcher_group_recent_interaction))
        SettingsGroup {
            LauncherFeatureRows(LauncherFeatureItems.recent, hasDividerBelow = true)
            RecentTaskRadiusRow(
                title = stringResource(R.string.feature_recent_task_radius_title),
                checked = recentTaskRadiusEnabled,
                onCheckedChange = onRecentTaskRadiusEnabledChange,
                valueDp = recentTaskRadiusDp,
                onValueDpChange = onRecentTaskRadiusDpChange,
                hasDividerAbove = true,
            )
        }

    }
    if (mode == FeaturePageMode.DesktopIcons) {
        SettingsSection(title = stringResource(R.string.custom_icon_size))
        SystemCustomizationGroup(com.mi.onextbox.lsp.SystemCustomizationSettings.Feature.DesktopIconSize)
        if (oxygen15) LauncherIconMenuSettingsGroup(oxygen15DesktopIconTitles) else LauncherIconMenuSettingsGroup()
        SettingsSection(title = stringResource(R.string.launcher_group_badges))
        SettingsGroup { LauncherFeatureRows(LauncherFeatureItems.badges.filter { !oxygen15 || it.title in oxygen15DesktopIconTitles }) }

        SettingsSection(title = stringResource(R.string.launcher_group_folder))
        SettingsGroup {
            SystemCustomizationRows(com.mi.onextbox.lsp.SystemCustomizationSettings.Feature.FolderLayout,
                hasDividerBelow = true)
            SystemCustomizationRows(com.mi.onextbox.lsp.SystemCustomizationSettings.Feature.FolderIconSize,
                hasDividerAbove = true, hasDividerBelow = true)
            LauncherFeatureRows(LauncherFeatureItems.folder.filter {
                if (oxygen15) it.title in oxygen15DesktopIconTitles else it.title != R.string.launcher_folder_follow_icon_corners
            }, hasDividerAbove = true)
        }

    }
}

@Composable
private fun LauncherSearchWidthRow(key: String, title: Int, above: Boolean, below: Boolean) {
    val context = LocalContext.current.applicationContext
    val editor = rememberCustomization(setOf(key)) { LauncherSearchWidth.read(it, key) }
    fun save(value: Int) = editor.save(key, value) { LauncherSearchWidth.save(context, key, value) }
    FeatureSliderRow(
        heading = stringResource(title),
        currentValue = "${editor.state}%",
        value = editor.state.toFloat(),
        valueRange = LauncherSearchWidth.MIN.toFloat()..LauncherSearchWidth.MAX.toFloat(),
        steps = LauncherSearchWidth.MAX - LauncherSearchWidth.MIN - 1,
        interactionEnabled = editor.savingKey == null,
        onValueChange = { editor.state = it.roundToInt() },
        onValueChangeFinished = { save(editor.state) },
        onReset = { save(LauncherSearchWidth.DEFAULT) },
        hasDividerAbove = above,
        hasDividerBelow = below,
    )
}

@Composable
private fun PageIndicatorTapRow() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var target by rememberSaveable { mutableStateOf(LauncherIndicatorTap.read(context)) }
    val options = listOf(
        LauncherIndicatorTap.BREENO to stringResource(R.string.page_indicator_tap_breeno),
        LauncherIndicatorTap.GOOGLE_SEARCH to stringResource(R.string.page_indicator_tap_google_search),
    )
    OptionDropdownRow(
        title = stringResource(R.string.page_indicator_tap_title),
        summary = stringResource(R.string.page_indicator_tap_summary),
        selectedLabel = options.firstOrNull { it.first == target }?.second ?: options.first().second,
        options = options,
        selectedValue = target,
        onValueChange = { value ->
            target = value
            scope.launch { withContext(Dispatchers.IO) { LauncherIndicatorTap.save(context, value) } }
        },
        hasDividerAbove = false,
        hasDividerBelow = false,
    )
}

@Composable
internal fun AssistantScreenRow(
    title: String,
    summary: String,
    selectedOption: AssistantScreenOption,
    onOptionChange: (AssistantScreenOption) -> Unit,
    hasDividerAbove: Boolean,
    hasDividerBelow: Boolean,
) {
    val options = listOf(
        AssistantScreenOption.Shelf to stringResource(R.string.event_shelf_option),
        AssistantScreenOption.Disabled to stringResource(R.string.event_disable_option),
        AssistantScreenOption.Default to stringResource(R.string.event_default_option),
    )
    val selectedLabel = options.firstOrNull { it.first == selectedOption }?.second ?: options.last().second
    OptionDropdownRow(
        title = title,
        summary = summary,
        selectedLabel = selectedLabel,
        options = options,
        selectedValue = selectedOption,
        onValueChange = onOptionChange,
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow,
    )
}

@Composable
internal fun LauncherSearchBarModeRow(
    title: String,
    summary: String,
    selectedMode: Int,
    onModeChange: (Int) -> Unit,
    hasDividerAbove: Boolean,
    hasDividerBelow: Boolean,
    interactionEnabled: Boolean = true,
) {
    val options = listOf(
        LspConfig.LAUNCHER_SEARCH_BAR_MODE_CHINA to
            stringResource(R.string.feature_launcher_search_bar_mode_china),
        LspConfig.LAUNCHER_SEARCH_BAR_MODE_INTERNATIONAL to
            stringResource(R.string.feature_launcher_search_bar_mode_international),
        LspConfig.LAUNCHER_SEARCH_BAR_MODE_OFF to
            stringResource(R.string.feature_launcher_search_bar_mode_off),
    )
    val selectedLabel = options.firstOrNull { it.first == selectedMode }?.second
        ?: options.last().second
    OptionDropdownRow(
        title = title,
        summary = summary,
        selectedLabel = selectedLabel,
        options = options,
        selectedValue = selectedMode,
        onValueChange = onModeChange,
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow,
        interactionEnabled = interactionEnabled,
    )
}

@Composable
internal fun <T> OptionDropdownRow(
    title: String,
    summary: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    onValueChange: (T) -> Unit,
    hasDividerAbove: Boolean,
    hasDividerBelow: Boolean,
    interactionEnabled: Boolean = true,
) {
    val selectedIndex = options
        .indexOfFirst { it.first == selectedValue }
        .takeIf { it >= 0 }
        ?: 0
    FeatureSegmentPosition(
        index = if (hasDividerAbove) 1 else 0,
        count = 1 + (if (hasDividerAbove) 1 else 0) + (if (hasDividerBelow) 1 else 0),
    ) {
    SettingsWindowDropdownPreference(
        title = title,
        summary = summary.takeIf { it.isNotBlank() },
        items = options.map { it.second },
        selectedIndex = selectedIndex,
        interactionEnabled = interactionEnabled,
        onSelectedIndexChange = { index ->
            options.getOrNull(index)?.first?.let(onValueChange)
        },
    )
    }
}

@Composable
internal fun RecentTaskRadiusRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    valueDp: Int,
    onValueDpChange: (Int) -> Unit,
    hasDividerAbove: Boolean,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val defaultRadiusDp by produceState<Int?>(null, context, configuration) {
        value = withContext(Dispatchers.IO) { systemRecentTaskRadiusDp(context) }
    }
    val radiusPreference = FeatureSliderRules.normalizeRadius(valueDp)
    val displayedRadius = if (radiusPreference == FeatureSliderRules.SYSTEM_DEFAULT) {
        defaultRadiusDp ?: FeatureSliderRules.RECENT_RADIUS_PREVIEW_DP
    } else valueDp
    FeatureAnimatedRows(hasDividerAbove = hasDividerAbove) {
    row("main") { above, below ->
        SettingsToggleRow(
            title = title,
            summary = "",
            checked = checked,
            onCheckedChange = onCheckedChange,
            hasDividerAbove = above,
            hasDividerBelow = below,
        )
    }
    row("radius", visible = checked) { above, below ->
        FeatureSliderRow(
            heading = stringResource(R.string.feature_recent_task_radius_label),
            currentValue = if (radiusPreference == FeatureSliderRules.SYSTEM_DEFAULT) {
                stringResource(R.string.feature_slider_current_default)
            } else stringResource(R.string.feature_slider_current_dp, valueDp),
            value = displayedRadius.toFloat(),
            valueRange = 0f..260f,
            steps = 259,
            enabled = checked,
            onValueChange = { onValueDpChange(FeatureSliderRules.radiusFromSlider(it.roundToInt(), defaultRadiusDp)) },
            onReset = { onValueDpChange(FeatureSliderRules.SYSTEM_DEFAULT) },
            hasDividerAbove = above,
            hasDividerBelow = below,
        )
    }
    }
}

@SuppressLint("DiscouragedApi")
private fun systemRecentTaskRadiusDp(context: Context): Int? = runCatching {
    val resources = context.packageManager.getResourcesForApplication("com.android.launcher")
    val density = resources.displayMetrics.density
    if (density <= 0f) return@runCatching null
    FeatureSliderRules.recentRadiusResourceNames.firstNotNullOfOrNull { name ->
        val id = resources.getIdentifier(name, "dimen", "com.android.launcher")
        if (id == 0) null
        else (resources.getDimension(id) / density).takeIf { it.isFinite() && it >= 0f }?.roundToInt()
    }
}.getOrNull()

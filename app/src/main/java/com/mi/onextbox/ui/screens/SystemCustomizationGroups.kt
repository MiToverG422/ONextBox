package com.mi.onextbox.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mi.onextbox.R
import com.mi.onextbox.lsp.SystemAdaptationVersion
import com.mi.onextbox.ui.common.LocalFeatureCatalog
import com.mi.onextbox.lsp.SystemCustomizationSettings as Settings
import com.mi.onextbox.ui.settings.SettingsDivider
import com.mi.onextbox.ui.settings.SettingsGroup
import com.mi.onextbox.ui.settings.SettingsToggleRow
import kotlin.math.roundToInt

@Composable
internal fun SystemCustomizationGroup(feature: Settings.Feature) {
    SettingsGroup { SystemCustomizationRows(feature) }
}

@Composable
internal fun SystemCustomizationRows(
    feature: Settings.Feature,
    hasDividerAbove: Boolean = false,
    hasDividerBelow: Boolean = false,
    showSummary: Boolean = true,
) {
    val definition = systemCustomizationDefinition(feature)
    val values = when (feature) {
        Settings.Feature.FolderLayout -> listOf(Settings.folderColumns to R.string.custom_folder_columns,
            Settings.folderRows to R.string.custom_folder_rows)
        Settings.Feature.DesktopIconSize -> listOf(Settings.iconAdjustment to R.string.custom_icon_size)
        Settings.Feature.FolderIconSize -> listOf(Settings.folderIconPercent to R.string.launcher_folder_icon_size)
        Settings.Feature.NotificationClearSize -> listOf(Settings.clearPercent to R.string.custom_clear_size)
        Settings.Feature.VolumeSteps -> listOf(Settings.mediaSteps to R.string.custom_volume_media,
            Settings.ringSteps to R.string.custom_volume_ring, Settings.notificationSteps to R.string.custom_volume_notification,
            Settings.alarmSteps to R.string.custom_volume_alarm, Settings.callSteps to R.string.custom_volume_call)
        else -> emptyList()
    }
    val context = LocalContext.current.applicationContext
    val editor = rememberCustomization(setOf(feature.key) + values.map { it.first.key }) {
        Settings.state(it, feature, values.map { pair -> pair.first })
    }
    val state = editor.state
    val summary = if (LocalFeatureCatalog.current.adaptation == SystemAdaptationVersion.OxygenOs15) {
        definition.summary
    } else when (feature) {
        Settings.Feature.FolderLayout -> R.string.custom_folder_layout_restart_summary
        Settings.Feature.DesktopIconSize -> R.string.custom_desktop_icon_size_restart_summary
        else -> definition.summary
    }
    SettingsToggleRow(
        title = stringResource(definition.title),
        summary = if (showSummary && summary != 0) stringResource(summary) else "",
        checked = state.enabled,
        interactionEnabled = editor.savingKey == null,
        onCheckedChange = { enabled ->
            editor.save(feature.key, state.copy(enabled = enabled)) { Settings.set(context, feature, enabled) }
        },
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow || (state.enabled && values.isNotEmpty()),
    )
    if (hasDividerBelow) SettingsDivider()
    if (values.isNotEmpty()) {
        FeatureExpandableVisibility(visible = state.enabled) {
            Column {
                if (!hasDividerBelow) SettingsDivider()
                values.forEachIndexed { index, (number, title) ->
                    val selected = state.values.getValue(number.key)
                    fun save(value: Int) = editor.save(number.key,
                        editor.state.copy(values = editor.state.values + (number.key to value))) {
                        Settings.set(context, number, value)
                    }
                    val label = when {
                        number == Settings.iconAdjustment -> "$selected (${(com.mi.onextbox.lsp.SystemCustomizationRules.iconScale(selected) * 100).roundToInt()}%)"
                        number == Settings.folderIconPercent || number == Settings.clearPercent -> "$selected%"
                        feature == Settings.Feature.VolumeSteps && selected == 0 -> stringResource(R.string.custom_system_default)
                        else -> selected.toString()
                    }
                    FeatureSliderRow(heading = stringResource(title), currentValue = label,
                        value = selected.toFloat(), valueRange = number.min.toFloat()..number.max.toFloat(),
                        steps = number.max - number.min - 1, interactionEnabled = state.enabled && editor.savingKey == null,
                        onValueChange = { editor.state = editor.state.copy(values = editor.state.values +
                            (number.key to it.roundToInt())) },
                        onValueChangeFinished = { save(editor.state.values.getValue(number.key)) },
                        onReset = { save(number.default) }, hasDividerAbove = true,
                        hasDividerBelow = index < values.lastIndex || hasDividerBelow)
                    if (index < values.lastIndex || hasDividerBelow) SettingsDivider()
                }
            }
        }
    }
}

private val systemCustomizationDefinitions = Settings.Feature.entries.associateWith(::createSystemCustomizationDefinition)

internal fun systemCustomizationDefinition(feature: Settings.Feature): SharedFeatureDefinitions.Toggle =
    systemCustomizationDefinitions.getValue(feature)

private fun createSystemCustomizationDefinition(feature: Settings.Feature): SharedFeatureDefinitions.Toggle {
    val (title, summary, page) = when (feature) {
        Settings.Feature.GalleryDeleteCountdown -> Triple(R.string.gallery_skip_delete_countdown,
            R.string.gallery_skip_delete_countdown_summary, FeaturePageMode.GalleryGeneral)
        Settings.Feature.MultiAppRestrictions -> Triple(R.string.multiapp_remove_restrictions,
            R.string.multiapp_remove_restrictions_summary, FeaturePageMode.MultiApp)
        Settings.Feature.MultiAppPerAppLimit -> Triple(R.string.multiapp_extend_per_app_limit,
            R.string.multiapp_extend_per_app_limit_summary, FeaturePageMode.MultiApp)
        Settings.Feature.FolderLayout -> Triple(R.string.custom_folder_layout,
            R.string.custom_folder_layout_summary, FeaturePageMode.DesktopIcons)
        Settings.Feature.DesktopIconSize -> Triple(R.string.custom_desktop_icon_size,
            R.string.custom_desktop_icon_size_summary, FeaturePageMode.DesktopIcons)
        Settings.Feature.FolderIconSize -> Triple(R.string.launcher_folder_icon_size, 0, FeaturePageMode.DesktopIcons)
        Settings.Feature.VolumeSteps -> Triple(R.string.custom_volume_steps,
            R.string.custom_volume_steps_summary, FeaturePageMode.SystemUiVolume)
        Settings.Feature.NotificationClearSize -> Triple(R.string.custom_notification_clear_size,
            R.string.custom_notification_clear_size_summary, FeaturePageMode.SystemUiNotificationCenter)
    }
    return SharedFeatureDefinitions.Toggle(title, summary, page,
        { Settings.enabled(it, feature) }, { context, enabled -> Settings.set(context, feature, enabled) })
}

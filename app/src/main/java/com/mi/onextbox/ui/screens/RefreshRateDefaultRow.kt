package com.mi.onextbox.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mi.onextbox.R
import com.mi.onextbox.lsp.RefreshRateDefaultRules
import com.mi.onextbox.lsp.RefreshRateDefaultSettings
import com.mi.onextbox.ui.settings.SettingsWindowDropdownPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Temporary ONextBox selector for the default high refresh rate (later also offered in system Settings). */
@Composable
internal fun RefreshRateDefaultRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val values = listOf(0) + RefreshRateDefaultRules.CHOICES_HZ
    var selected by remember { mutableIntStateOf(RefreshRateDefaultSettings.get(context)) }
    SettingsWindowDropdownPreference(
        items = values.map { if (it == 0) stringResource(R.string.feature_default_refresh_rate_off) else "$it Hz" },
        selectedIndex = values.indexOf(selected).coerceAtLeast(0),
        title = stringResource(R.string.feature_default_refresh_rate_title),
        summary = stringResource(R.string.feature_default_refresh_rate_summary),
        onSelectedIndexChange = { index ->
            val hz = values[index]
            selected = hz
            scope.launch { withContext(Dispatchers.IO) { RefreshRateDefaultSettings.set(context, hz) } }
        },
    )
}

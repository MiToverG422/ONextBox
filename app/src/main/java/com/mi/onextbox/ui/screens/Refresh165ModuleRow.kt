package com.mi.onextbox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mi.onextbox.R
import com.mi.onextbox.ui.common.Refresh165Module
import com.mi.onextbox.ui.common.restartScopePackages
import com.mi.onextbox.ui.settings.SettingsCardRow
import com.mi.onextbox.ui.settings.SettingsDivider
import com.mi.onextbox.ui.settings.SettingsToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Refresh165 KernelSU 모듈 켜기/끄기. 처음 켤 때만 모듈 zip을 고른다. */
@Composable
internal fun Refresh165ModuleRow(hasDividerAbove: Boolean = false, hasDividerBelow: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Refresh165Module.State?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var needsReboot by remember { mutableStateOf(false) }
    val rebootMessage = stringResource(R.string.refresh165_module_reboot)
    val installingMessage = stringResource(R.string.refresh165_module_installing)
    val failedFormat = stringResource(R.string.refresh165_module_failed)

    LaunchedEffect(Unit) { state = withContext(Dispatchers.IO) { Refresh165Module.state() } }

    fun run(action: () -> Result<Unit>) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { action() }
            state = withContext(Dispatchers.IO) { Refresh165Module.state() }
            message = result.fold({ null }, { failedFormat.format(it.message.orEmpty()) })
            if (result.isSuccess) needsReboot = true
            busy = false
        }
    }

    fun install() {
        message = installingMessage
        run { Refresh165Module.install(context) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val stored = withContext(Dispatchers.IO) { runCatching { Refresh165Module.storeZip(context, uri) } }
            busy = false
            stored.fold({ install() }, { message = failedFormat.format(it.message.orEmpty()) })
        }
    }

    val current = state
    SettingsToggleRow(
        title = stringResource(R.string.refresh165_module_title),
        summary = message ?: stringResource(
            if (current == Refresh165Module.State.Unavailable) R.string.refresh165_module_unavailable
            else R.string.refresh165_module_summary
        ),
        checked = current == Refresh165Module.State.Enabled,
        onCheckedChange = { on ->
            when {
                !on -> run { Refresh165Module.setEnabled(false) }
                current == Refresh165Module.State.Disabled -> run { Refresh165Module.setEnabled(true) }
                Refresh165Module.storedZip(context).isFile -> install()
                else -> picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            }
        },
        enabled = !busy && current != null && current != Refresh165Module.State.Unavailable,
        hasDividerAbove = hasDividerAbove,
        hasDividerBelow = hasDividerBelow || needsReboot,
    )
    // 모듈 변경은 재부팅해야 적용된다. 바뀐 뒤에만 바로 재부팅할 수 있는 줄을 보여 준다.
    if (needsReboot) {
        SettingsDivider()
        SettingsCardRow(
            title = stringResource(R.string.feature_restart_device_action),
            summary = rebootMessage,
            onClick = { scope.launch { restartScopePackages(emptyList(), rebootSystem = true) } },
            showArrow = true,
            hasDividerAbove = true,
            hasDividerBelow = hasDividerBelow,
        )
    }
}

package com.mi.onextbox.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mi.onextbox.R
import com.mi.onextbox.lsp.LspConfig
import com.mi.onextbox.lsp.LspConfig.KeyguardFeature
import com.mi.onextbox.ui.settings.SettingsSection
import com.mi.onextbox.ui.settings.SettingsToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun CaptureFeaturesPage(feature: KeyguardFeature) {
    require(feature == KeyguardFeature.AodScreenshot || feature == KeyguardFeature.ScreenOffRecording)
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val writeLock = remember { Mutex() }
    var enabled by remember(context, feature) {
        mutableStateOf(LspConfig.isKeyguardFeatureEnabled(context, feature))
    }
    DisposableEffect(context, owner, feature) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabled = LspConfig.isKeyguardFeatureEnabled(context, feature)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val screenshot = feature == KeyguardFeature.AodScreenshot
    val oxygen15Recorder = !screenshot && com.mi.onextbox.ui.common.rememberSystemAdaptationVersion() == com.mi.onextbox.lsp.SystemAdaptationVersion.OxygenOs15
    if (screenshot) {
        SettingsSection(title = stringResource(R.string.capture_group_screenshot_options))
    }
    FeatureAnimatedGroup {
        row("floating-windows", visible = screenshot) { above, below ->
            HideScreenshotFloatingSettingsRow(above, below)
        }
        row(feature) { above, below ->
            SettingsToggleRow(
                title = stringResource(if (screenshot) R.string.keyguard_aod_screenshot_title else R.string.keyguard_screen_off_recording_title),
                summary = stringResource(when {
                    screenshot -> R.string.keyguard_aod_screenshot_summary
                    oxygen15Recorder -> R.string.oxygen15_recording_summary
                    else -> R.string.keyguard_screen_off_recording_summary
                }),
                checked = enabled,
                onCheckedChange = { checked ->
                    enabled = checked
                    scope.launch {
                        writeLock.withLock {
                            withContext(Dispatchers.IO) {
                                LspConfig.setKeyguardFeatureEnabled(context, feature, checked)
                            }
                        }
                    }
                },
                hasDividerAbove = above,
                hasDividerBelow = below,
            )
        }
    }
}

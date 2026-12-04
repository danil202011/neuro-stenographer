package io.github.danil202011.stenographer.feature.home.presentation.record

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import dev.zacsweers.metrox.viewmodel.metroViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import io.github.danil202011.stenographer.common.uikit.components.audio.StenoLevelMeter
import io.github.danil202011.stenographer.common.uikit.components.audio.StenoRecordButton
import io.github.danil202011.stenographer.common.uikit.components.audio.StenoWaveform
import io.github.danil202011.stenographer.common.uikit.components.audio.StenoWaveformStyle
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoBadge
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoBadgeTone
import io.github.danil202011.stenographer.common.uikit.components.bar.StenoTopBar
import io.github.danil202011.stenographer.common.uikit.components.button.StenoButton
import io.github.danil202011.stenographer.common.uikit.components.button.StenoButtonVariant
import io.github.danil202011.stenographer.common.uikit.components.overlay.rememberStenoToastHostState
import io.github.danil202011.stenographer.common.uikit.components.scaffold.StenoScaffold
import io.github.danil202011.stenographer.common.uikit.components.text.StenoText
import io.github.danil202011.stenographer.common.uikit.foundation.icon.StenoIcons
import io.github.danil202011.stenographer.common.uikit.foundation.theme.StenoTheme

/**
 * Запись с микрофона и предварительная расшифровка во время разговора.
 * Файл — WAV 16 кГц моно в `filesDir/recordings`, остаётся на устройстве.
 */
@Composable
fun RecordScreen(
    onBack: () -> Unit,
    onRecorded: (audioUri: String) -> Unit,
    viewModel: RecordingViewModel = metroViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toasts = rememberStenoToastHostState()
    val recording by viewModel.state.collectAsStateWithLifecycle()
    val state = recording.phase
    val currentOnRecorded by rememberUpdatedState(onRecorded)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RecordingEvent.Saved -> currentOnRecorded(event.uri)
                is RecordingEvent.Error -> toasts.show(event.message, icon = StenoIcons.Warning)
            }
        }
    }
    val view = LocalView.current
    if (state != RecordingPhase.Idle) {
        DisposableEffect(view) {
            val wasKeptOn = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = wasKeptOn }
        }
    }

    fun handleBack() {
        when (state) {
            RecordingPhase.Idle -> onBack()
            RecordingPhase.Starting -> Unit
            else -> viewModel.finish()
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            scope.launch { toasts.show("Без уведомлений кнопку остановки не будет видно на экране блокировки", icon = StenoIcons.Warning) }
        }
        viewModel.start()
    }

    fun startWithNotificationAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.start()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startWithNotificationAccess()
        } else {
            scope.launch { toasts.show("Без доступа к микрофону записать не получится", icon = StenoIcons.Mic) }
        }
    }

    fun onMainButton() {
        when (state) {
            RecordingPhase.Idle -> {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted) startWithNotificationAccess() else permission.launch(Manifest.permission.RECORD_AUDIO)
            }
            RecordingPhase.Recording, RecordingPhase.Paused -> viewModel.finish()
            RecordingPhase.Starting, RecordingPhase.Finishing -> Unit
        }
    }

    BackHandler(onBack = ::handleBack)

    val spacing = StenoTheme.spacing
    StenoScaffold(
        topBar = {
            StenoTopBar(
                title = "Запись разговора",
                onBack = ::handleBack,
            )
        },
        toastHostState = toasts,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = spacing.screen),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.s6, Alignment.CenterVertically),
        ) {
            when (state) {
                RecordingPhase.Starting -> StenoBadge("Включаем микрофон")
                RecordingPhase.Idle -> StenoBadge("Готово к записи", icon = StenoIcons.Shield)
                RecordingPhase.Recording -> StenoBadge("Идёт запись", tone = StenoBadgeTone.Rec, pulsingDot = true)
                RecordingPhase.Paused -> StenoBadge("Пауза", tone = StenoBadgeTone.Warning)
                RecordingPhase.Finishing -> StenoBadge("Сохраняем запись")
            }
            StenoText(formatClock(recording.writtenMs), style = StenoTheme.typography.timer, textAlign = TextAlign.Center)
            StenoWaveform(levels = recording.levels, style = StenoWaveformStyle.Recording)
            StenoLevelMeter(level = if (state == RecordingPhase.Recording) recording.level else 0f)
            if (state != RecordingPhase.Idle) {
                val status = when (recording.captionsStatus) {
                    CaptionsStatus.Loading -> "Загружаем распознавание…"
                    CaptionsStatus.Ready -> "Ожидаем речь…"
                    CaptionsStatus.Unavailable -> "Субтитры недоступны. Аудио продолжает записываться."
                }
                val text = (recording.captions + recording.partialCaption).filter(String::isNotBlank).joinToString("\n")
                val scroll = rememberScrollState()
                LaunchedEffect(text, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 144.dp).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    StenoText("Черновые субтитры", style = StenoTheme.typography.bodySmall)
                    StenoText(text.ifBlank { status }, style = StenoTheme.typography.bodySmall)
                    if (text.isNotBlank() && recording.captionsStatus == CaptionsStatus.Unavailable) {
                        StenoText(status, style = StenoTheme.typography.bodySmall)
                    }
                }
            }
            StenoRecordButton(recording = state != RecordingPhase.Idle, level = recording.level, onClick = ::onMainButton)
            if (state != RecordingPhase.Finishing) {
                StenoText(
                    if (state == RecordingPhase.Idle) "Нажмите, чтобы начать. Звук пишется только на устройство."
                    else "После остановки приложение уточнит текст и разделит реплики по говорящим.",
                    style = StenoTheme.typography.bodySmall,
                    color = StenoTheme.colors.text2,
                    textAlign = TextAlign.Center,
                )
            }
            if (state == RecordingPhase.Recording || state == RecordingPhase.Paused) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.s3)) {
                    StenoButton(
                        if (state == RecordingPhase.Paused) "Продолжить" else "Пауза",
                        onClick = viewModel::togglePause,
                        modifier = Modifier.weight(1f),
                        variant = StenoButtonVariant.Secondary,
                        icon = if (state == RecordingPhase.Paused) StenoIcons.Record else StenoIcons.Pause,
                    )
                    StenoButton(
                        "Готово",
                        onClick = viewModel::finish,
                        modifier = Modifier.weight(1f),
                        icon = StenoIcons.Check,
                    )
                }
            }
        }
    }
}

private fun formatClock(ms: Long): String {
    val s = ms / MS_IN_SECOND
    return "%02d:%02d".format(s / SECONDS_IN_MINUTE, s % SECONDS_IN_MINUTE)
}

private const val MS_IN_SECOND = 1000L
private const val SECONDS_IN_MINUTE = 60

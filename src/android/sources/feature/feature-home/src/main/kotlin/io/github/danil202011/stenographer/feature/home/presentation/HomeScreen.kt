package io.github.danil202011.stenographer.feature.home.presentation

import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoBadge
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoBadgeTone
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoStatusDot
import io.github.danil202011.stenographer.common.uikit.components.bar.StenoTopBar
import io.github.danil202011.stenographer.common.uikit.components.button.StenoIconButton
import io.github.danil202011.stenographer.common.uikit.components.button.StenoIconButtonVariant
import io.github.danil202011.stenographer.common.uikit.components.overlay.StenoDialog
import io.github.danil202011.stenographer.common.uikit.components.overlay.StenoToastHostState
import io.github.danil202011.stenographer.common.uikit.components.overlay.rememberStenoToastHostState
import io.github.danil202011.stenographer.common.uikit.components.scaffold.StenoScaffold
import io.github.danil202011.stenographer.common.uikit.components.state.StenoStatePanel
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoActionCard
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoActionCardStyle
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoCard
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoDivider
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoListRow
import io.github.danil202011.stenographer.common.uikit.components.text.StenoText
import io.github.danil202011.stenographer.common.uikit.foundation.icon.StenoIcons
import io.github.danil202011.stenographer.common.uikit.foundation.icon.StenoIllustrations
import io.github.danil202011.stenographer.common.uikit.foundation.theme.StenoTheme
import io.github.danil202011.stenographer.common.uikit.foundation.theme.StenoThemedSurface
import io.github.danil202011.stenographer.common.uikit.udf.CollectEffects
import io.github.danil202011.stenographer.core.domain.engine.EngineInfo
import io.github.danil202011.stenographer.core.domain.engine.EngineKind
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.feature.home.presentation.record.RecordingFiles
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(
    onOpenTranscript: (AudioRef) -> Unit,
    onOpenSettings: () -> Unit,
    onRecord: () -> Unit = {},
    viewModel: HomeViewModel = metroViewModel(),
    initialImportUri: String? = null,
    onInitialImportHandled: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val recordingFiles = remember(context) { RecordingFiles(context.filesDir) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recordings by produceState(emptyList<File>(), lifecycle, recordingFiles) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.onAction(HomeAction.RefreshImports)
            value = withContext(Dispatchers.IO) { recordingFiles.completed() }
        }
    }

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.onAction(HomeAction.AudioPicked(uri?.toString()))
    }

    LaunchedEffect(initialImportUri) {
        if (initialImportUri != null) {
            viewModel.onAction(HomeAction.AudioPicked(initialImportUri))
            onInitialImportHandled()
        }
    }

    val toasts = rememberStenoToastHostState()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is HomeEffect.OpenTranscript -> onOpenTranscript(effect.audio)
            is HomeEffect.ShowMessage -> toasts.show(effect.message, icon = StenoIcons.Warning)
        }
    }

    val today = remember { LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))) }

    HomeContent(
        state = state,
        today = today,
        toasts = toasts,
        onPickAudio = { if (!state.importing) pickAudio.launch(arrayOf("audio/*")) },
        onRecord = onRecord,
        onOpenSettings = onOpenSettings,
        recordings = recordings,
        onOpenSavedAudio = onOpenTranscript,
        onDeleteAudio = { viewModel.onAction(HomeAction.DeleteAudio(it)) },
    )
}

/** Содержимое главного экрана: запись, импорт, сохранённое аудио и готовность моделей. */
@Composable
private fun HomeContent(
    state: HomeState,
    today: String,
    toasts: StenoToastHostState,
    onPickAudio: () -> Unit,
    onRecord: () -> Unit,
    onOpenSettings: () -> Unit,
    recordings: List<File> = emptyList(),
    onOpenSavedAudio: (AudioRef) -> Unit = {},
    onDeleteAudio: (AudioRef) -> Unit = {},
) {
    val spacing = StenoTheme.spacing
    var requestedDeletion by remember { mutableStateOf<AudioRef?>(null) }
    val microphoneAudio = remember(recordings, state.deletedAudio) {
        recordings.map { it.nameWithoutExtension to AudioRef(Uri.fromFile(it).toString()) }
            .filterNot { it.second in state.deletedAudio }
    }
    val importedAudio = remember(state.importedAudio, state.deletedAudio) {
        state.importedAudio.filterNot { it.audio in state.deletedAudio }.map { it.displayName to it.audio }
    }
    StenoScaffold(
        topBar = {
            StenoTopBar(title = "Главная", eyebrow = today) {
                StenoIconButton(
                    icon = StenoIcons.Settings,
                    contentDescription = "Настройки",
                    onClick = onOpenSettings,
                    variant = StenoIconButtonVariant.Ghost,
                )
            }
        },
        toastHostState = toasts,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = spacing.screen, vertical = spacing.s4),
            verticalArrangement = Arrangement.spacedBy(spacing.s3),
        ) {
            item(key = "privacy") { PrivacyBadges(state.engines) }
            item(key = "record") {
                StenoActionCard(
                    title = "Записать разговор",
                    subtitle = "Субтитры во время записи",
                    icon = StenoIcons.Record,
                    onClick = onRecord,
                    modifier = Modifier.padding(top = spacing.s2),
                )
            }
            item(key = "import") {
                StenoActionCard(
                    title = "Импортировать файл",
                    subtitle = if (state.importing) "Сохраняем аудиофайл…" else "MP3, M4A, WAV, OGG, FLAC",
                    icon = StenoIcons.Import,
                    onClick = onPickAudio,
                    style = StenoActionCardStyle.Secondary,
                )
            }
            item(key = "engines") { EnginesCard(state.engines, modifier = Modifier.padding(top = spacing.s2)) }
            if (microphoneAudio.isEmpty() && importedAudio.isEmpty()) {
                item(key = "empty") {
                    StenoStatePanel(
                        title = "Записей пока нет",
                        message = "Записанное и импортированное аудио появится здесь.",
                        illustration = StenoIllustrations.EmptyHistory,
                        modifier = Modifier.padding(top = spacing.s2),
                    )
                }
            } else {
                val busy = state.activeAudio + listOfNotNull(state.deletingAudio)
                savedAudio("Записи с микрофона", microphoneAudio, busy, onOpenSavedAudio) { requestedDeletion = it }
                savedAudio("Импортированные записи", importedAudio, busy, onOpenSavedAudio) { requestedDeletion = it }
            }
        }
    }
    StenoDialog(
        visible = requestedDeletion != null,
        onDismissRequest = { requestedDeletion = null },
        title = "Удалить запись?",
        message = "Аудио, стенограмма и протокол будут удалены с этого устройства.",
        confirmText = "Удалить",
        onConfirm = {
            requestedDeletion?.let(onDeleteAudio)
            requestedDeletion = null
        },
        dismissText = "Отмена",
        destructive = true,
    )
}

private fun LazyListScope.savedAudio(
    title: String,
    recordings: List<Pair<String, AudioRef>>,
    activeAudio: Set<AudioRef>,
    onOpen: (AudioRef) -> Unit,
    onDelete: (AudioRef) -> Unit,
) {
    if (recordings.isEmpty()) return
    item(key = title) { StenoText(title, style = StenoTheme.typography.subtitle) }
    items(recordings, key = { it.second.value }) { (name, audio) ->
        StenoCard(modifier = Modifier.fillMaxWidth()) {
            StenoListRow(
                title = name,
                subtitle = if (audio in activeAudio) "Расшифровка в очереди" else null,
                onClick = { onOpen(audio) },
                trailing = {
                    if (audio !in activeAudio) {
                        StenoIconButton(
                            icon = StenoIcons.Delete,
                            contentDescription = "Удалить запись «$name»",
                            onClick = { onDelete(audio) },
                            variant = StenoIconButtonVariant.Ghost,
                        )
                    }
                },
            )
        }
    }
}

/** Плашки приватности и готовности моделей. */
@Composable
private fun PrivacyBadges(engines: List<EngineInfo>) {
    val ready = engines.isNotEmpty() && engines.all { it.isReady }
    Column(verticalArrangement = Arrangement.spacedBy(StenoTheme.spacing.s2)) {
        StenoBadge("На устройстве, без интернета", tone = StenoBadgeTone.Primary, icon = StenoIcons.Shield)
        StenoBadge(
            text = if (ready) "Модели готовы" else "Часть моделей не подключена",
            tone = if (ready) StenoBadgeTone.Success else StenoBadgeTone.Warning,
            icon = if (ready) StenoIcons.Check else StenoIcons.Warning,
        )
    }
}

@Composable
private fun EnginesCard(engines: List<EngineInfo>, modifier: Modifier = Modifier) {
    StenoCard(modifier = modifier.fillMaxWidth()) {
        StenoText("Модели на устройстве", style = StenoTheme.typography.subtitle)
        engines.forEachIndexed { index, engine ->
            if (index > 0) StenoDivider()
            StenoListRow(
                title = "${engine.kind.title()}: ${engine.modelName}",
                subtitle = "${engine.runtime} · ${if (engine.isReady) "готова" else "не подключена"}",
                leading = {
                    StenoStatusDot(color = if (engine.isReady) StenoTheme.colors.success else StenoTheme.colors.warning)
                },
            )
        }
    }
}

private fun EngineKind.title(): String = when (this) {
    EngineKind.Diarization -> "Диаризация"
    EngineKind.SpeechRecognition -> "Распознавание"
    EngineKind.LiveSpeechRecognition -> "Живые субтитры"
    EngineKind.Llm -> "LLM"
}

private val previewState = HomeState(
    engines = listOf(
        EngineInfo(EngineKind.Diarization, "Nemotron-3-Diarization q8_0", "NeMo-Speech.cpp (ggml)", isReady = true),
        EngineInfo(EngineKind.SpeechRecognition, "GigaAM-v3 e2e_rnnt", "sherpa-onnx", isReady = true),
        EngineInfo(EngineKind.Llm, "LFM3-1.7B Q4_K_M", "llama.cpp", isReady = false),
    ),
)

private fun previewNoop() = Unit

@Composable
private fun HomePreview(dark: Boolean) {
    StenoThemedSurface(darkTheme = dark) {
        HomeContent(
            state = previewState,
            today = "8 ноября",
            toasts = rememberStenoToastHostState(),
            onPickAudio = ::previewNoop,
            onRecord = ::previewNoop,
            onOpenSettings = ::previewNoop,
        )
    }
}

@Preview(name = "Светлая", showBackground = true, heightDp = 800)
@Composable
private fun HomeLightPreview() = HomePreview(dark = false)

@Preview(
    name = "Тёмная",
    showBackground = true,
    heightDp = 800,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun HomeDarkPreview() = HomePreview(dark = true)

@Preview(name = "360 dp", showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun HomeNarrowPreview() = HomePreview(dark = false)

package io.github.danil202011.stenographer.feature.transcript.presentation

import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.common.uikit.udf.UdfViewModel
import io.github.danil202011.stenographer.core.domain.engine.ProtocolGenerator
import io.github.danil202011.stenographer.core.domain.processing.correctSpeaker
import io.github.danil202011.stenographer.core.domain.repository.ArchivedMeetingProtocol
import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.repository.TranscriptFormat
import io.github.danil202011.stenographer.core.domain.repository.TranscriptionArchive
import io.github.danil202011.stenographer.core.domain.usecase.ExportTranscriptUseCase
import io.github.danil202011.stenographer.core.domain.usecase.MeetingTranscriptionQueue
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionJobPhase
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionJobState
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionEvent
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.DocumentRef
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.estimateRemainingMs
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.exportFileName
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.findMatches
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.formatProtocol
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.protocolDate
import io.github.danil202011.stenographer.feature.transcript.presentation.logic.speakerNumbers
import java.io.IOException

/**
 * Обработка одной записи и показ результата.
 *
 * Экран подписывается на задачу расшифровки на уровне процесса.
 */
@AssistedInject
class TranscriptViewModel(
    @Assisted private val audio: AudioRef,
    private val transcriptionQueue: MeetingTranscriptionQueue,
    private val exportTranscript: ExportTranscriptUseCase,
    private val protocolGenerator: ProtocolGenerator,
    private val archive: TranscriptionArchive,
) : UdfViewModel<TranscriptState, TranscriptAction, TranscriptEffect>(TranscriptState()) {

    private var processing: Job? = null
    private var protocolJob: Job? = null
    private var readyProtocol: ProtocolUi.Ready? = null
    @Volatile private var protocolProgress = 0f

    init {
        startProcessing()
    }

    override fun onAction(action: TranscriptAction) {
        when (action) {
            TranscriptAction.ProtocolOpened,
            TranscriptAction.ProtocolRetry,
            TranscriptAction.ProtocolClosed,
            TranscriptAction.ProtocolCopy,
            TranscriptAction.ProtocolShare,
            -> onProtocolAction(action)
            is TranscriptAction.SpeakerRenameOpened,
            is TranscriptAction.SpeakerRenamed,
            TranscriptAction.SpeakerRenameDismissed,
            is TranscriptAction.SpeakerCorrectionOpened,
            is TranscriptAction.SpeakerCorrectionApplied,
            TranscriptAction.SpeakerCorrectionDismissed,
            -> onSpeakerAction(action)
            TranscriptAction.Retry -> startProcessing()
            TranscriptAction.Cancel -> cancelProcessing()
            is TranscriptAction.LayoutSelected -> updateState { copy(layout = action.layout) }
            TranscriptAction.SearchOpened -> updateState { copy(search = search.copy(open = true)) }
            TranscriptAction.SearchClosed -> updateState { copy(search = SearchState()) }
            is TranscriptAction.QueryChanged -> changeQuery(action.query)
            TranscriptAction.NextMatch -> moveMatch(+1)
            TranscriptAction.PreviousMatch -> moveMatch(-1)
            is TranscriptAction.SheetOpened -> updateState { copy(sheet = action.sheet) }
            TranscriptAction.SheetDismissed -> updateState { copy(sheet = null) }
            is TranscriptAction.ExportFormatSelected -> updateState { copy(exportFormat = action.format) }
            TranscriptAction.ExportConfirmed -> {
                updateState { copy(sheet = null) }
                requestExport(currentState.exportFormat)
            }
            is TranscriptAction.ExportDestinationChosen -> export(action.destination, action.format)
        }
    }

    private fun onSpeakerAction(action: TranscriptAction) {
        when (action) {
            is TranscriptAction.SpeakerRenameOpened ->
                updateState { copy(renamingSpeaker = action.speakerIndex, sheet = null) }
            is TranscriptAction.SpeakerRenamed -> renameSpeaker(action.speakerIndex, action.name.trim())
            TranscriptAction.SpeakerRenameDismissed -> updateState { copy(renamingSpeaker = null) }
            is TranscriptAction.SpeakerCorrectionOpened ->
                updateState { copy(correctingUtterance = action.utteranceIndex) }
            is TranscriptAction.SpeakerCorrectionApplied -> correctUtteranceSpeaker(action.speaker)
            TranscriptAction.SpeakerCorrectionDismissed -> updateState { copy(correctingUtterance = null) }
            else -> Unit
        }
    }

    private fun correctUtteranceSpeaker(speaker: SpeakerId?) {
        val state = currentState
        val done = state.phase as? TranscriptPhase.Done ?: return
        val index = state.correctingUtterance ?: return
        val archived = ArchivedTranscription(
            AudioMetadata(state.fileName, state.audioDurationMs),
            TranscriptionEvent.Completed(done.transcript, done.timings, done.warnings),
            state.speakerNames,
            state.highestSpeakerOrdinal,
        )
        val corrected = archived.correctSpeaker(index, speaker) ?: return
        updateState { copy(correctingUtterance = null) }
        if (corrected === archived) return

        protocolJob?.cancel()
        readyProtocol = null
        updateState {
            copy(
                phase = done.copy(transcript = corrected.result.transcript),
                speakerNames = corrected.speakerNames,
                highestSpeakerOrdinal = corrected.highestSpeakerOrdinal,
            )
        }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { archive.save(audio, corrected) }
            } catch (e: IOException) {
                sendEffect(TranscriptEffect.ShowMessage("Не удалось сохранить правку: ${e.userMessage()}"))
            }
        }
    }

    private fun renameSpeaker(index: Int, name: String) {
        updateState {
            val names = if (name.isEmpty()) speakerNames - index else speakerNames + (index to name)
            copy(speakerNames = names, renamingSpeaker = null)
        }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { archive.renameSpeaker(audio, index, name) }
            } catch (e: IOException) {
                sendEffect(TranscriptEffect.ShowMessage("Не удалось сохранить имя: ${e.userMessage()}"))
            }
        }
    }

    private fun onProtocolAction(action: TranscriptAction) {
        when (action) {
            TranscriptAction.ProtocolOpened -> openProtocol()
            TranscriptAction.ProtocolRetry -> {
                readyProtocol = null
                openProtocol()
            }
            TranscriptAction.ProtocolClosed -> closeProtocol()
            TranscriptAction.ProtocolCopy -> protocolText()?.let { sendEffect(TranscriptEffect.CopyText(it)) }
            TranscriptAction.ProtocolShare -> protocolText()?.let {
                sendEffect(TranscriptEffect.ShareText("Протокол встречи", it))
            }
            else -> Unit
        }
    }

    private fun openProtocol() {
        val done = currentState.phase as? TranscriptPhase.Done ?: return
        readyProtocol?.let {
            updateState { copy(protocol = it, sheet = null) }
            return
        }
        if (protocolJob?.isActive == true) {
            updateState { copy(protocol = ProtocolUi.Generating(protocolProgress), sheet = null) }
            return
        }
        protocolProgress = 0f
        updateState { copy(protocol = ProtocolUi.Generating(0f), sheet = null) }
        protocolJob = viewModelScope.launch {
            val result = try {
                val generated = protocolGenerator.generate(done.transcript) { p ->
                    protocolProgress = p
                    updateState {
                        if (protocol is ProtocolUi.Generating) copy(protocol = ProtocolUi.Generating(p)) else this
                    }
                }
                val saved = ArchivedMeetingProtocol(generated, protocolDate())
                persistProtocol(done, saved)
                currentCoroutineContext().ensureActive()
                ProtocolUi.Ready(saved.protocol, saved.createdAt, speakerNumbers(done)).also { readyProtocol = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ProtocolUi.Failed(e.userMessage())
            }
            updateState { if (protocol != null) copy(protocol = result) else this }
        }
    }

    private suspend fun persistProtocol(done: TranscriptPhase.Done, protocol: ArchivedMeetingProtocol) {
        try {
            withContext(NonCancellable) { archive.saveProtocol(audio, done.transcript, protocol) }
        } catch (e: IOException) {
            sendEffect(TranscriptEffect.ShowMessage("Не удалось сохранить протокол: ${e.userMessage()}"))
        }
    }

    /** Генерация продолжается в фоне: при повторном открытии покажем готовый протокол. */
    private fun closeProtocol() {
        updateState { copy(protocol = null) }
    }

    private fun protocolText(): String? =
        (currentState.protocol as? ProtocolUi.Ready)?.let {
            formatProtocol(it.protocol, currentState.fileName, currentState.speakerNames, it.speakerNumbers)
        }

    private fun cancelProcessing() {
        transcriptionQueue.cancel(audio)
        updateState { copy(phase = TranscriptPhase.Failed("Расшифровка отменена")) }
    }

    private fun changeQuery(query: String) {
        val done = currentState.phase as? TranscriptPhase.Done
        val matches = done?.let { findMatches(it.transcript.utterances, query) }.orEmpty()
        updateState { copy(search = search.copy(query = query, matches = matches, current = 0)) }
    }

    private fun moveMatch(step: Int) {
        val count = currentState.search.matches.size
        if (count == 0) return
        updateState { copy(search = search.copy(current = (search.current + step).mod(count))) }
    }

    private fun startProcessing() {
        processing?.cancel()
        updateState { copy(phase = TranscriptPhase.Preparing, search = SearchState(), sheet = null) }
        processing = viewModelScope.launch {
            transcriptionQueue.observe(audio).collect { renderJob(it) }
        }
    }

    private fun renderJob(job: TranscriptionJobState) {
        val jobPhase = job.phase
        val nextPhase = when (jobPhase) {
            TranscriptionJobPhase.Waiting -> TranscriptPhase.Preparing
            is TranscriptionJobPhase.Running -> TranscriptPhase.Processing(
                jobPhase.stage,
                jobPhase.fraction,
                jobPhase.finishedStages,
                estimateRemainingMs(jobPhase.startedAt.elapsedNow().inWholeMilliseconds, jobPhase.fraction),
            )
            is TranscriptionJobPhase.Ready -> jobPhase.transcription.result.let {
                TranscriptPhase.Done(it.transcript, it.timings, it.warnings)
            }
            is TranscriptionJobPhase.Failed -> TranscriptPhase.Failed(jobPhase.message)
        }
        val saved = (jobPhase as? TranscriptionJobPhase.Ready)?.transcription
        if (nextPhase is TranscriptPhase.Done) {
            readyProtocol = saved?.meetingProtocol?.let {
                ProtocolUi.Ready(it.protocol, it.createdAt, speakerNumbers(nextPhase))
            }
        }
        updateState {
            copy(
                fileName = job.metadata?.displayName,
                audioDurationMs = job.metadata?.durationMs,
                phase = nextPhase,
                speakerNames = saved?.speakerNames ?: speakerNames,
                highestSpeakerOrdinal = saved?.highestSpeakerOrdinal ?: highestSpeakerOrdinal,
            )
        }
    }

    private fun requestExport(format: TranscriptFormat) {
        if (currentState.phase !is TranscriptPhase.Done) return
        sendEffect(TranscriptEffect.ChooseExportDestination(exportFileName(currentState.fileName, format), format))
    }

    private fun export(destination: String?, format: TranscriptFormat) {
        val done = currentState.phase as? TranscriptPhase.Done ?: return
        if (destination == null) return
        val names = currentState.speakerNames
        val speakers = done.transcript.speakers.mapIndexedNotNull { index, id -> names[index]?.let { id to it } }.toMap()
        viewModelScope.launch {
            val message = try {
                exportTranscript(done.transcript, format, DocumentRef(destination), speakers)
                "Сохранено в ${format.extension.uppercase()}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Не удалось сохранить: ${e.userMessage()}"
            }
            sendEffect(TranscriptEffect.ShowMessage(message))
        }
    }

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    fun interface Factory : ManualViewModelAssistedFactory {
        fun create(@Assisted audio: AudioRef): TranscriptViewModel
    }
}

private fun Throwable.userMessage(): String = message ?: this::class.simpleName ?: "Неизвестная ошибка"

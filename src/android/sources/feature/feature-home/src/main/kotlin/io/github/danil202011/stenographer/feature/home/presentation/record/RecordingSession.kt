package io.github.danil202011.stenographer.feature.home.presentation.record

import android.content.Context
import android.net.Uri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.danil202011.stenographer.core.domain.engine.LiveSpeechRecognizer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RecordingPhase { Idle, Starting, Recording, Paused, Finishing }
internal enum class CaptionsStatus { Loading, Ready, Unavailable }

internal data class RecordingState(
    val phase: RecordingPhase = RecordingPhase.Idle,
    val level: Float = 0f,
    val writtenMs: Long = 0,
    val levels: List<Float> = emptyList(),
    val captions: List<String> = emptyList(),
    val partialCaption: String = "",
    val captionsStatus: CaptionsStatus = CaptionsStatus.Loading,
)

internal sealed interface RecordingEvent {
    data class Saved(val uri: String) : RecordingEvent
    data class Error(val message: String) : RecordingEvent
}

@Inject
@SingleIn(AppScope::class)
class RecordingSession(
    context: Context,
    private val recognizer: LiveSpeechRecognizer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recordingFiles = RecordingFiles(context.filesDir)
    private var recorder: WavRecorder? = null
    private val currentState = MutableStateFlow(RecordingState())
    private val eventQueue = Channel<RecordingEvent>(Channel.BUFFERED)
    internal val state = currentState.asStateFlow()
    internal val events = eventQueue.receiveAsFlow()

    internal fun requestStart(): Boolean {
        if (currentState.value.phase != RecordingPhase.Idle) return false
        currentState.value = RecordingState(phase = RecordingPhase.Starting)
        return true
    }

    internal fun startFailed() {
        currentState.value = RecordingState()
        eventQueue.trySend(RecordingEvent.Error("Не удалось запустить запись с микрофона"))
    }

    internal fun begin(): Job? {
        if (currentState.value.phase != RecordingPhase.Starting) return null
        currentState.value = RecordingState(phase = RecordingPhase.Recording)
        return scope.launch {
            var draft: File? = null
            var discard = false
            try {
                val file = withContext(Dispatchers.IO) { recordingFiles.createDraft().also { draft = it } }
                val wav = WavRecorder(file).also { recorder = it }
                val phase = currentState.value.phase
                wav.paused = phase == RecordingPhase.Paused
                wav.stopRequested = phase == RecordingPhase.Finishing
                val live = LiveTranscription()
                val recognitionJob = launch {
                    try {
                        recognizer.recognize(
                            live.audio,
                            onReady = { currentState.update { it.copy(captionsStatus = CaptionsStatus.Ready) } },
                            onText = { text, completed ->
                                currentState.update {
                                    if (completed) {
                                        it.copy(captions = (it.captions + text).takeLast(CAPTION_SEGMENTS), partialCaption = "")
                                    } else {
                                        it.copy(partialCaption = text)
                                    }
                                }
                            },
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentState.update { it.copy(captionsStatus = CaptionsStatus.Unavailable) }
                    }
                }
                val duration = try {
                    wav.record(live::offer) { level, writtenMs ->
                        currentState.update {
                            it.copy(level = level, writtenMs = writtenMs, levels = (it.levels + level).takeLast(WAVE_BARS))
                        }
                    }
                } finally {
                    recognitionJob.cancelAndJoin()
                }
                if (duration < RecordingWave.MIN_DURATION_MS) {
                    discard = true
                    eventQueue.send(RecordingEvent.Error("Запись слишком короткая"))
                } else {
                    val finished = withContext(Dispatchers.IO) { recordingFiles.publish(file) }
                    eventQueue.send(RecordingEvent.Saved(Uri.fromFile(finished).toString()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                eventQueue.send(RecordingEvent.Error("Не удалось завершить запись. Проверьте микрофон и свободное место."))
            } finally {
                draft?.let { withContext(NonCancellable + Dispatchers.IO) { recordingFiles.releaseDraft(it, discard) } }
                recorder = null
            }
        }
    }

    internal fun stopped() {
        currentState.value = RecordingState()
    }

    internal fun togglePause() {
        val next = when (currentState.value.phase) {
            RecordingPhase.Recording -> RecordingPhase.Paused
            RecordingPhase.Paused -> RecordingPhase.Recording
            else -> return
        }
        recorder?.paused = next == RecordingPhase.Paused
        currentState.update { it.copy(phase = next) }
    }

    internal fun finish() {
        val phase = currentState.value.phase
        if (phase != RecordingPhase.Recording && phase != RecordingPhase.Paused) return
        currentState.update { it.copy(phase = RecordingPhase.Finishing) }
        recorder?.stopRequested = true
    }

    private companion object {
        const val CAPTION_SEGMENTS = 8
        const val WAVE_BARS = 48
    }
}

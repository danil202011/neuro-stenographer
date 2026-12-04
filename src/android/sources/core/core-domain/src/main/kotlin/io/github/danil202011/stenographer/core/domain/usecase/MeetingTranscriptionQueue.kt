package io.github.danil202011.stenographer.core.domain.usecase

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.repository.PendingTranscriptions
import io.github.danil202011.stenographer.core.domain.repository.TranscriptionArchive
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import java.io.IOException
import java.util.UUID
import kotlin.time.TimeMark
import kotlin.time.TimeSource

data class TranscriptionJobState(
    val metadata: AudioMetadata? = null,
    val phase: TranscriptionJobPhase = TranscriptionJobPhase.Waiting,
)

sealed interface TranscriptionJobPhase {
    data object Waiting : TranscriptionJobPhase

    data class Running(
        val stage: ProcessingStage,
        val fraction: Float?,
        val startedAt: TimeMark,
        val finishedStages: Map<ProcessingStage, Long>,
    ) : TranscriptionJobPhase

    data class Ready(val transcription: ArchivedTranscription) : TranscriptionJobPhase
    data class Failed(val message: String) : TranscriptionJobPhase
}

/** Одна задача на запись и один активный конвейер на процесс приложения. */
@Inject
@SingleIn(AppScope::class)
class MeetingTranscriptionQueue(
    private val transcribeAudio: TranscribeAudioUseCase,
    private val archive: TranscriptionArchive,
    private val pending: PendingTranscriptions,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = Mutex()
    private val lock = Any()
    private val active = mutableMapOf<AudioRef, Entry>()
    private val mutableActiveAudio = MutableStateFlow<Set<AudioRef>>(emptySet())
    val activeAudio: StateFlow<Set<AudioRef>> = mutableActiveAudio.asStateFlow()

    @OptIn(DelicateCoroutinesApi::class)
    fun observe(audio: AudioRef): StateFlow<TranscriptionJobState> = synchronized(lock) {
        val existing = active[audio]
        if (existing != null && existing.state.value.phase !is TranscriptionJobPhase.Failed) {
            return@synchronized existing.state.asStateFlow()
        }

        val state = MutableStateFlow(TranscriptionJobState())
        val attempt = UUID.randomUUID().toString()
        // Даже при мгновенной отмене восстановленная попытка должна удалить свою отметку из журнала.
        val job = scope.launch(start = CoroutineStart.ATOMIC) {
            existing?.job?.join()
            process(audio, attempt, state)
        }
        val entry = Entry(state, job)
        active[audio] = entry
        mutableActiveAudio.value = active.keys.toSet()
        job.invokeOnCompletion {
            synchronized(lock) {
                if (active[audio] === entry) {
                    active.remove(audio)
                    mutableActiveAudio.value = active.keys.toSet()
                }
            }
        }
        state.asStateFlow()
    }

    fun restorePending() {
        scope.launch {
            runCatching { pending.entries() }.getOrDefault(emptyList()).forEach { observe(it) }
        }
    }

    fun cancel(audio: AudioRef) {
        synchronized(lock) {
            val entry = active[audio] ?: return
            if (entry.state.value.phase is TranscriptionJobPhase.Ready) return
            entry.job.cancel()
            entry.state.update { it.cancelled() }
        }
    }

    private suspend fun process(audio: AudioRef, attempt: String, state: MutableStateFlow<TranscriptionJobState>) {
        try {
            val journalWarning = try {
                withContext(NonCancellable) { pending.record(audio, attempt) }
                null
            } catch (_: IOException) {
                "Не удалось записать задачу для восстановления после перезапуска."
            }
            currentCoroutineContext().ensureActive()
            val saved = archive.find(audio)
            if (saved != null) {
                state.value = TranscriptionJobState(saved.metadata, TranscriptionJobPhase.Ready(saved))
            } else {
                engine.withLock {
                    transcribeAudio(audio).collect { event ->
                        when (event) {
                            is TranscriptionEvent.Started -> state.update { it.copy(metadata = event.metadata) }
                            is TranscriptionEvent.Progress -> state.update { it.withProgress(event) }
                            is TranscriptionEvent.Completed -> complete(audio, event, state, journalWarning)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            state.update { it.cancelled() }
            throw e
        } catch (e: Exception) {
            state.update { it.copy(phase = TranscriptionJobPhase.Failed(e.message ?: "Не удалось расшифровать запись")) }
        } finally {
            withContext(NonCancellable) {
                runCatching { pending.remove(audio, attempt) }
            }
        }
    }

    private suspend fun complete(
        audio: AudioRef,
        event: TranscriptionEvent.Completed,
        state: MutableStateFlow<TranscriptionJobState>,
        journalWarning: String?,
    ) {
        val metadata = AudioMetadata(state.value.metadata?.displayName, event.timings.audioDurationMs)
        val warnings = event.warnings + listOfNotNull(journalWarning)
        var saved = ArchivedTranscription(metadata, event.copy(warnings = warnings))
        try {
            archive.save(audio, saved)
        } catch (e: IOException) {
            val warning = "Не удалось сохранить расшифровку: ${e.message.orEmpty()}"
            saved = saved.copy(result = event.copy(warnings = warnings + warning))
        }
        state.value = TranscriptionJobState(metadata, TranscriptionJobPhase.Ready(saved))
    }

    private fun TranscriptionJobState.withProgress(event: TranscriptionEvent.Progress): TranscriptionJobState {
        val previous = phase as? TranscriptionJobPhase.Running
        if (previous?.stage == event.stage) return copy(phase = previous.copy(fraction = event.fraction))
        val finished = previous?.let { it.finishedStages + (it.stage to it.startedAt.elapsedNow().inWholeMilliseconds) }
        return copy(
            phase = TranscriptionJobPhase.Running(event.stage, event.fraction, TimeSource.Monotonic.markNow(),
                finished.orEmpty()),
        )
    }

    private fun TranscriptionJobState.cancelled() = copy(phase = TranscriptionJobPhase.Failed("Расшифровка отменена"))

    private class Entry(val state: MutableStateFlow<TranscriptionJobState>, val job: Job)
}

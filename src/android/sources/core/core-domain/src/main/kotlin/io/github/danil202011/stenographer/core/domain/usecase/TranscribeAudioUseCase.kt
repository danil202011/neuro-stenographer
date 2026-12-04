package io.github.danil202011.stenographer.core.domain.usecase

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import io.github.danil202011.stenographer.core.domain.engine.Diarizer
import io.github.danil202011.stenographer.core.domain.engine.SpeechRecognizer
import io.github.danil202011.stenographer.core.domain.engine.TranscriptPostProcessor
import io.github.danil202011.stenographer.core.domain.processing.ChunkPlanner
import io.github.danil202011.stenographer.core.domain.processing.QuietChunkBoundary
import io.github.danil202011.stenographer.core.domain.processing.TranscriptAssembler
import io.github.danil202011.stenographer.core.domain.repository.AudioRepository
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.PcmSource
import io.github.danil202011.stenographer.core.model.Transcript
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.measureTimedValue

/**
 * Декодирует аудио, определяет говорящих, распознаёт речь и собирает стенограмму.
 *
 * Диаризация идёт первой: её сегменты нужны и для нарезки (паузы), и для назначения слов говорящим.
 * Каждый этап замеряется — из этих замеров считается коэффициент реального времени.
 */
@Inject
class TranscribeAudioUseCase(
    private val audioRepository: AudioRepository,
    private val diarizer: Diarizer,
    private val recognizer: SpeechRecognizer,
    private val postProcessor: TranscriptPostProcessor,
    private val chunkPlanner: ChunkPlanner,
    private val assembler: TranscriptAssembler,
) {
    operator fun invoke(audio: AudioRef): Flow<TranscriptionEvent> = channelFlow {
        val totalMark = TimeSource.Monotonic.markNow()
        send(TranscriptionEvent.Started(audioRepository.metadata(audio)))

        send(TranscriptionEvent.Progress(ProcessingStage.Decoding, fraction = null))
        val decodingStart = TimeSource.Monotonic.markNow()
        audioRepository.withPcm(audio) { pcm ->
            process(pcm, decodingStart.elapsedNow().inWholeMilliseconds, totalMark)
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun ProducerScope<TranscriptionEvent>.process(
        pcm: PcmSource,
        decodingMs: Long,
        totalMark: TimeMark,
    ) {
        if (!pcm.hasSignal) {
            send(
                TranscriptionEvent.Completed(
                    transcript = Transcript.Empty,
                    timings = ProcessingTimings(
                        audioDurationMs = pcm.durationMs,
                        decodingMs = decodingMs,
                        diarizationMs = 0,
                        recognitionMs = 0,
                        postProcessingMs = 0,
                        totalMs = totalMark.elapsedNow().inWholeMilliseconds,
                    ),
                    warnings = emptyList(),
                ),
            )
            return
        }

        send(TranscriptionEvent.Progress(ProcessingStage.Diarization, fraction = 0f))
        val diarized = measureTimedValue {
            diarizer.diarize(pcm) { fraction ->
                trySend(TranscriptionEvent.Progress(ProcessingStage.Diarization, fraction))
            }
        }

        val chunks = chunkPlanner.plan(diarized.value, pcm.durationMs, boundary = QuietChunkBoundary(pcm)::choose)
        send(TranscriptionEvent.Progress(ProcessingStage.Recognition, fraction = 0f))
        val recognized = measureTimedValue {
            // Модель ASR загружается один раз на все фрагменты и освобождается до LLM-этапа.
            recognizer.withModelLoaded {
                buildList {
                    chunks.forEachIndexed { index, chunk ->
                        addAll(recognizer.recognize(pcm.slice(chunk.startMs, chunk.endMs), offsetMs = chunk.startMs))
                        send(TranscriptionEvent.Progress(ProcessingStage.Recognition, (index + 1f) / chunks.size))
                    }
                }
            }
        }

        val draft = assembler.assemble(recognized.value, diarized.value)

        send(TranscriptionEvent.Progress(ProcessingStage.PostProcessing, fraction = null))
        val warnings = mutableListOf<String>()
        if (diarized.value.isEmpty() && draft.utterances.isNotEmpty()) {
            warnings += "Не удалось разделить говорящих. Реплики показаны под одним спикером."
        }
        val postProcessed = measureTimedValue {
            try {
                postProcessor.process(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // LLM улучшает текст, но не должна блокировать результат: отдаём расшифровку без неё.
                warnings += "LLM-постобработка пропущена: ${e.message}"
                draft
            }
        }

        send(
            TranscriptionEvent.Completed(
                transcript = postProcessed.value,
                timings = ProcessingTimings(
                    audioDurationMs = pcm.durationMs,
                    decodingMs = decodingMs,
                    diarizationMs = diarized.duration.inWholeMilliseconds,
                    recognitionMs = recognized.duration.inWholeMilliseconds,
                    postProcessingMs = postProcessed.duration.inWholeMilliseconds,
                    totalMs = totalMark.elapsedNow().inWholeMilliseconds,
                ),
                warnings = warnings,
            ),
        )
    }
}

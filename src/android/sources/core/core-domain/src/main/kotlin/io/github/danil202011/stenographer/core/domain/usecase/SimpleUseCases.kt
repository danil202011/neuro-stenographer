package io.github.danil202011.stenographer.core.domain.usecase

import dev.zacsweers.metro.Inject
import io.github.danil202011.stenographer.core.domain.engine.Diarizer
import io.github.danil202011.stenographer.core.domain.engine.LiveSpeechRecognizer
import io.github.danil202011.stenographer.core.domain.engine.EngineInfo
import io.github.danil202011.stenographer.core.domain.engine.ProtocolGenerator
import io.github.danil202011.stenographer.core.domain.engine.SpeechRecognizer
import io.github.danil202011.stenographer.core.domain.repository.TranscriptExporter
import io.github.danil202011.stenographer.core.domain.repository.TranscriptFormat
import io.github.danil202011.stenographer.core.model.DocumentRef
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript

/** Какие модели подключены и готовы — в порядке этапов: диаризация, распознавание, LLM (протокол встречи). */
@Inject
class GetEnginesStatusUseCase(
    private val diarizer: Diarizer,
    private val liveSpeechRecognizer: LiveSpeechRecognizer,
    private val recognizer: SpeechRecognizer,
    private val protocolGenerator: ProtocolGenerator,
) {
    operator fun invoke(): List<EngineInfo> = listOf(liveSpeechRecognizer.info, diarizer.info, recognizer.info, protocolGenerator.info)
}

@Inject
class ExportTranscriptUseCase(
    private val exporter: TranscriptExporter,
) {
    suspend operator fun invoke(
        transcript: Transcript,
        format: TranscriptFormat,
        destination: DocumentRef,
        speakerNames: Map<SpeakerId, String> = emptyMap(),
    ) {
        exporter.export(transcript, format, destination, speakerNames)
    }
}

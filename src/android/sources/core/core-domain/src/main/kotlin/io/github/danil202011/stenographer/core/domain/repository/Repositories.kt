package io.github.danil202011.stenographer.core.domain.repository

import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.DocumentRef
import io.github.danil202011.stenographer.core.model.PcmAudio
import io.github.danil202011.stenographer.core.model.PcmSource
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript

interface AudioRepository {
    suspend fun metadata(ref: AudioRef): AudioMetadata

    /** Декодирует запись любого поддерживаемого формата в моно PCM 16 кГц. */
    suspend fun load(ref: AudioRef): PcmAudio

    /** Предоставляет PCM во временное пользование, в том числе из источника с чтением по диапазонам. */
    suspend fun <T> withPcm(ref: AudioRef, block: suspend (PcmSource) -> T): T = block(load(ref))
}

enum class TranscriptFormat(val extension: String, val mimeType: String) {
    /** Формат экспорта: `{"transcript": [{"speaker_id", "start_ms", "end_ms", "text"}]}`. */
    Json("json", "application/json"),
    Text("txt", "text/plain"),
    Srt("srt", "application/x-subrip"),
}

interface TranscriptExporter {
    suspend fun export(
        transcript: Transcript,
        format: TranscriptFormat,
        destination: DocumentRef,
        speakerNames: Map<SpeakerId, String> = emptyMap(),
    )
}

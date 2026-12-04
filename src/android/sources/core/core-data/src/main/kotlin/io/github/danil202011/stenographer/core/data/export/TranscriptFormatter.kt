package io.github.danil202011.stenographer.core.data.export

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.github.danil202011.stenographer.core.domain.repository.TranscriptFormat
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript
import io.github.danil202011.stenographer.core.model.Utterance
import java.util.Locale

/** Схема JSON-экспорта стенограммы. */
@Serializable
internal data class TranscriptDto(
    val transcript: List<UtteranceDto>,
) {
    fun toTranscript() = Transcript(transcript.map { it.toUtterance() })

    companion object {
        fun from(transcript: Transcript) = TranscriptDto(transcript.utterances.map(UtteranceDto::from))
    }
}

@Serializable
internal data class UtteranceDto(
    @SerialName("speaker_id") val speakerId: String,
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    val text: String,
) {
    fun toUtterance() = Utterance(SpeakerId(speakerId), startMs, endMs, text)

    companion object {
        fun from(utterance: Utterance) =
            UtteranceDto(utterance.speaker.value, utterance.startMs, utterance.endMs, utterance.text)
    }
}

internal object TranscriptFormatter {

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun format(
        transcript: Transcript,
        format: TranscriptFormat,
        speakerNames: Map<SpeakerId, String> = emptyMap(),
    ): String = when (format) {
        TranscriptFormat.Json -> toJson(transcript)
        TranscriptFormat.Text -> toText(transcript, speakerNames)
        TranscriptFormat.Srt -> toSrt(transcript, speakerNames)
    }

    fun toJson(transcript: Transcript): String =
        json.encodeToString(TranscriptDto.serializer(), TranscriptDto.from(transcript)) + "\n"

    fun fromJson(text: String): Transcript =
        json.decodeFromString(TranscriptDto.serializer(), text).toTranscript()

    fun toText(transcript: Transcript, speakerNames: Map<SpeakerId, String> = emptyMap()): String =
        transcript.utterances.joinToString(separator = "") {
            val speaker = speakerLabel(it.speaker, speakerNames)
            "[${timestamp(it.startMs, '.')} – ${timestamp(it.endMs, '.')}] $speaker: ${it.text}\n"
        }

    fun toSrt(transcript: Transcript, speakerNames: Map<SpeakerId, String> = emptyMap()): String = transcript.utterances
        .mapIndexed { index, utterance ->
            val start = timestamp(utterance.startMs, ',')
            val end = timestamp(utterance.endMs, ',')
            val speaker = speakerLabel(utterance.speaker, speakerNames)
            "${index + 1}\n$start --> $end\n$speaker: ${utterance.text}\n"
        }
        .joinToString(separator = "\n")

    private fun speakerLabel(speaker: SpeakerId, names: Map<SpeakerId, String>): String =
        names[speaker]?.lineSequence()?.joinToString(" ")?.trim()?.takeIf(String::isNotEmpty) ?: speaker.value

    /** `HH:MM:SS.mmm`; SRT требует запятую перед миллисекундами. */
    private fun timestamp(ms: Long, millisSeparator: Char): String {
        val hours = ms / MS_PER_HOUR
        val minutes = ms / MS_PER_MINUTE % MINUTES_PER_HOUR
        val seconds = ms / MS_PER_SECOND % SECONDS_PER_MINUTE
        val millis = ms % MS_PER_SECOND
        return String.format(Locale.ROOT, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, millisSeparator, millis)
    }

    private const val MS_PER_SECOND = 1_000L
    private const val MS_PER_MINUTE = 60_000L
    private const val MS_PER_HOUR = 3_600_000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val MINUTES_PER_HOUR = 60L
}

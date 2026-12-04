package io.github.danil202011.stenographer.core.domain.processing

import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript

/** Меняет спикера одной реплики, сохраняя имена за исходными идентификаторами говорящих. */
fun ArchivedTranscription.correctSpeaker(utteranceIndex: Int, speaker: SpeakerId?): ArchivedTranscription? {
    val transcript = result.transcript
    val utterance = transcript.utterances.getOrNull(utteranceIndex) ?: return null
    val speakers = transcript.speakers
    if (speaker != null && speaker !in speakers) return null
    if (speaker == utterance.speaker) return this

    val currentMax = speakers.maxOfOrNull { it.value.removePrefix("speaker_").toIntOrNull() ?: 0 } ?: 0
    val previousMax = maxOf(highestSpeakerOrdinal, currentMax)
    val target = speaker ?: SpeakerId.of(previousMax + 1)
    val corrected = Transcript(transcript.utterances.toMutableList().apply {
        this[utteranceIndex] = utterance.copy(speaker = target)
    })
    val namesBySpeaker = speakers.mapIndexedNotNull { index, id -> speakerNames[index]?.let { id to it } }.toMap()
    val correctedNames = corrected.speakers.mapIndexedNotNull { index, id -> namesBySpeaker[id]?.let { index to it } }
    return copy(
        result = result.copy(transcript = corrected),
        speakerNames = correctedNames.toMap(),
        highestSpeakerOrdinal = if (speaker == null) previousMax + 1 else previousMax,
        meetingProtocol = null,
    )
}

package io.github.danil202011.stenographer.core.domain.processing

import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.usecase.ProcessingTimings
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionEvent
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript
import io.github.danil202011.stenographer.core.model.Utterance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SpeakerCorrectionTest {
    private val first = SpeakerId.of(1)
    private val second = SpeakerId.of(2)
    private val utterances = listOf(
        Utterance(first, 0, 900, "Начинаем."),
        Utterance(second, 1_000, 1_600, "Да."),
        Utterance(first, 2_000, 2_500, "Спасибо."),
    )
    private val initial = ArchivedTranscription(
        AudioMetadata("meeting.wav", 2_500),
        TranscriptionEvent.Completed(Transcript(utterances), ProcessingTimings(2_500, 5, 6, 9, 0, 20), emptyList()),
        mapOf(0 to "Ирина", 1 to "Павел"),
    )

    @Test
    fun `existing names follow original identifiers after order changes`() {
        val corrected = assertNotNull(initial.correctSpeaker(0, second))
        assertEquals(listOf(second, first), corrected.result.transcript.speakers)
        assertEquals(mapOf(0 to "Павел", 1 to "Ирина"), corrected.speakerNames)
        assertEquals(
            listOf(utterances[0].copy(speaker = second), utterances[1], utterances[2]),
            corrected.result.transcript.utterances,
        )
    }

    @Test
    fun `removed speaker identifiers are not assigned to a new speaker`() {
        val withThird = assertNotNull(initial.correctSpeaker(0, speaker = null))
        val removedThird = assertNotNull(withThird.correctSpeaker(0, first))
        val withFourth = assertNotNull(removedThird.correctSpeaker(0, speaker = null))
        assertEquals(SpeakerId.of(4), withFourth.result.transcript.utterances.first().speaker)
    }

    @Test
    fun `new speaker gets a new identifier and invalid edit is ignored`() {
        val corrected = assertNotNull(initial.correctSpeaker(0, speaker = null))
        assertEquals(listOf(SpeakerId.of(3), second, first), corrected.result.transcript.speakers)
        assertEquals(mapOf(1 to "Павел", 2 to "Ирина"), corrected.speakerNames)
        assertNull(initial.correctSpeaker(0, SpeakerId.of(9)))
        assertNull(initial.correctSpeaker(3, second))
    }
}

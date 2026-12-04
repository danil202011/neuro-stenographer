package io.github.danil202011.stenographer.core.domain.repository

import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionEvent
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.MeetingProtocol
import io.github.danil202011.stenographer.core.model.Transcript

data class ArchivedTranscription(
    val metadata: AudioMetadata,
    val result: TranscriptionEvent.Completed,
    val speakerNames: Map<Int, String> = emptyMap(),
    val highestSpeakerOrdinal: Int = 0,
    val meetingProtocol: ArchivedMeetingProtocol? = null,
)

data class ArchivedMeetingProtocol(val protocol: MeetingProtocol, val createdAt: String)

/** Хранит готовые расшифровки записей, которые приложение сохраняет локально. */
interface TranscriptionArchive {
    suspend fun deleteLocalMeeting(audio: AudioRef)
    suspend fun find(audio: AudioRef): ArchivedTranscription?
    suspend fun save(audio: AudioRef, transcription: ArchivedTranscription)
    suspend fun renameSpeaker(audio: AudioRef, speakerIndex: Int, name: String)
    suspend fun saveProtocol(audio: AudioRef, transcript: Transcript, protocol: ArchivedMeetingProtocol)
}

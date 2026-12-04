package io.github.danil202011.stenographer.core.data.audio

import android.content.Context
import android.util.AtomicFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import io.github.danil202011.stenographer.core.data.export.TranscriptDto
import io.github.danil202011.stenographer.core.domain.repository.ArchivedMeetingProtocol
import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.repository.TranscriptionArchive
import io.github.danil202011.stenographer.core.domain.usecase.ProcessingTimings
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionEvent
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.MeetingProtocol
import io.github.danil202011.stenographer.core.model.ProtocolTask
import io.github.danil202011.stenographer.core.model.Transcript
import java.io.File
import java.io.IOException
import java.nio.file.Files

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class TranscriptionArchiveImpl(context: Context) : TranscriptionArchive {
    private val localAudio = LocalMeetingAudio(context.filesDir)
    private val archive = File(context.noBackupFilesDir, "transcriptions")
    private val mutex = Mutex()

    override suspend fun deleteLocalMeeting(audio: AudioRef): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val source = localAudio.resolve(audio) ?: return@withLock
            val stored = archiveFile(source)
            stored.delete()
            if (stored.baseFile.exists()) throw IOException("Не удалось удалить стенограмму")
            Files.deleteIfExists(source.source.toPath())
        }
    }

    override suspend fun find(audio: AudioRef): ArchivedTranscription? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                localAudio.resolve(audio)?.let(::read)?.toRecord()
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    override suspend fun save(audio: AudioRef, transcription: ArchivedTranscription) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val source = localAudio.resolve(audio) ?: return@withContext
                write(source, StoredTranscription.from(transcription, source.source))
            }
        }
    }

    override suspend fun renameSpeaker(audio: AudioRef, speakerIndex: Int, name: String) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val source = localAudio.resolve(audio) ?: return@withContext
                val current = read(source) ?: return@withContext
                val names = if (name.isBlank()) current.speakerNames - speakerIndex
                else current.speakerNames + (speakerIndex to name)
                write(source, current.copy(speakerNames = names))
            }
        }
    }

    override suspend fun saveProtocol(audio: AudioRef, transcript: Transcript, protocol: ArchivedMeetingProtocol) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val source = localAudio.resolve(audio) ?: return@withContext
                val current = read(source) ?: return@withContext
                if (current.transcript == TranscriptDto.from(transcript)) {
                    write(source, current.copy(meetingProtocol = StoredProtocol.from(protocol)))
                }
            }
        }
    }

    private fun archiveFile(file: LocalAudioFile) = AtomicFile(File(archive, file.archiveName))

    private fun read(file: LocalAudioFile): StoredTranscription? = try {
        Json.decodeFromString<StoredTranscription>(archiveFile(file).readFully().decodeToString()).takeIf {
            it.schema == ARCHIVE_SCHEMA && it.sourceLength == file.source.length() &&
                it.sourceModified == file.source.lastModified()
        }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    private fun write(source: LocalAudioFile, data: StoredTranscription) {
        if (!archive.isDirectory && !archive.mkdirs()) throw IOException("Не удалось создать архив расшифровок")
        val contents = Json.encodeToString(data).encodeToByteArray()
        val file = archiveFile(source)
        val stream = file.startWrite()
        try {
            stream.write(contents)
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            throw e
        }
    }
}

private const val ARCHIVE_SCHEMA = 1

@Serializable
private data class StoredTranscription(
    val schema: Int,
    val sourceLength: Long,
    val sourceModified: Long,
    val displayName: String?,
    val transcript: TranscriptDto,
    val timings: StoredTimings,
    val warnings: List<String>,
    val speakerNames: Map<Int, String>,
    val highestSpeakerOrdinal: Int = 0,
    val meetingProtocol: StoredProtocol? = null,
) {
    fun toRecord() = ArchivedTranscription(
        metadata = AudioMetadata(displayName, timings.audioDurationMs),
        result = TranscriptionEvent.Completed(transcript.toTranscript(), timings.toDomain(), warnings),
        speakerNames = speakerNames,
        highestSpeakerOrdinal = highestSpeakerOrdinal,
        meetingProtocol = meetingProtocol?.toDomain(),
    )

    companion object {
        fun from(record: ArchivedTranscription, source: File) = StoredTranscription(
            schema = ARCHIVE_SCHEMA,
            sourceLength = source.length(),
            sourceModified = source.lastModified(),
            displayName = record.metadata.displayName,
            transcript = TranscriptDto.from(record.result.transcript),
            timings = StoredTimings.from(record.result.timings),
            warnings = record.result.warnings,
            speakerNames = record.speakerNames,
            highestSpeakerOrdinal = record.highestSpeakerOrdinal,
            meetingProtocol = record.meetingProtocol?.let(StoredProtocol::from),
        )
    }
}

@Serializable
private data class StoredProtocol(
    val title: String,
    val summary: String,
    val decisions: List<String>,
    val tasks: List<StoredProtocolTask>,
    val keyPoints: List<String>,
    val createdAt: String,
) {
    fun toDomain() = ArchivedMeetingProtocol(
        MeetingProtocol(title, summary, decisions, tasks.map { ProtocolTask(it.text, it.assignee, it.due) }, keyPoints),
        createdAt,
    )

    companion object {
        fun from(record: ArchivedMeetingProtocol) = with(record.protocol) {
            StoredProtocol(title, summary, decisions, tasks.map { StoredProtocolTask(it.task, it.assignee, it.due) },
                keyPoints, record.createdAt)
        }
    }
}

@Serializable
private data class StoredProtocolTask(val text: String, val assignee: String?, val due: String?)

@Serializable
private data class StoredTimings(
    val audioDurationMs: Long,
    val decodingMs: Long,
    val diarizationMs: Long,
    val recognitionMs: Long,
    val postProcessingMs: Long,
    val totalMs: Long,
) {
    fun toDomain() = ProcessingTimings(audioDurationMs, decodingMs, diarizationMs, recognitionMs, postProcessingMs, totalMs)

    companion object {
        fun from(timings: ProcessingTimings) = StoredTimings(
            timings.audioDurationMs,
            timings.decodingMs,
            timings.diarizationMs,
            timings.recognitionMs,
            timings.postProcessingMs,
            timings.totalMs,
        )
    }
}

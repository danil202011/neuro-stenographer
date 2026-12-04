package io.github.danil202011.stenographer

import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.danil202011.stenographer.core.data.audio.ImportedAudioRepositoryImpl
import io.github.danil202011.stenographer.core.data.audio.PendingTranscriptionsImpl
import io.github.danil202011.stenographer.core.data.audio.TranscriptionArchiveImpl
import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.repository.ArchivedMeetingProtocol
import io.github.danil202011.stenographer.core.domain.processing.correctSpeaker
import io.github.danil202011.stenographer.core.domain.usecase.ProcessingTimings
import io.github.danil202011.stenographer.core.domain.usecase.TranscriptionEvent
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.MeetingProtocol
import io.github.danil202011.stenographer.core.model.ProtocolTask
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript
import io.github.danil202011.stenographer.core.model.Utterance
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class AudioPersistenceDeviceTest {
    @Test
    fun importedAudioAndTranscriptCanBeReopenedAfterSourceDisappears() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = Files.createTempDirectory(target.cacheDir.toPath(), "audio-persistence-").toFile()
        val journalName = fixture.name + "-journal"
        try {
            val context = object : ContextWrapper(target) {
                override fun getFilesDir(): File = File(fixture, "files").apply { mkdirs() }
                override fun getNoBackupFilesDir(): File = File(fixture, "no-backup").apply { mkdirs() }
                override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                    target.getSharedPreferences(journalName, mode)
            }
            val originalBytes = byteArrayOf(21, 42, 63)
            val original = File(fixture, "working-meeting.wav").apply { writeBytes(originalBytes) }
            val imported = ImportedAudioRepositoryImpl(context).saveCopy(AudioRef(Uri.fromFile(original).toString()))
            assertTrue(original.delete())
            assertEquals(imported, ImportedAudioRepositoryImpl(context).entries().single().audio)
            val localFile = File(checkNotNull(Uri.parse(imported.value).path))
            assertArrayEquals(originalBytes, localFile.readBytes())

            val transcript = Transcript(listOf(Utterance(SpeakerId.of(1), 0, 900, "Начинаем совещание.")))
            val result = TranscriptionEvent.Completed(transcript, ProcessingTimings(900, 2, 4, 8, 0, 14), emptyList())
            val archive = TranscriptionArchiveImpl(context)
            archive.save(imported, ArchivedTranscription(AudioMetadata("working-meeting.wav", 900), result))
            archive.renameSpeaker(imported, 0, "Ведущий")

            val restored = checkNotNull(TranscriptionArchiveImpl(context).find(imported))
            assertEquals(result, restored.result)
            assertEquals(mapOf(0 to "Ведущий"), restored.speakerNames)

            val protocol = ArchivedMeetingProtocol(
                MeetingProtocol(
                    "Совещание",
                    "Обсудили запуск.",
                    listOf("Запустить пилот"),
                    listOf(ProtocolTask("Проверить сборку", "спикер_1", null)),
                    emptyList(),
                ),
                "3 декабря",
            )
            archive.saveProtocol(imported, transcript, protocol)
            val withProtocol = checkNotNull(TranscriptionArchiveImpl(context).find(imported))
            assertEquals(protocol, withProtocol.meetingProtocol)
            archive.save(imported, checkNotNull(withProtocol.correctSpeaker(0, speaker = null)))
            archive.saveProtocol(imported, transcript, protocol)
            assertNull(TranscriptionArchiveImpl(context).find(imported)?.meetingProtocol)

            val journal = PendingTranscriptionsImpl(context)
            journal.record(imported, "before")
            val reopenedJournal = PendingTranscriptionsImpl(context)
            assertEquals(listOf(imported), reopenedJournal.entries())
            reopenedJournal.record(imported, "after")
            journal.remove(imported, "before")
            assertEquals(listOf(imported), reopenedJournal.entries())
            reopenedJournal.remove(imported, "after")
            assertTrue(journal.entries().isEmpty())

            archive.deleteLocalMeeting(imported)
            assertTrue(!localFile.exists())
            assertTrue(ImportedAudioRepositoryImpl(context).entries().isEmpty())
            assertTrue(File(context.noBackupFilesDir, "transcriptions").listFiles().orEmpty().isEmpty())
        } finally {
            target.deleteSharedPreferences(journalName)
            fixture.deleteRecursively()
        }
    }
}

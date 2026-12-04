package io.github.danil202011.stenographer.core.domain.usecase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import io.github.danil202011.stenographer.core.domain.engine.Diarizer
import io.github.danil202011.stenographer.core.domain.engine.EngineInfo
import io.github.danil202011.stenographer.core.domain.engine.EngineKind
import io.github.danil202011.stenographer.core.domain.engine.EngineUnavailableException
import io.github.danil202011.stenographer.core.domain.engine.RecognizedWord
import io.github.danil202011.stenographer.core.domain.engine.SpeakerSegment
import io.github.danil202011.stenographer.core.domain.engine.SpeechRecognizer
import io.github.danil202011.stenographer.core.domain.engine.TranscriptPostProcessor
import io.github.danil202011.stenographer.core.domain.processing.ChunkPlanner
import io.github.danil202011.stenographer.core.domain.processing.TranscriptAssembler
import io.github.danil202011.stenographer.core.domain.repository.AudioRepository
import io.github.danil202011.stenographer.core.domain.repository.ArchivedTranscription
import io.github.danil202011.stenographer.core.domain.repository.ArchivedMeetingProtocol
import io.github.danil202011.stenographer.core.domain.repository.PendingTranscriptions
import io.github.danil202011.stenographer.core.domain.repository.TranscriptionArchive
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.PcmAudio
import io.github.danil202011.stenographer.core.model.PcmSource
import io.github.danil202011.stenographer.core.model.Transcript
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class TranscribeAudioUseCaseTest {

    private val audio = PcmAudio(FloatArray(16_000 * 10).apply { this[0] = 0.1f })
    private var speakerSegments = listOf(SpeakerSegment(0, 1_000, 3_000), SpeakerSegment(1, 3_200, 6_000))
    private var beforeLoad: suspend (AudioRef) -> Unit = {}

    private val audioRepository = object : AudioRepository {
        override suspend fun metadata(ref: AudioRef) = AudioMetadata("cats.wav", audio.durationMs)
        override suspend fun load(ref: AudioRef): PcmAudio {
            beforeLoad(ref)
            return audio
        }
    }

    private val diarizer = object : Diarizer {
        override val info = EngineInfo(EngineKind.Diarization, "fake", "test", isReady = true)
        override suspend fun diarize(audio: PcmSource, onProgress: (Float) -> Unit): List<SpeakerSegment> {
            onProgress(1f)
            return speakerSegments
        }
    }

    /** Возвращает по два слова на фрагмент и запоминает сдвиги и была ли модель загружена. */
    private val recognizer = object : SpeechRecognizer {
        val offsets = mutableListOf<Long>()
        val calledWithModelLoaded = mutableListOf<Boolean>()
        var loads = 0
        private var loaded = false
        override val info = EngineInfo(EngineKind.SpeechRecognition, "fake", "test", isReady = true)
        override suspend fun recognize(audio: PcmAudio, offsetMs: Long): List<RecognizedWord> {
            offsets += offsetMs
            calledWithModelLoaded += loaded
            return listOf(
                RecognizedWord("Мяу", offsetMs + 300, offsetMs + 700),
                RecognizedWord("мур.", offsetMs + 2_700, offsetMs + 3_100),
            )
        }

        override suspend fun <T> withModelLoaded(block: suspend () -> T): T {
            loads++
            loaded = true
            try {
                return block()
            } finally {
                loaded = false
            }
        }
    }

    private fun useCase(postProcessor: TranscriptPostProcessor) = TranscribeAudioUseCase(
        audioRepository = audioRepository,
        diarizer = diarizer,
        recognizer = recognizer,
        postProcessor = postProcessor,
        chunkPlanner = ChunkPlanner(),
        assembler = TranscriptAssembler(),
    )

    @Test
    fun `runs stages in order and returns assembled transcript`() = runTest {
        val upperCaser = object : TranscriptPostProcessor {
            override val info = EngineInfo(EngineKind.Llm, "fake", "test", isReady = true)
            override suspend fun process(transcript: Transcript) =
                transcript.copy(utterances = transcript.utterances.map { it.copy(text = it.text.uppercase()) })
        }

        val events = useCase(upperCaser)(AudioRef("content://cats")).toList()

        assertIs<TranscriptionEvent.Started>(events.first())
        val stages = events.filterIsInstance<TranscriptionEvent.Progress>().map { it.stage }.distinct()
        assertEquals(ProcessingStage.entries.toList(), stages)

        val completed = assertIs<TranscriptionEvent.Completed>(events.last())
        // Один фрагмент 800–6200 мс: слова на 1100 и 3500 мс: говорящие 0 и 1.
        assertEquals(listOf(800L), recognizer.offsets)
        assertEquals(1, recognizer.loads)
        assertEquals(listOf(true), recognizer.calledWithModelLoaded)
        assertEquals(listOf("МЯУ", "МУР."), completed.transcript.utterances.map { it.text })
        assertEquals(listOf("speaker_1", "speaker_2"), completed.transcript.utterances.map { it.speaker.value })
        assertEquals(10_000L, completed.timings.audioDurationMs)
        assertTrue(completed.warnings.isEmpty())
    }

    @Test
    fun `digital silence returns an empty transcript without loading speech models`() = runTest {
        audio.samples.fill(0f)
        val unused = object : TranscriptPostProcessor {
            override val info = EngineInfo(EngineKind.Llm, "fake", "test", isReady = true)
            override suspend fun process(transcript: Transcript): Transcript = error("Unexpected post-processing")
        }

        val events = useCase(unused)(AudioRef("silence.wav")).toList()

        assertEquals(listOf(ProcessingStage.Decoding), events.filterIsInstance<TranscriptionEvent.Progress>().map { it.stage })
        val completed = assertIs<TranscriptionEvent.Completed>(events.last())
        assertEquals(Transcript.Empty, completed.transcript)
        assertEquals(10_000L, completed.timings.audioDurationMs)
        assertEquals(0, recognizer.loads)
    }

    @Test
    fun `queue keeps work after reopening and can cancel a waiting recording`() = runBlocking {
        withTimeout(5_000) {
            val first = AudioRef("first.wav")
            val waiting = AudioRef("waiting.wav")
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val loads = AtomicInteger()
            beforeLoad = { ref ->
                loads.incrementAndGet()
                if (ref == first) {
                    started.complete(Unit)
                    release.await()
                }
            }
            val archive = MemoryArchive()
            val queue = MeetingTranscriptionQueue(useCase(unchangedTranscript), archive, MemoryPending())
            try {
                queue.observe(first)
                started.await()
                val reopened = queue.observe(first)
                val queued = queue.observe(waiting)
                queue.cancel(waiting)
                assertIs<TranscriptionJobPhase.Failed>(queued.first { it.phase is TranscriptionJobPhase.Failed }.phase)
                release.complete(Unit)
                assertIs<TranscriptionJobPhase.Ready>(reopened.first { it.phase is TranscriptionJobPhase.Ready }.phase)
                val saved = archive.find(first)
                assertTrue(saved != null)
                assertEquals(1, loads.get())
                assertEquals(null, archive.find(waiting))
            } finally {
                queue.cancel(first)
                queue.cancel(waiting)
            }
        }
    }

    @Test
    fun `queue restores a remembered recording without a screen observer`() = runBlocking {
        withTimeout(5_000) {
            val audio = AudioRef("interrupted.wav")
            val journal = MemoryPending()
            journal.record(audio, "previous-process")
            val archive = MemoryArchive()
            val queue = MeetingTranscriptionQueue(useCase(unchangedTranscript), archive, journal)

            queue.restorePending()
            assertEquals(audio, archive.savedAudio.await())
            assertEquals(audio, journal.removedAudio.await())
            assertTrue(journal.entries().isEmpty())
        }
    }

    @Test
    fun `transcript warns when words are recognized without speaker segments`() = runTest {
        speakerSegments = emptyList()

        val completed = assertIs<TranscriptionEvent.Completed>(
            useCase(unchangedTranscript)(AudioRef("cats.wav")).toList().last(),
        )

        assertEquals(1, completed.transcript.speakers.size)
        assertTrue(completed.warnings.single().contains("Не удалось разделить говорящих"))
    }

    @Test
    fun `llm failure keeps the transcript and adds a warning`() = runTest {
        val broken = object : TranscriptPostProcessor {
            override val info = EngineInfo(EngineKind.Llm, "fake", "test", isReady = false)
            override suspend fun process(transcript: Transcript): Transcript =
                throw EngineUnavailableException(EngineKind.Llm, "нет модели")
        }

        val completed = assertIs<TranscriptionEvent.Completed>(useCase(broken)(AudioRef("x")).toList().last())

        assertEquals(listOf("Мяу", "мур."), completed.transcript.utterances.map { it.text })
        assertEquals(1, completed.warnings.size)
    }

    private val unchangedTranscript = object : TranscriptPostProcessor {
        override val info = EngineInfo(EngineKind.Llm, "fake", "test", isReady = true)
        override suspend fun process(transcript: Transcript): Transcript = transcript
    }

    private class MemoryArchive : TranscriptionArchive {
        override suspend fun deleteLocalMeeting(audio: AudioRef) = Unit
        private val saved = ConcurrentHashMap<AudioRef, ArchivedTranscription>()
        val savedAudio = CompletableDeferred<AudioRef>()

        override suspend fun find(audio: AudioRef): ArchivedTranscription? = saved[audio]

        override suspend fun save(audio: AudioRef, transcription: ArchivedTranscription) {
            saved[audio] = transcription
            savedAudio.complete(audio)
        }

        override suspend fun renameSpeaker(audio: AudioRef, speakerIndex: Int, name: String) = Unit
        override suspend fun saveProtocol(audio: AudioRef, transcript: Transcript, protocol: ArchivedMeetingProtocol) =
            Unit
    }

    private class MemoryPending : PendingTranscriptions {
        private val attempts = ConcurrentHashMap<AudioRef, String>()
        val removedAudio = CompletableDeferred<AudioRef>()

        override suspend fun entries(): List<AudioRef> = attempts.keys().toList()

        override suspend fun record(audio: AudioRef, attempt: String) {
            attempts[audio] = attempt
        }

        override suspend fun remove(audio: AudioRef, attempt: String) {
            if (attempts.remove(audio, attempt)) removedAudio.complete(audio)
        }
    }
}

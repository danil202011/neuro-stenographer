package io.github.danil202011.stenographer.feature.home.presentation.record

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `active draft stays hidden and released draft is recovered`() {
        val files = RecordingFiles(folder.root)
        val draft = files.createDraft()
        val bytes = RecordingWave.SAMPLE_RATE * RecordingWave.BYTES_PER_SAMPLE
        RandomAccessFile(draft, "rw").use { file ->
            RecordingWave.writeHeader(file, 0)
            file.write(ByteArray(bytes + 1))
        }

        assertTrue(files.completed().isEmpty())
        files.releaseDraft(draft, discard = false)

        val recovered = RecordingFiles(folder.root).completed().single()
        assertEquals("wav", recovered.extension)
        assertFalse(draft.exists())
        RandomAccessFile(recovered, "r").use { file ->
            assertTrue(RecordingWave.hasHeader(file))
            file.seek(40)
            assertEquals(bytes, Integer.reverseBytes(file.readInt()))
            assertEquals(44L + bytes, file.length())
        }
        assertEquals(listOf(recovered), files.completed())
    }

    @Test
    fun `discarding a draft leaves no history entry`() {
        val files = RecordingFiles(folder.root)
        val draft = files.createDraft()
        files.releaseDraft(draft, discard = true)

        assertFalse(draft.exists())
        assertTrue(files.completed().isEmpty())
    }
}

package io.github.danil202011.stenographer.core.data.audio

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import io.github.danil202011.stenographer.core.model.PcmAudio
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DecodedPcmTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `short silence stays in memory`() {
        DecodedPcm(folder.root, PcmAudio.SAMPLE_RATE_16K, memoryLimit = 64).use { decoded ->
            repeat(32) { decoded.add(0f) }
            val source = assertIs<PcmAudio>(decoded.source())
            assertEquals(2L, source.durationMs)
            assertFalse(source.hasSignal)
            assertTrue(folder.root.listFiles().orEmpty().isEmpty())
        }
    }

    @Test
    fun `cache startup removes interrupted PCM while keeping active or unrelated files`() {
        val stale = File(folder.root, "decoded-abandoned.pcm").apply { writeBytes(byteArrayOf(1)) }
        val unrelated = File(folder.root, "other.wav").apply { writeBytes(byteArrayOf(2)) }
        DecodedPcm.prepareCache(folder.root)
        assertFalse(stale.exists())
        assertTrue(unrelated.exists())

        DecodedPcm(folder.root, PcmAudio.SAMPLE_RATE_16K, memoryLimit = 1).use { decoded ->
            decoded.add(0f)
            decoded.add(1f)
            DecodedPcm.prepareCache(folder.root)
            assertContentEquals(floatArrayOf(0f, 1f), decoded.source().slice(0, 1).samples)
        }
    }

    @Test
    fun `spilled PCM can be read across several IO blocks and is removed on close`() {
        val samples = FloatArray(50_001) { it.toFloat() / 100_000 }
        DecodedPcm(folder.root, PcmAudio.SAMPLE_RATE_16K, memoryLimit = 64).use { decoded ->
            samples.forEach(decoded::add)
            val source = decoded.source()
            assertEquals(samples.size, source.sampleCount)
            assertTrue(source.hasSignal)
            val output = FloatArray(34_000)
            source.readSamples(105, output, output.size)
            assertContentEquals(samples.copyOfRange(105, 34_105), output)
            assertContentEquals(samples.copyOfRange(48_000, 49_600), source.slice(3_000, 3_100).samples)
            assertEquals(samples.size * Float.SIZE_BYTES.toLong(), folder.root.listFiles().orEmpty().single().length())
        }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }
}

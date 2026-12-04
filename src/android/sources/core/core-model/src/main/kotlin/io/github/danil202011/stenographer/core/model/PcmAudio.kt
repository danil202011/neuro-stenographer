package io.github.danil202011.stenographer.core.model

/** Моно PCM с доступом к отдельным диапазонам. Источник действует внутри операции обработки записи. */
interface PcmSource {
    val sampleRate: Int
    val sampleCount: Int
    val hasSignal: Boolean
    val durationMs: Long get() = sampleCount * MS_PER_SECOND / sampleRate

    fun readSamples(offset: Int, destination: FloatArray, count: Int)

    fun slice(startMs: Long, endMs: Long): PcmAudio {
        val from = msToSample(startMs)
        val to = msToSample(endMs).coerceAtLeast(from)
        val result = FloatArray(to - from)
        readSamples(from, result, result.size)
        return PcmAudio(result, sampleRate)
    }

    private fun msToSample(ms: Long): Int =
        (ms.coerceIn(0L, durationMs + 1) * sampleRate / MS_PER_SECOND).coerceAtMost(sampleCount.toLong()).toInt()

    private companion object {
        const val MS_PER_SECOND = 1_000L
    }
}

/**
 * Моно PCM в float [-1; 1]. Внутренний формат всего конвейера: и GigaAM, и Nemotron ждут 16 кГц моно,
 * поэтому декодер приводит к нему любой входной файл один раз.
 */
class PcmAudio(
    val samples: FloatArray,
    override val sampleRate: Int = SAMPLE_RATE_16K,
) : PcmSource {
    init {
        require(sampleRate > 0) { "sampleRate must be positive, got $sampleRate" }
    }

    override val sampleCount: Int get() = samples.size
    override val hasSignal: Boolean get() = samples.any { it != 0f }

    override fun readSamples(offset: Int, destination: FloatArray, count: Int) {
        samples.copyInto(destination, startIndex = offset, endIndex = offset + count)
    }

    companion object {
        const val SAMPLE_RATE_16K = 16_000
    }
}

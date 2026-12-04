package io.github.danil202011.stenographer.common.audio

/** Принимает отсчёты моно PCM последовательно, без временной копии целой записи. */
fun interface FloatSampleSink {
    fun add(value: Float)
}

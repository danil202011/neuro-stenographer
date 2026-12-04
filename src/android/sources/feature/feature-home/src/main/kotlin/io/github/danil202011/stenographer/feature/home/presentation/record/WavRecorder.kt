// Заголовок WAV и разбор PCM — байтовая арифметика с фиксированными смещениями формата.
@file:Suppress("MagicNumber")

package io.github.danil202011.stenographer.feature.home.presentation.record

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.feature.home.presentation.record.RecordingWave.BYTES_PER_SAMPLE
import io.github.danil202011.stenographer.feature.home.presentation.record.RecordingWave.SAMPLE_RATE
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sqrt

/**
 * Запись с микрофона сразу в WAV 16 кГц моно 16 бит — родной формат конвейера, без перекодирования.
 * [paused] читается на каждом блоке: на паузе микрофон открыт, но звук не пишется.
 */
internal class WavRecorder(private val file: File) {
    @Volatile var paused = false

    @Volatile var stopRequested = false

    /** Пишет до [stopRequested]; [onLevel] получает уровень 0..1 и длительность записанного в мс. */
    suspend fun record(
        onSamples: (ShortArray, Int) -> Unit,
        onLevel: suspend (level: Float, writtenMs: Long) -> Unit,
    ): Long = withContext(Dispatchers.IO) { capture(onSamples, onLevel) }

    @SuppressLint("MissingPermission") // разрешение проверяет экран перед стартом
    private suspend fun capture(
        onSamples: (ShortArray, Int) -> Unit,
        onLevel: suspend (Float, Long) -> Unit,
    ): Long {
        val minBuf =
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, BLOCK_SAMPLES * BYTES_PER_SAMPLE * MIN_BUFFER_BLOCKS),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Микрофон недоступен" }
            file.parentFile?.mkdirs()
            return RandomAccessFile(file, "rw").use { out ->
                record.startRecording()
                val written = writeSamples(record, out, onSamples, onLevel)
                RecordingWave.writeHeader(out, written)
                out.fd.sync()
                RecordingWave.durationMs(written)
            }
        } finally {
            record.release()
        }
    }

    private suspend fun writeSamples(
        record: AudioRecord,
        out: RandomAccessFile,
        onSamples: (ShortArray, Int) -> Unit,
        onLevel: suspend (Float, Long) -> Unit,
    ): Long {
        out.setLength(0)
        RecordingWave.writeHeader(out, 0)
        val samples = ShortArray(BLOCK_SAMPLES)
        val bytes = ByteArray(BLOCK_SAMPLES * BYTES_PER_SAMPLE)
        var written = 0L
        while (!stopRequested) {
            currentCoroutineContext().ensureActive()
            val count = record.read(samples, 0, samples.size)
            check(count >= 0) { "Микрофон перестал передавать звук (код $count)" }
            if (count == 0) {
                delay(EMPTY_READ_DELAY_MS)
                continue
            }
            val isPaused = paused
            var sum = 0.0
            for (i in 0 until count) {
                val sample = samples[i].toInt()
                sum += sample.toDouble() * sample
                if (!isPaused) {
                    bytes[2 * i] = sample.toByte()
                    bytes[2 * i + 1] = (sample shr 8).toByte()
                }
            }
            if (!isPaused) {
                out.write(bytes, 0, count * 2)
                written += count
                onSamples(samples, count)
            }
            val rms = sqrt(sum / count) / Short.MAX_VALUE
            onLevel((rms * LEVEL_GAIN).toFloat().coerceIn(0f, 1f), RecordingWave.durationMs(written))
        }
        return written
    }

    private companion object {
        private const val BLOCK_SAMPLES = 1600 // 100 мс
        private const val MIN_BUFFER_BLOCKS = 4
        private const val EMPTY_READ_DELAY_MS = 10L
        private const val LEVEL_GAIN = 6.0
    }
}

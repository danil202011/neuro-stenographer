package io.github.danil202011.stenographer.feature.home.presentation.record

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object RecordingWave {
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SAMPLE = 2
    const val MIN_DURATION_MS = 1_000L
    const val MS_PER_SECOND = 1_000L

    private const val HEADER_BYTES = 44
    private const val RIFF_OVERHEAD = 36L
    private const val PCM_FORMAT_BYTES = 16
    private const val RIFF = 0x52494646
    private const val WAVE = 0x57415645
    private const val FORMAT_OFFSET = 8L

    fun durationMs(samples: Long): Long = samples * MS_PER_SECOND / SAMPLE_RATE

    fun writeHeader(out: RandomAccessFile, samples: Long) {
        val dataBytes = samples * BYTES_PER_SAMPLE
        val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".encodeToByteArray())
        header.putInt((RIFF_OVERHEAD + dataBytes).toInt())
        header.put("WAVEfmt ".encodeToByteArray())
        header.putInt(PCM_FORMAT_BYTES)
        header.putShort(1) // PCM
        header.putShort(1) // mono
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * BYTES_PER_SAMPLE)
        header.putShort(BYTES_PER_SAMPLE.toShort())
        header.putShort(Short.SIZE_BITS.toShort())
        header.put("data".encodeToByteArray())
        header.putInt(dataBytes.toInt())
        out.seek(0)
        out.write(header.array())
    }

    fun hasHeader(input: RandomAccessFile): Boolean {
        if (input.length() < HEADER_BYTES || input.readInt() != RIFF) return false
        input.seek(FORMAT_OFFSET)
        return input.readInt() == WAVE
    }

    fun hasAudio(input: RandomAccessFile): Boolean = input.length() > HEADER_BYTES && hasHeader(input)

    fun repairDraft(file: RandomAccessFile): Boolean {
        if (!hasHeader(file)) return false
        val samples = (file.length() - HEADER_BYTES) / BYTES_PER_SAMPLE
        if (durationMs(samples) < MIN_DURATION_MS) return false
        file.setLength(HEADER_BYTES + samples * BYTES_PER_SAMPLE)
        writeHeader(file, samples)
        file.fd.sync()
        return true
    }
}

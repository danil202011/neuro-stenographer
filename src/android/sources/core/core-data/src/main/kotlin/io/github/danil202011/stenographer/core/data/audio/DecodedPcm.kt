package io.github.danil202011.stenographer.core.data.audio

import io.github.danil202011.stenographer.common.audio.FloatSampleSink
import io.github.danil202011.stenographer.core.model.PcmAudio
import io.github.danil202011.stenographer.core.model.PcmSource
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Короткие записи остаются в памяти, остальным хватает одного буфера для чтения и записи PCM. */
internal class DecodedPcm(
    private val cacheDir: File,
    private val sampleRate: Int,
    private val memoryLimit: Int = MAX_MEMORY_SAMPLES,
) : FloatSampleSink, Closeable {
    init {
        require(memoryLimit > 0)
    }

    private var memory = FloatArray(minOf(INITIAL_MEMORY_SAMPLES, memoryLimit))
    private var count = 0
    private var signal = false
    private var path: File? = null
    private var disk: DiskPcm? = null

    override fun add(value: Float) {
        val spill = disk ?: when {
            count == memoryLimit -> spillToDisk()
            else -> null
        }
        if (spill != null) {
            spill.add(value)
        } else {
            if (count == memory.size) memory = memory.copyOf(minOf(memory.size * 2, memoryLimit))
            memory[count] = value
        }
        signal = signal || value != 0f
        count++
    }

    fun source(): PcmSource = disk?.finish(count, signal)
        ?: PcmAudio(if (count == memory.size) memory else memory.copyOf(count), sampleRate)

    private fun spillToDisk(): DiskPcm {
        if (!cacheDir.isDirectory && !cacheDir.mkdirs() && !cacheDir.isDirectory) {
            throw IOException("Не удалось создать временную папку для аудио")
        }
        val file = File.createTempFile(TEMP_FILE_PREFIX, TEMP_FILE_SUFFIX, cacheDir).also { path = it }
        val spill = DiskPcm(RandomAccessFile(file, "rw"), sampleRate).also { disk = it }
        for (index in 0 until count) spill.add(memory[index])
        memory = emptySamples
        return spill
    }

    override fun close() {
        try {
            disk?.close()
        } finally {
            path?.delete()
        }
    }

    companion object {
        private const val INITIAL_MEMORY_SAMPLES = 16_384
        private const val MAX_MEMORY_SAMPLES = 1_048_576 // 4 МиБ float PCM
        private const val TEMP_FILE_PREFIX = "decoded-"
        private const val TEMP_FILE_SUFFIX = ".pcm"
        private val emptySamples = FloatArray(0)
        private val preparedCaches = mutableSetOf<File>()

        fun prepareCache(cacheDir: File) {
            synchronized(preparedCaches) {
                if (!preparedCaches.add(cacheDir.absoluteFile)) return
                cacheDir.listFiles().orEmpty().filter {
                    it.isFile && it.name.startsWith(TEMP_FILE_PREFIX) && it.name.endsWith(TEMP_FILE_SUFFIX)
                }.forEach { it.delete() }
            }
        }
    }
}

private class DiskPcm(
    private val file: RandomAccessFile,
    override val sampleRate: Int,
) : PcmSource, Closeable {
    private val block = ByteBuffer.allocate(IO_BLOCK_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    override var sampleCount = 0
        private set
    override var hasSignal = false
        private set

    fun add(value: Float) {
        if (!block.hasRemaining()) flush()
        block.putFloat(value)
    }

    fun finish(count: Int, signal: Boolean): PcmSource {
        flush()
        sampleCount = count
        hasSignal = signal
        return this
    }

    @Synchronized
    override fun readSamples(offset: Int, destination: FloatArray, count: Int) {
        require(offset in 0..sampleCount && count in 0..minOf(destination.size, sampleCount - offset))
        file.seek(offset.toLong() * Float.SIZE_BYTES)
        var written = 0
        while (written < count) {
            val portion = minOf(count - written, block.capacity() / Float.SIZE_BYTES)
            file.readFully(block.array(), 0, portion * Float.SIZE_BYTES)
            block.asFloatBuffer().get(destination, written, portion)
            written += portion
        }
    }

    private fun flush() {
        if (block.position() > 0) file.write(block.array(), 0, block.position())
        block.clear()
    }

    override fun close() = file.close()

    private companion object {
        const val IO_BLOCK_BYTES = 64 * 1024
    }
}

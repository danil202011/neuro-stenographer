package io.github.danil202011.stenographer.feature.home.presentation.record

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal class RecordingFiles(filesDir: File) {
    private val directory = File(filesDir, "recordings")

    fun createDraft(): File = synchronized(draftLock) {
        check(directory.isDirectory || directory.mkdirs()) { "Не удалось создать папку для записей" }
        val stamp = LocalDateTime.now().format(fileDateFormat)
        File.createTempFile("Запись $stamp-", ".part", directory).also { activeDrafts += it }
    }

    fun publish(draft: File): File = synchronized(draftLock) { publishLocked(draft) }

    fun releaseDraft(draft: File, discard: Boolean) {
        synchronized(draftLock) {
            if (discard) draft.delete()
            activeDrafts -= draft
        }
    }

    fun completed(): List<File> = synchronized(draftLock) {
        directory.listFiles().orEmpty().filter { it.isFile }.mapNotNull { file ->
            when {
                file.extension.equals("wav", ignoreCase = true) && hasWaveHeader(file) -> file
                file.extension == "part" && file !in activeDrafts -> recoverDraft(file)
                else -> null
            }
        }.sortedByDescending { it.lastModified() }
    }

    private fun publishLocked(draft: File): File {
        val preferred = File(directory, "${draft.nameWithoutExtension.substringBeforeLast('-')}.wav")
        val finished = if (preferred.exists()) File(directory, "${draft.nameWithoutExtension}.wav") else preferred
        if (!draft.renameTo(finished)) throw IOException("Не удалось сохранить аудиофайл")
        return finished
    }

    private fun hasWaveHeader(file: File): Boolean = try {
        RandomAccessFile(file, "r").use(RecordingWave::hasAudio)
    } catch (_: IOException) {
        false
    }

    private fun recoverDraft(draft: File): File? = try {
        val repaired = RandomAccessFile(draft, "rw").use(RecordingWave::repairDraft)
        if (repaired) publishLocked(draft) else null
    } catch (_: IOException) {
        null
    }

    private companion object {
        val draftLock = Any()
        val activeDrafts = mutableSetOf<File>()
        val fileDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS")
    }
}

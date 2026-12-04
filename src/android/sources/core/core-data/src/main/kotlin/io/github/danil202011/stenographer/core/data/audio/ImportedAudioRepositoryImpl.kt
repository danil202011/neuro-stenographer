package io.github.danil202011.stenographer.core.data.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.core.domain.repository.ImportedAudio
import io.github.danil202011.stenographer.core.domain.repository.ImportedAudioRepository
import io.github.danil202011.stenographer.core.model.AudioRef
import java.io.File
import java.io.IOException
import java.nio.file.Files

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class ImportedAudioRepositoryImpl(context: Context) : ImportedAudioRepository {
    private val directory = File(context.filesDir, IMPORTS_DIRECTORY)
    private val resolver = context.contentResolver
    private val lock = Any()
    private val activeCopies = mutableSetOf<File>()

    override suspend fun saveCopy(audio: AudioRef): AudioRef = withContext(Dispatchers.IO) {
        val uri = Uri.parse(audio.value)
        val name = safeName(displayName(uri) ?: uri.lastPathSegment)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Не удалось создать папку для импорта")
        }
        val entry = synchronized(lock) {
            Files.createTempDirectory(directory.toPath(), ENTRY_PREFIX).toFile().also { activeCopies += it }
        }
        val draft = File(entry, DRAFT_NAME)
        try {
            copyAudio(uri, draft)
            currentCoroutineContext().ensureActive()
            val saved = File(entry, name)
            if (!draft.renameTo(saved)) throw IOException("Не удалось сохранить аудиофайл")
            AudioRef(Uri.fromFile(saved).toString())
        } finally {
            synchronized(lock) {
                draft.delete()
                // После публикации папка содержит файл и вызов delete её не удалит.
                entry.delete()
                activeCopies -= entry
            }
        }
    }

    override suspend fun entries(): List<ImportedAudio> = withContext(Dispatchers.IO) {
        val entries = synchronized(lock) {
            directory.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(ENTRY_PREFIX) }.onEach {
                if (it !in activeCopies) File(it, DRAFT_NAME).delete()
            }
        }
        entries.asSequence()
            .flatMap { it.listFiles().orEmpty().asSequence() }
            .filter { it.isFile && it.name != DRAFT_NAME }
            .sortedByDescending { it.lastModified() }
            .map { ImportedAudio(AudioRef(Uri.fromFile(it).toString()), it.name) }
            .toList()
    }

    private suspend fun copyAudio(uri: Uri, draft: File) {
        val input = resolver.openInputStream(uri) ?: throw IOException("Не удалось открыть выбранное аудио")
        input.use {
            draft.outputStream().use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                var bytesCopied = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    bytesCopied += count
                }
                if (bytesCopied == 0L) throw IOException("Выбранный аудиофайл пуст")
                output.fd.sync()
            }
        }
    }

    private fun displayName(uri: Uri): String? {
        if (uri.scheme != "content") return null
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun safeName(name: String?): String {
        val cleaned = name.orEmpty().replace(INVALID_FILE_NAME_CHARS, "_").trim(' ', '.')
        return cleaned.take(MAX_NAME_LENGTH).ifBlank { "Импортированное аудио" }
    }

    private companion object {
        const val DRAFT_NAME = ".copying"
        const val ENTRY_PREFIX = "audio-"
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val MAX_NAME_LENGTH = 60
        val INVALID_FILE_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    }
}

internal const val IMPORTS_DIRECTORY = "imported-audio"

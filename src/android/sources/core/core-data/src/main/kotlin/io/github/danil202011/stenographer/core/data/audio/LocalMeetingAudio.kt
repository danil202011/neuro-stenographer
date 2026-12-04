package io.github.danil202011.stenographer.core.data.audio

import android.net.Uri
import io.github.danil202011.stenographer.core.model.AudioRef
import java.io.File

internal class LocalMeetingAudio(filesDir: File) {
    private val recordings = File(filesDir, "recordings")
    private val imports = File(filesDir, IMPORTS_DIRECTORY)

    fun resolve(audio: AudioRef): LocalAudioFile? {
        val uri = Uri.parse(audio.value)
        if (uri.scheme != "file" || !uri.authority.isNullOrEmpty()) return null
        val file = uri.path?.let { File(it).canonicalFile } ?: return null
        if (!file.isFile) return null
        val parent = file.parentFile ?: return null
        return when {
            parent == recordings.canonicalFile && file.extension.equals("wav", ignoreCase = true) ->
                LocalAudioFile(file, "${file.name}.json")
            parent.parentFile == imports.canonicalFile && !file.name.startsWith('.') ->
                LocalAudioFile(file, "import-${parent.name}.json")
            else -> null
        }
    }
}

internal data class LocalAudioFile(val source: File, val archiveName: String)

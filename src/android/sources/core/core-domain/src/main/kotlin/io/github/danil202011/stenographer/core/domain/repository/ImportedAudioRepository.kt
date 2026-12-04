package io.github.danil202011.stenographer.core.domain.repository

import io.github.danil202011.stenographer.core.model.AudioRef

data class ImportedAudio(val audio: AudioRef, val displayName: String)

/** Собственные копии импортированных файлов, доступные после закрытия источника импорта. */
interface ImportedAudioRepository {
    suspend fun saveCopy(audio: AudioRef): AudioRef
    suspend fun entries(): List<ImportedAudio>
}

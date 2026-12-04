package io.github.danil202011.stenographer.feature.home.presentation

import io.github.danil202011.stenographer.core.domain.engine.EngineInfo
import io.github.danil202011.stenographer.core.domain.repository.ImportedAudio
import io.github.danil202011.stenographer.core.model.AudioRef

data class HomeState(
    val engines: List<EngineInfo> = emptyList(),
    val importedAudio: List<ImportedAudio> = emptyList(),
    val deletedAudio: Set<AudioRef> = emptySet(),
    val deletingAudio: AudioRef? = null,
    val importing: Boolean = false,
    val activeAudio: Set<AudioRef> = emptySet(),
)

sealed interface HomeAction {
    /** [uri] == null — пользователь закрыл системный выбор файла. */
    data class AudioPicked(val uri: String?) : HomeAction
    data class DeleteAudio(val audio: AudioRef) : HomeAction
    data object RefreshImports : HomeAction
}

sealed interface HomeEffect {
    data class OpenTranscript(val audio: AudioRef) : HomeEffect
    data class ShowMessage(val message: String) : HomeEffect
}

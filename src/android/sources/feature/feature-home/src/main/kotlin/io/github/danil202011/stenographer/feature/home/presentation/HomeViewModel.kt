package io.github.danil202011.stenographer.feature.home.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import io.github.danil202011.stenographer.common.uikit.udf.UdfViewModel
import io.github.danil202011.stenographer.core.domain.repository.ImportedAudioRepository
import io.github.danil202011.stenographer.core.domain.repository.TranscriptionArchive
import io.github.danil202011.stenographer.core.domain.usecase.GetEnginesStatusUseCase
import io.github.danil202011.stenographer.core.domain.usecase.MeetingTranscriptionQueue
import io.github.danil202011.stenographer.core.model.AudioRef

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding<ViewModel>())
class HomeViewModel(
    getEnginesStatus: GetEnginesStatusUseCase,
    private val imports: ImportedAudioRepository,
    private val transcriptionQueue: MeetingTranscriptionQueue,
    private val archive: TranscriptionArchive,
) : UdfViewModel<HomeState, HomeAction, HomeEffect>(HomeState(engines = getEnginesStatus())) {

    init {
        viewModelScope.launch {
            transcriptionQueue.activeAudio.collect { audio -> updateState { copy(activeAudio = audio) } }
        }
    }

    override fun onAction(action: HomeAction) {
        when (action) {
            is HomeAction.AudioPicked -> action.uri?.let { importAudio(AudioRef(it)) }
            is HomeAction.DeleteAudio -> deleteAudio(action.audio)
            HomeAction.RefreshImports -> viewModelScope.launch { refreshImports() }
        }
    }

    private fun importAudio(audio: AudioRef) {
        if (currentState.importing) return
        updateState { copy(importing = true) }
        viewModelScope.launch {
            try {
                val local = imports.saveCopy(audio)
                refreshImports()
                sendEffect(HomeEffect.OpenTranscript(local))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(HomeEffect.ShowMessage("Не удалось импортировать аудио: ${e.message.orEmpty()}"))
            } finally {
                updateState { copy(importing = false) }
            }
        }
    }

    private fun deleteAudio(audio: AudioRef) {
        if (currentState.deletingAudio != null || audio in transcriptionQueue.activeAudio.value) return
        updateState { copy(deletingAudio = audio) }
        viewModelScope.launch {
            try {
                archive.deleteLocalMeeting(audio)
                updateState { copy(deletedAudio = deletedAudio + audio) }
                refreshImports()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                sendEffect(HomeEffect.ShowMessage("Не удалось удалить запись"))
            } finally {
                updateState { copy(deletingAudio = null) }
            }
        }
    }

    private suspend fun refreshImports() {
        val saved = imports.entries()
        updateState { copy(importedAudio = saved) }
    }
}

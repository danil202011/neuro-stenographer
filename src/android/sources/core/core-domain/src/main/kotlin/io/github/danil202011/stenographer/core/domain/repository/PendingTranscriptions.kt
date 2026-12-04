package io.github.danil202011.stenographer.core.domain.repository

import io.github.danil202011.stenographer.core.model.AudioRef

interface PendingTranscriptions {
    suspend fun entries(): List<AudioRef>
    suspend fun record(audio: AudioRef, attempt: String)
    suspend fun remove(audio: AudioRef, attempt: String)
}

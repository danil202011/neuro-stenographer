package io.github.danil202011.stenographer.feature.home.presentation.record

import io.github.danil202011.stenographer.core.domain.engine.LiveAudioBlock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** Inference must never block the microphone or grow an unbounded queue. */
internal class LiveTranscription {
    private val pending = Channel<LiveAudioBlock>(32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var sequence = 0L

    val audio = pending.receiveAsFlow()

    fun offer(block: ShortArray, count: Int) {
        val samples = FloatArray(count) { index -> block[index] / PCM_SCALE }
        pending.trySend(LiveAudioBlock(sequence++, samples))
    }

    private companion object {
        const val PCM_SCALE = 32768f
    }
}

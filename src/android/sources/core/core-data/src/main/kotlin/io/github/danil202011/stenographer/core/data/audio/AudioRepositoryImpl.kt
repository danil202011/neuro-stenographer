package io.github.danil202011.stenographer.core.data.audio

import android.content.Context
import android.net.Uri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.common.audio.AudioDecoder
import io.github.danil202011.stenographer.common.audio.AudioFileInfoReader
import io.github.danil202011.stenographer.core.domain.repository.AudioRepository
import io.github.danil202011.stenographer.core.model.AudioMetadata
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.core.model.PcmAudio
import io.github.danil202011.stenographer.core.model.PcmSource
import java.io.File

@Inject
@ContributesBinding(AppScope::class)
class AudioRepositoryImpl(
    context: Context,
    private val decoder: AudioDecoder,
    private val infoReader: AudioFileInfoReader,
) : AudioRepository {
    private val pcmCache = File(context.cacheDir, "decoded-pcm")

    override suspend fun metadata(ref: AudioRef): AudioMetadata {
        val info = infoReader.read(Uri.parse(ref.value))
        return AudioMetadata(displayName = info.displayName, durationMs = info.durationMs)
    }

    override suspend fun load(ref: AudioRef): PcmAudio {
        val samples = decoder.decodeToMono(Uri.parse(ref.value), targetSampleRate = PcmAudio.SAMPLE_RATE_16K)
        return PcmAudio(samples, PcmAudio.SAMPLE_RATE_16K)
    }

    override suspend fun <T> withPcm(ref: AudioRef, block: suspend (PcmSource) -> T): T {
        withContext(Dispatchers.IO) { DecodedPcm.prepareCache(pcmCache) }
        val decoded = DecodedPcm(pcmCache, PcmAudio.SAMPLE_RATE_16K)
        try {
            decoder.decodeToMono(Uri.parse(ref.value), PcmAudio.SAMPLE_RATE_16K, decoded)
            val source = withContext(Dispatchers.IO) { decoded.source() }
            return block(source)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { decoded.close() }
        }
    }
}

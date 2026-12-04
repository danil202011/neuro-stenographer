package io.github.danil202011.stenographer.core.data.audio

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.core.domain.repository.PendingTranscriptions
import io.github.danil202011.stenographer.core.model.AudioRef
import java.io.IOException

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class PendingTranscriptionsImpl(context: Context) : PendingTranscriptions {
    private val prefs = context.getSharedPreferences("pending_transcriptions", Context.MODE_PRIVATE)
    private val localAudio = LocalMeetingAudio(context.filesDir)
    private val mutex = Mutex()

    override suspend fun entries(): List<AudioRef> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (available, missing) = prefs.all.keys.map(::AudioRef).partition {
                runCatching { localAudio.resolve(it) != null }.getOrDefault(false)
            }
            if (missing.isNotEmpty()) {
                val editor = prefs.edit()
                missing.forEach { editor.remove(it.value) }
                editor.commit()
            }
            available
        }
    }

    override suspend fun record(audio: AudioRef, attempt: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (localAudio.resolve(audio) != null && !prefs.edit().putString(audio.value, attempt).commit()) {
                    throw IOException("Не удалось сохранить задачу расшифровки")
                }
            }
        }
    }

    override suspend fun remove(audio: AudioRef, attempt: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (prefs.getString(audio.value, null) == attempt) prefs.edit().remove(audio.value).commit()
            }
        }
    }
}

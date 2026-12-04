package io.github.danil202011.stenographer.core.data.export

import android.content.Context
import android.net.Uri
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.danil202011.stenographer.core.domain.repository.TranscriptExporter
import io.github.danil202011.stenographer.core.domain.repository.TranscriptFormat
import io.github.danil202011.stenographer.core.model.DocumentRef
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript
import java.io.IOException

/** Пишет экспорт в файл, который пользователь выбрал в системном диалоге «Сохранить как» (SAF). */
@Inject
@ContributesBinding(AppScope::class)
class TranscriptExporterImpl(
    private val context: Context,
) : TranscriptExporter {

    override suspend fun export(
        transcript: Transcript,
        format: TranscriptFormat,
        destination: DocumentRef,
        speakerNames: Map<SpeakerId, String>,
    ) {
        withContext(Dispatchers.IO) {
            val content = TranscriptFormatter.format(transcript, format, speakerNames)
            val stream = context.contentResolver.openOutputStream(Uri.parse(destination.value), "wt")
                ?: throw IOException("Не удалось открыть файл для записи: ${destination.value}")
            stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        }
    }
}

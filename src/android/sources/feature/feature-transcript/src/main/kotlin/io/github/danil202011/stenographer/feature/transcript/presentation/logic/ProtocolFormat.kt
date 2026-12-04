package io.github.danil202011.stenographer.feature.transcript.presentation.logic

import io.github.danil202011.stenographer.core.model.MeetingProtocol
import io.github.danil202011.stenographer.feature.transcript.presentation.TranscriptPhase
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Дата для подписи «Составлен на устройстве · 8 ноября». */
internal fun protocolDate(): String =
    LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")))

/** Идентификатор говорящего: его отображаемый номер в текущей стенограмме. */
internal fun speakerNumbers(done: TranscriptPhase.Done): Map<String, Int> =
    done.transcript.speakers.mapIndexed { index, id -> id.value to index + 1 }.toMap()

/** Номер говорящего, если исполнитель — «спикер_N» / «speaker_N»; иначе null (прозвучало имя). */
internal fun assigneeSpeakerNumber(assignee: String): Int? =
    Regex("""^(спикер|speaker)[ _]?(\d+)$""", RegexOption.IGNORE_CASE).find(assignee.trim())
        ?.groupValues?.get(2)?.toIntOrNull()

internal fun assigneeDisplayNumber(assignee: String, speakerNumbers: Map<String, Int>): Int? =
    assigneeSpeakerNumber(assignee)?.let { if (speakerNumbers.isEmpty()) it else speakerNumbers["speaker_$it"] }

/** «спикер_2»: имя, которое дал пользователь, или «Спикер 2»; прозвучавшее имя — как есть. */
internal fun assigneeLabel(
    assignee: String,
    names: Map<Int, String> = emptyMap(),
    speakerNumbers: Map<String, Int> = emptyMap(),
): String {
    val original = assigneeSpeakerNumber(assignee) ?: return assignee.trim()
    val number = assigneeDisplayNumber(assignee, speakerNumbers) ?: return "Спикер $original"
    return names[number - 1] ?: "Спикер $number"
}

/** Текст протокола для копирования и «Поделиться». */
internal fun formatProtocol(
    p: MeetingProtocol,
    recordingName: String?,
    names: Map<Int, String> = emptyMap(),
    speakerNumbers: Map<String, Int> = emptyMap(),
): String = buildString {
    appendLine(p.title.ifBlank { "Протокол встречи" })
    recordingName?.let { appendLine("Запись: $it") }
    appendLine()
    appendLine("Краткое содержание")
    appendLine(p.summary)
    if (p.decisions.isNotEmpty()) {
        appendLine()
        appendLine("Решения")
        p.decisions.forEach { appendLine("✓ $it") }
    }
    if (p.tasks.isNotEmpty()) {
        appendLine()
        appendLine("Задачи")
        p.tasks.forEach { t ->
            val meta = listOfNotNull(
                t.assignee?.let { assigneeLabel(it, names, speakerNumbers) },
                t.due?.let { "срок: $it" },
            ).joinToString(", ")
            appendLine("☐ ${t.task}" + if (meta.isNotEmpty()) " — $meta" else "")
        }
    }
    if (p.keyPoints.isNotEmpty()) {
        appendLine()
        appendLine("Ключевые моменты")
        p.keyPoints.forEach { appendLine("• $it") }
    }
    appendLine()
    append("Составлен на устройстве локальной моделью, проверьте формулировки.")
}

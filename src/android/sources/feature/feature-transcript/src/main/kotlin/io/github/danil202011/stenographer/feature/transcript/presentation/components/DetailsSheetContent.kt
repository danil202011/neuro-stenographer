package io.github.danil202011.stenographer.feature.transcript.presentation.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import io.github.danil202011.stenographer.common.uikit.components.badge.StenoSpeakerBadge
import io.github.danil202011.stenographer.common.uikit.components.surface.StenoListRow
import io.github.danil202011.stenographer.common.uikit.components.text.StenoIcon
import io.github.danil202011.stenographer.common.uikit.foundation.icon.StenoIcons
import io.github.danil202011.stenographer.common.uikit.foundation.theme.StenoTheme
import io.github.danil202011.stenographer.feature.transcript.presentation.TranscriptPhase

/** Лист «Ещё»: переход к экспорту и подробная сводка обработки (время по этапам, RTF, предупреждения). */
@Composable
internal fun ColumnScope.DetailsSheetContent(
    done: TranscriptPhase.Done,
    onExport: () -> Unit,
    onProtocol: () -> Unit,
    onRenameSpeaker: (Int) -> Unit,
) {
    StenoListRow(
        title = "Протокол встречи",
        subtitle = "Решения и задачи — локальная модель",
        leading = { StenoIcon(StenoIcons.Protocol, contentDescription = null, tint = StenoTheme.colors.text2) },
        trailing = { StenoIcon(StenoIcons.Chevron, contentDescription = null, tint = StenoTheme.colors.text3) },
        onClick = onProtocol,
    )
    StenoListRow(
        title = "Экспорт",
        subtitle = "JSON, TXT, SRT",
        leading = { StenoIcon(StenoIcons.Share, contentDescription = null, tint = StenoTheme.colors.text2) },
        trailing = { StenoIcon(StenoIcons.Chevron, contentDescription = null, tint = StenoTheme.colors.text3) },
        onClick = onExport,
    )
    // Говорящие: тап — переименовать. Имя видно в репликах и протоколе; в JSON сохраняются идентификаторы speaker_N.
    done.transcript.speakers.indices.forEach { index ->
        StenoListRow(
            title = speakerName(index),
            subtitle = "Переименовать",
            leading = { StenoSpeakerBadge(speakerLabel(index), index) },
            trailing = { StenoIcon(StenoIcons.Edit, contentDescription = null, tint = StenoTheme.colors.text3) },
            onClick = { onRenameSpeaker(index) },
        )
    }
    ProcessingSummary(done, detailed = true)
}

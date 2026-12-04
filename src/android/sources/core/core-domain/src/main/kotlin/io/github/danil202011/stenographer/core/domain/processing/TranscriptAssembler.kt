package io.github.danil202011.stenographer.core.domain.processing

import dev.zacsweers.metro.Inject
import io.github.danil202011.stenographer.core.domain.engine.RecognizedWord
import io.github.danil202011.stenographer.core.domain.engine.SpeakerSegment
import io.github.danil202011.stenographer.core.model.SpeakerId
import io.github.danil202011.stenographer.core.model.Transcript
import io.github.danil202011.stenographer.core.model.Utterance

/**
 * Сводит результат ASR (слова с таймкодами) и диаризации (кто когда говорил) в реплики.
 *
 * 1. Каждому слову назначается говорящий с максимальным перекрытием по времени. Слово в паузе между
 *    сегментами получает ближайший сегмент.
 * 2. Подряд идущие слова одного говорящего склеиваются в реплику. Новая реплика начинается при смене
 *    говорящего или при паузе длиннее [Config.maxPauseInsideUtteranceMs].
 * 3. Говорящие нумеруются `speaker_1`, `speaker_2`, … по первому появлению.
 *
 * Границы реплик берутся из слов, а не из сегментов диаризации: так таймкоды не захватывают тишину.
 */
@Inject
class TranscriptAssembler {

    data class Config(
        val maxPauseInsideUtteranceMs: Long = 1_500,
    )

    fun assemble(
        words: List<RecognizedWord>,
        segments: List<SpeakerSegment>,
        config: Config = Config(),
    ): Transcript {
        val sortedWords = words.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        if (sortedWords.isEmpty()) return Transcript.Empty
        val sortedSegments = segments.sortedBy { it.startMs }
        val nearbySpeakers = NearbySpeakers(sortedSegments)
        val activeSegments = mutableListOf<SpeakerSegment>()
        var nextSegment = 0

        val speakerIds = LinkedHashMap<Int, SpeakerId>()
        val utterances = mutableListOf<Utterance>()
        val group = mutableListOf<RecognizedWord>()
        var groupSpeaker = 0
        var groupEndMs = 0L

        fun flush() {
            if (group.isEmpty()) return
            val id = speakerIds.getOrPut(groupSpeaker) { SpeakerId.of(speakerIds.size + 1) }
            utterances += Utterance(
                speaker = id,
                startMs = group.first().startMs,
                endMs = groupEndMs,
                text = group.joinToString(" ") { it.text.trim() },
            )
            group.clear()
            groupEndMs = 0
        }

        for (word in sortedWords) {
            // Начало слов монотонно, поэтому завершившиеся сегменты больше не нужны для перекрытий.
            activeSegments.removeAll { it.endMs <= word.startMs }
            while (nextSegment < sortedSegments.size && sortedSegments[nextSegment].startMs < word.endMs) {
                val segment = sortedSegments[nextSegment++]
                if (segment.endMs > word.startMs) activeSegments += segment
            }
            val speaker = speakerFor(word, activeSegments, nearbySpeakers)
            if (group.isNotEmpty()) {
                val pause = word.startMs - groupEndMs
                if (speaker != groupSpeaker || pause > config.maxPauseInsideUtteranceMs) flush()
            }
            if (group.isEmpty()) groupSpeaker = speaker
            group += word
            groupEndMs = maxOf(groupEndMs, word.endMs)
        }
        flush()

        return Transcript(utterances)
    }

    private fun speakerFor(
        word: RecognizedWord,
        activeSegments: List<SpeakerSegment>,
        nearbySpeakers: NearbySpeakers,
    ): Int {
        val overlapBySpeaker = HashMap<Int, Long>()
        for (segment in activeSegments) {
            if (segment.startMs >= word.endMs) break
            val overlap = minOf(word.endMs, segment.endMs) - maxOf(word.startMs, segment.startMs)
            if (overlap > 0) overlapBySpeaker.merge(segment.speaker, overlap, Long::plus)
        }
        overlapBySpeaker.maxByOrNull { it.value }?.let { return it.key }

        return nearbySpeakers.speakerAt(word.startMs + (word.endMs - word.startMs) / 2)
    }

    private class NearbySpeakers(private val segments: List<SpeakerSegment>) {
        private val latestEnd = IntArray(segments.size).also { indexes ->
            for (i in 1 until segments.size) {
                val previous = indexes[i - 1]
                indexes[i] = if (segments[i].endMs > segments[previous].endMs) i else previous
            }
        }

        fun speakerAt(timeMs: Long): Int {
            if (segments.isEmpty()) return 0
            val right = firstIndex { segments[it].startMs > timeMs }
            if (right == 0) return segments.first().speaker
            val left = segments[latestEnd[right - 1]]
            if (left.endMs >= timeMs) {
                // Первое перекрытие сохраняет порядок при равенстве расстояний.
                val firstCover = firstIndex { segments[latestEnd[it]].endMs >= timeMs }
                return segments[firstCover].speaker
            }
            val next = segments.getOrNull(right)
            return if (next != null && next.startMs - timeMs < timeMs - left.endMs) next.speaker else left.speaker
        }

        private inline fun firstIndex(predicate: (Int) -> Boolean): Int {
            var start = 0
            var end = segments.size
            while (start < end) {
                val middle = start + (end - start) / 2
                if (predicate(middle)) end = middle else start = middle + 1
            }
            return start
        }
    }
}

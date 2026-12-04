package io.github.danil202011.stenographer.core.domain.processing

import io.github.danil202011.stenographer.core.model.PcmAudio
import io.github.danil202011.stenographer.core.model.PcmSource
import kotlin.math.abs

/** Ищет короткую паузу рядом с вынужденным разрезом длинного участка. */
internal class QuietChunkBoundary(private val audio: PcmSource) {
    fun choose(preferredMs: Long, allowed: LongRange): Long {
        val first = maxOf(allowed.first, preferredMs - SEARCH_RADIUS_MS)
        val last = minOf(allowed.last, preferredMs + SEARCH_RADIUS_MS)
        if (first >= last) return preferredMs

        val origin = (first - ENERGY_HALF_WINDOW_MS).coerceAtLeast(0)
        val end = (last + ENERGY_HALF_WINDOW_MS).coerceAtMost(audio.durationMs)
        val window = audio.slice(origin, end)
        val preferredEnergy = window.energyAt(preferredMs - origin)
        var best = preferredMs
        var bestEnergy = preferredEnergy
        for (candidate in first..last step SEARCH_STEP_MS) {
            val energy = window.energyAt(candidate - origin)
            val closer = abs(candidate - preferredMs) < abs(best - preferredMs)
            if (energy < bestEnergy || (energy == bestEnergy && closer)) {
                bestEnergy = energy
                best = candidate
            }
        }
        return if (bestEnergy < preferredEnergy * QUIET_ENERGY_RATIO) best else preferredMs
    }

    private fun PcmAudio.energyAt(centerMs: Long): Double {
        val from = ((centerMs - ENERGY_HALF_WINDOW_MS) * sampleRate / MS_PER_SECOND).coerceAtLeast(0).toInt()
        val to = ((centerMs + ENERGY_HALF_WINDOW_MS) * sampleRate / MS_PER_SECOND).coerceAtMost(samples.size.toLong())
            .toInt()
        var sum = 0.0
        for (index in from until to) sum += samples[index].toDouble() * samples[index]
        return sum / maxOf(1, to - from)
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val SEARCH_RADIUS_MS = 250L
        const val SEARCH_STEP_MS = 10L
        const val ENERGY_HALF_WINDOW_MS = 15L
        const val QUIET_ENERGY_RATIO = 0.6
    }
}

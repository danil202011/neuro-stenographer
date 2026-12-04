package io.github.danil202011.stenographer.core.llm

import io.github.danil202011.stenographer.common.models.ModelAsset

/** Готовая модель LFM3-1.7B от Liquid AI в формате GGUF. */
internal object LfmModel {
    val ASSET = ModelAsset(fileName = "lfm3-protocol-Q4_K_M.gguf", sizeBytes = 1_099_627_808L)
    const val NAME = "LFM3-1.7B, Q4_K_M"

    const val CONTEXT_TOKENS = 4096
    const val MAX_ANSWER_TOKENS = 1024

    /** Предельный размер фрагмента расшифровки в токенах. */
    const val CHUNK_TOKENS = 2200

    private const val SYSTEM =
        "Ты — секретарь встреч. Работаешь только с переданной расшифровкой: ничего не выдумывай, " +
            "имена и сроки бери только из текста."

    private const val INSTRUCTION =
        "Составь протокол встречи. Верни JSON: {\"title\", \"summary\", \"decisions\": [...], " +
            "\"tasks\": [{\"task\", \"assignee\", \"due\"}], \"key_points\": [...]}."

    fun prompt(transcriptLines: String): String {
        val user = "Расшифровка (спикер_N — анонимные участники, имена в репликах — упоминания людей):\n\n" +
            transcriptLines + "\n\n" + INSTRUCTION
        return "<|startoftext|><|im_start|>system\n$SYSTEM<|im_end|>\n" +
            "<|im_start|>user\n$user<|im_end|>\n" +
            "<|im_start|>assistant\n<think></think>"
    }
}

package io.github.danil202011.stenographer.core.asr

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import io.github.danil202011.stenographer.common.models.ModelAsset
import io.github.danil202011.stenographer.common.models.ModelInstaller
import io.github.danil202011.stenographer.core.domain.engine.EngineInfo
import io.github.danil202011.stenographer.core.domain.engine.EngineKind
import io.github.danil202011.stenographer.core.domain.engine.EngineUnavailableException
import io.github.danil202011.stenographer.core.domain.engine.LiveAudioBlock
import io.github.danil202011.stenographer.core.domain.engine.LiveSpeechRecognizer
import io.github.danil202011.stenographer.core.domain.engine.ModelPack
import io.github.danil202011.stenographer.core.model.PcmAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@Inject
@ContributesBinding(AppScope::class)
class ToneLiveSpeechRecognizer(private val installer: ModelInstaller) : LiveSpeechRecognizer {
    override val info: EngineInfo
        get() = EngineInfo(
            EngineKind.LiveSpeechRecognition, "T-one", "sherpa-onnx (CPU)", installer.isAvailable(ToneAssets.files),
        )

    override suspend fun recognize(
        audio: Flow<LiveAudioBlock>,
        onReady: suspend () -> Unit,
        onText: suspend (String, Boolean) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val (model, tokens) = installer.install(ToneAssets.files)
        val recognizer = try {
            OnlineRecognizer(
                config = OnlineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = PcmAudio.SAMPLE_RATE_16K, featureDim = 80),
                    modelConfig = OnlineModelConfig(
                        toneCtc = OnlineToneCtcModelConfig(model.absolutePath),
                        tokens = tokens.absolutePath,
                        numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 2),
                    ),
                    endpointConfig = EndpointConfig(
                        rule1 = EndpointRule(false, 2.4f, 0f),
                        rule2 = EndpointRule(true, 0.8f, 0f),
                        rule3 = EndpointRule(false, 20f, 20f),
                    ),
                    enableEndpoint = true,
                ),
            )
        } catch (e: LinkageError) {
            throw EngineUnavailableException(EngineKind.LiveSpeechRecognition, "Модуль субтитров недоступен", e)
        }
        try {
            val stream = recognizer.createStream()
            try {
                onReady()
                var next = 0L
                var lastText = ""
                audio.collect { block ->
                    if (block.sequence != next) {
                        if (lastText.isNotEmpty()) onText(lastText, true)
                        recognizer.reset(stream)
                        lastText = ""
                    }
                    next = block.sequence + 1
                    stream.acceptWaveform(block.samples, PcmAudio.SAMPLE_RATE_16K)
                    while (recognizer.isReady(stream)) {
                        currentCoroutineContext().ensureActive()
                        recognizer.decode(stream)
                    }
                    val text = recognizer.getResult(stream).text.trim()
                    if (recognizer.isEndpoint(stream)) {
                        if (text.isNotEmpty()) onText(text, true)
                        recognizer.reset(stream)
                        lastText = ""
                    } else if (text != lastText) {
                        onText(text, false)
                        lastText = text
                    }
                }
            } finally {
                stream.release()
            }
        } finally {
            recognizer.release()
        }
    }
}

private object ToneAssets {
    val files = listOf(
        ModelAsset("t-one/model.onnx", 144_193_702L),
        ModelAsset("t-one/tokens.txt", 202L),
    )
}

@Inject
@ContributesIntoSet(AppScope::class, binding<ModelPack>())
class ToneModelPack(private val installer: ModelInstaller) : ModelPack {
    override val kind = EngineKind.LiveSpeechRecognition
    override val title = "Субтитры во время записи"
    override val sizeBytes get() = ToneAssets.files.sumOf { it.sizeBytes }

    override fun isAvailable() = installer.isAvailable(ToneAssets.files)
    override fun isInstalled() = installer.isInstalled(ToneAssets.files)
    override suspend fun install(onBytesCopied: (Long) -> Unit) {
        installer.install(ToneAssets.files, onBytesCopied)
    }
}

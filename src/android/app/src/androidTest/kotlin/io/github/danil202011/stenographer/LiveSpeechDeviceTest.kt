package io.github.danil202011.stenographer

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.danil202011.stenographer.common.audio.AudioDecoder
import io.github.danil202011.stenographer.common.models.ModelInstaller
import io.github.danil202011.stenographer.core.asr.ToneLiveSpeechRecognizer
import io.github.danil202011.stenographer.core.domain.engine.LiveAudioBlock
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveSpeechDeviceTest {
    @Test
    fun returnsRussianTextBeforeAudioEnds() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val path = InstrumentationRegistry.getArguments().getString("audio")
            ?: File(context.getExternalFilesDir(null), "live-dialog.wav").path
        val file = File(path)
        assumeTrue("Тестовая запись недоступна", file.isFile)
        val samples = AudioDecoder(context).decodeToMono(Uri.fromFile(file), 16_000)
        var sentLastBlock = false
        var sawRussianTextDuringCapture = false
        val recognizer = ToneLiveSpeechRecognizer(ModelInstaller(context))
        withTimeout(60_000) {
            val blocks = flow {
                for ((sequence, offset) in samples.indices.step(1600).withIndex()) {
                    emit(LiveAudioBlock(sequence.toLong(), samples.copyOfRange(offset, minOf(offset + 1600, samples.size))))
                    delay(100)
                }
                sentLastBlock = true
            }
            recognizer.recognize(blocks, onReady = {}) { text, _ ->
                if (!sentLastBlock && text.any { it in '\u0400'..'\u04FF' }) sawRussianTextDuringCapture = true
            }
        }
        assertTrue("Русские субтитры должны появиться до окончания подачи аудио", sawRussianTextDuringCapture)
    }
}

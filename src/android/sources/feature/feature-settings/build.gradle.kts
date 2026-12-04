plugins {
    alias(libs.plugins.steno.android.feature)
}

android {
    namespace = "io.github.danil202011.stenographer.feature.settings"
}

dependencies {
    // PcmAudio из сигнатуры SpeechRecognizer нужен тестовому fake-распознавателю.
    testImplementation(project(":sources:core:core-model"))
}

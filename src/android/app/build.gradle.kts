plugins {
    alias(libs.plugins.steno.android.application)
    alias(libs.plugins.steno.android.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.metro)
}

android {
    namespace = "io.github.danil202011.stenographer"

    defaultConfig {
        applicationId = "io.github.danil202011.stenographer"
        versionCode = 2
        versionName = "0.2.0"
        // arm64 — телефоны и эмулятор на Apple Silicon; x86_64 — стандартный эмулятор на x86-хосте.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // Веса моделей лежат в assets без сжатия: копируются на устройство быстро и без распаковки в память.
    androidResources {
        noCompress += listOf("gguf", "onnx")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    // Composition root видит все слои: здесь Metro собирает граф из @Contributes* всех модулей.
    implementation(projects.sources.common.commonUikit)
    implementation(projects.sources.common.commonAudio)
    implementation(projects.sources.common.commonModels)
    implementation(projects.sources.core.coreModel)
    implementation(projects.sources.core.coreDomain)
    implementation(projects.sources.core.coreData)
    implementation(projects.sources.core.coreAsr)
    implementation(projects.sources.core.coreDiarization)
    implementation(projects.sources.core.coreLlm)
    implementation(projects.sources.feature.featureHome)
    implementation(projects.sources.feature.featureTranscript)
    implementation(projects.sources.feature.featureOnboarding)
    implementation(projects.sources.feature.featureSettings)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.metrox.android)
    implementation(libs.metrox.viewmodel.compose)
}

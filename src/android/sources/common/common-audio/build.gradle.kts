plugins {
    alias(libs.plugins.steno.android.library)
    alias(libs.plugins.metro)
}

android {
    namespace = "io.github.danil202011.stenographer.common.audio"
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
}

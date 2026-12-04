plugins {
    alias(libs.plugins.steno.android.feature)
}

android {
    namespace = "io.github.danil202011.stenographer.feature.home"
}

dependencies {
    implementation(libs.metrox.android)
}

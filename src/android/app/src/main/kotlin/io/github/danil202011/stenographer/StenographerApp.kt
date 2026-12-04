package io.github.danil202011.stenographer

import android.app.Application
import dev.zacsweers.metro.createGraphFactory
import dev.zacsweers.metrox.android.MetroAppComponentProviders
import dev.zacsweers.metrox.android.MetroApplication
import io.github.danil202011.stenographer.di.AppGraph

class StenographerApp : Application(), MetroApplication {

    val appGraph: AppGraph by lazy { createGraphFactory<AppGraph.Factory>().create(this) }

    override val appComponentProviders: MetroAppComponentProviders
        get() = appGraph

    override fun onCreate() {
        super.onCreate()
        appGraph.transcriptionQueue.restorePending()
    }
}

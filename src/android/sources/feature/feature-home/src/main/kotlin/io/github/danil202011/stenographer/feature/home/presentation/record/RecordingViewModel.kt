package io.github.danil202011.stenographer.feature.home.presentation.record

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding<ViewModel>())
class RecordingViewModel(
    private val context: Context,
    private val session: RecordingSession,
) : ViewModel() {
    internal val state = session.state
    internal val events = session.events

    internal fun start() {
        if (!session.requestStart()) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java))
        } catch (_: RuntimeException) {
            session.startFailed()
        }
    }

    internal fun togglePause() = session.togglePause()
    internal fun finish() = session.finish()
}

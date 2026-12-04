package io.github.danil202011.stenographer.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import io.github.danil202011.stenographer.core.model.AudioRef
import io.github.danil202011.stenographer.feature.home.presentation.HomeScreen
import io.github.danil202011.stenographer.feature.home.presentation.record.RecordScreen
import io.github.danil202011.stenographer.feature.onboarding.presentation.OnboardingScreen
import io.github.danil202011.stenographer.feature.settings.presentation.SettingsScreen
import io.github.danil202011.stenographer.feature.transcript.presentation.TranscriptScreen

@Serializable
data object OnboardingRoute : NavKey

@Serializable
data object HomeRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data object RecordRoute : NavKey

@Serializable
data class TranscriptRoute(val audioUri: String) : NavKey

/**
 * Фичи не знают друг о друге: экран отдаёт наружу колбэки, а переходы связывает только :app.
 * ViewModelStore-декоратор даёт каждому экрану в back stack собственные ViewModel.
 * [showOnboarding] — первый запуск: онбординг вместо главной.
 * [initialAudioUri] — запись из другого приложения, которую главная сохранит перед расшифровкой.
 */
@Composable
fun StenographerNavHost(showOnboarding: Boolean, modifier: Modifier = Modifier, initialAudioUri: String? = null) {
    val backStack = rememberNavBackStack(if (showOnboarding) OnboardingRoute else HomeRoute)
    var pendingImport by rememberSaveable { mutableStateOf(initialAudioUri) }
    fun openTranscript(uri: String) {
        val route = TranscriptRoute(uri)
        if (backStack.lastOrNull() != route) backStack.add(route)
    }

    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<OnboardingRoute> {
                OnboardingScreen(
                    onFinished = {
                        backStack.add(HomeRoute)
                        backStack.remove(OnboardingRoute)
                    },
                )
            }
            entry<HomeRoute> {
                HomeScreen(
                    onOpenTranscript = { audio -> openTranscript(audio.value) },
                    onOpenSettings = { backStack.add(SettingsRoute) },
                    onRecord = { backStack.add(RecordRoute) },
                    initialImportUri = pendingImport,
                    onInitialImportHandled = { pendingImport = null },
                )
            }
            entry<RecordRoute> {
                RecordScreen(
                    onBack = { backStack.removeLastOrNull() },
                    onRecorded = { uri ->
                        backStack.removeLastOrNull()
                        openTranscript(uri)
                    },
                )
            }
            entry<SettingsRoute> {
                SettingsScreen(onBack = { backStack.removeLastOrNull() })
            }
            entry<TranscriptRoute> { route ->
                TranscriptScreen(
                    audio = AudioRef(route.audioUri),
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        },
    )
}

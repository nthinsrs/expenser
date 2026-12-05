package app.expenser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.expenser.data.ExpenserRepository
import app.expenser.domain.MonthKey
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

sealed interface Screen {
    data object Month : Screen
    data class Edit(val entryId: String? = null, val presetCategoryId: String? = null) : Screen
    data class CategoryDetail(val rootId: String, val month: MonthKey) : Screen
}

/** A tiny back stack. The month being viewed is kept here so it survives navigation. */
class Navigator {
    private val stack = mutableStateListOf<Screen>(Screen.Month)
    var forward by mutableStateOf(true)
        private set
    var month by mutableStateOf(MonthKey.of(today()))

    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun push(screen: Screen) {
        forward = true
        stack.add(screen)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        forward = false
        stack.removeAt(stack.lastIndex)
        return true
    }
}

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

@Composable
fun App(repository: ExpenserRepository, navigator: Navigator = remember { Navigator() }) {
    LaunchedEffect(Unit) { repository.seedIfNeeded() }
    ExpenserTheme {
        PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            AnimatedContent(
                targetState = navigator.current,
                transitionSpec = {
                    val dir = if (navigator.forward) 1 else -1
                    (slideInHorizontally(tween(320)) { w -> dir * w / 5 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(320)) { w -> -dir * w / 5 } + fadeOut(tween(180)))
                },
                label = "screens",
            ) { screen ->
                when (screen) {
                    Screen.Month -> MonthScreen(
                        repository = repository,
                        month = navigator.month,
                        onMonthChange = { navigator.month = it },
                        onAdd = { navigator.push(Screen.Edit()) },
                        onOpenCategory = { navigator.push(Screen.CategoryDetail(it, navigator.month)) },
                    )
                    is Screen.Edit -> EntryScreen(
                        repository = repository,
                        entryId = screen.entryId,
                        presetCategoryId = screen.presetCategoryId,
                        onDone = { navigator.back() },
                    )
                    is Screen.CategoryDetail -> CategoryScreen(
                        repository = repository,
                        rootId = screen.rootId,
                        month = screen.month,
                        onBack = { navigator.back() },
                        onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                        onAdd = { navigator.push(Screen.Edit(presetCategoryId = screen.rootId)) },
                    )
                }
            }
        }
    }
}

/** True while the on-screen text keyboard is shown (always false on desktop). */
@Composable
expect fun imeVisible(): Boolean

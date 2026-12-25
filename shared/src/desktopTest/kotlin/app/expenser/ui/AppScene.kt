package app.expenser.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.expenser.data.ExpenserRepository
import app.expenser.data.Updater
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/**
 * The whole app, without a window. Everything it does runs between the pictures, on the thread of the test.
 * What [repository] does on the dispatcher that it gets takes [databaseFrames] pictures.
 */
internal class AppScene(
    navigator: Navigator,
    databaseFrames: Int = 0,
    updater: Updater? = null,
    repository: (database: CoroutineDispatcher) -> ExpenserRepository,
) : AutoCloseable {
    private val waiting = ArrayList<Pair<Int, Runnable>>()
    private var count = 0
    private var time = 0L

    private inner class After(val frames: Int) : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) { synchronized(waiting) { waiting += count + frames to block } }
    }

    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private val scene = repository(After(databaseFrames)).let { data ->
        ImageComposeScene(480, 900, coroutineContext = After(0)) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { ExpenserTheme { App(data, navigator, updater = updater) } }
        }
    }

    /** Draws [frames] pictures, [stepMs] apart for the app. [pauseMs] is for what goes by the real clock. */
    fun run(frames: Int, stepMs: Int = 16, pauseMs: Long = 0) = repeat(frames) {
        count++
        while (true) (synchronized(waiting) { waiting.firstOrNull { it.first <= count }?.also(waiting::remove) } ?: break).second.run()
        scene.render(time)
        time += stepMs * 1_000_000L
        if (pauseMs > 0) Thread.sleep(pauseMs)
    }

    /** Another app comes to the front, and this one after it. */
    fun leaveAndReturn() {
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        run(3)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
    }

    fun tap(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Press, at)
        scene.sendPointerEvent(PointerEventType.Release, at)
    }

    override fun close() = scene.close()
}

package app.expenser.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

@Composable
actual fun platformColorScheme(dark: Boolean): ColorScheme? = null

/** Desktop navigates back with the on-screen buttons and the Escape key (handled by the window). */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
actual fun imeVisible(): Boolean = false

package app.expenser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.expenser.data.ExpenserRepository
import app.expenser.data.createAndroidDatabase
import app.expenser.ui.App

class MainActivity : ComponentActivity() {
    private val repository by lazy { ExpenserRepository(createAndroidDatabase(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { App(repository) }
    }
}

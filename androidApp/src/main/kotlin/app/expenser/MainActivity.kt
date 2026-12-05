package app.expenser

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import app.expenser.data.ExpenserRepository
import app.expenser.data.createAndroidDatabase
import app.expenser.ui.App

// FragmentActivity (a ComponentActivity) is required by BiometricPrompt for the app lock.
class MainActivity : FragmentActivity() {
    private val repository by lazy { ExpenserRepository(createAndroidDatabase(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        setContent { App(repository, appVersion = version) }
    }
}

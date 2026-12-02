package dev.serephus.kibo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import dev.serephus.kibo.ui.KiboApp
import dev.serephus.kibo.ui.theme.KiboTheme

class MainActivity : ComponentActivity() {

    private val openSchemeSignal = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(EXTRA_OPEN_SCHEME, false) == true) {
            openSchemeSignal.intValue++
        }
        setContent {
            KiboTheme {
                KiboApp(openSchemeSignal = openSchemeSignal.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SCHEME, false)) {
            openSchemeSignal.intValue++
        }
    }

    companion object {
        const val EXTRA_OPEN_SCHEME = "dev.serephus.kibo.OPEN_SCHEME"
    }
}

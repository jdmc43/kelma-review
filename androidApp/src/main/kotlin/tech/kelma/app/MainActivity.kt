package tech.kelma.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        KelmaAndroidSpeech.install(this)
        // Continue with Apple / Google comes back here (kelma-review://signin).
        ProviderSignInReturn.deliver(intent?.data)

        setContent {
            // The clock and the battery follow the app's own colours: Classic is dark on a phone in light mode too.
            val light = KelmaColorSchemeState.light
            LaunchedEffect(light) {
                val bars = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            App()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ProviderSignInReturn.deliver(intent.data)
    }
}

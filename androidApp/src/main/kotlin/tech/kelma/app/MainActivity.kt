package tech.kelma.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        KelmaAndroidSpeech.install(this)
        // Continue with Apple / Google comes back here (kelma-review://signin).
        ProviderSignInReturn.deliver(intent?.data)

        setContent {
            App()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ProviderSignInReturn.deliver(intent.data)
    }
}

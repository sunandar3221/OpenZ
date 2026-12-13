package org.openz.text

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.openz.text.theme.OpenZTextTheme

class MainActivity : ComponentActivity() {

    private var incomingUri by mutableStateOf<Uri?>(null)
    private var incomingText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        setContent {
            OpenZTextTheme {
                TextEditorApp(initialUri = incomingUri, sharedText = incomingText)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun readIntent(intent: Intent?) {
        if (intent == null) return
        val uri = intent.data ?: intent.getParcelableExtra(Intent.EXTRA_STREAM)
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> incomingUri = uri
            Intent.ACTION_SEND -> {
                if (uri != null) {
                    incomingUri = uri
                } else {
                    incomingText = intent.getStringExtra(Intent.EXTRA_TEXT)
                }
            }
        }
    }
}

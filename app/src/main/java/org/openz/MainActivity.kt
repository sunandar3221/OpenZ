package org.openz

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openz.ui.BrowserViewModel
import org.openz.ui.OpenZApp
import org.openz.ui.theme.OpenZTheme

class MainActivity : ComponentActivity() {

    private val vm: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by vm.ui.collectAsStateWithLifecycle()
            OpenZTheme(themeMode = state.settings.themeMode) {
                OpenZApp(vm)
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        vm.onAppPaused()
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPrivilege()
        vm.onAppResumed()
    }

    /** Handles "open with OpenZ" handovers: content:// from SAF/other apps and file:// paths. */
    @Suppress("DEPRECATION")
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_SEND) return
        if (intent.getBooleanExtra("openz_handled", false)) return
        val uri: Uri? = intent.data
            ?: intent.getParcelableExtra(Intent.EXTRA_STREAM)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri == null) return
        intent.putExtra("openz_handled", true)
        vm.openUri(uri)
    }
}

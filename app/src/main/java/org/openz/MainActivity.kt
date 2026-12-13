package org.openz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.openz.ui.BrowserViewModel
import org.openz.ui.OpenZApp
import org.openz.ui.theme.OpenZTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: BrowserViewModel = viewModel()
            val state by vm.ui.collectAsStateWithLifecycle()
            OpenZTheme(amoled = state.settings.amoled) {
                OpenZApp(vm)
            }
        }
    }
}

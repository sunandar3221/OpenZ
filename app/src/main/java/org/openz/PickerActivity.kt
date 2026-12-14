package org.openz

import android.app.Activity
import android.content.ClipData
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
import org.openz.ui.PickerConfig
import org.openz.ui.theme.OpenZTheme

class PickerActivity : ComponentActivity() {

    private val vm: BrowserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allowMultiple = intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
        setContent {
            val state by vm.ui.collectAsStateWithLifecycle()
            OpenZTheme(themeMode = state.settings.themeMode) {
                OpenZApp(
                    vm = vm,
                    pickerConfig = PickerConfig(
                        allowMultiple = allowMultiple,
                        onPickUris = { uris -> finishWithUris(uris) },
                        onCancel = {
                            setResult(Activity.RESULT_CANCELED)
                            finish()
                        }
                    )
                )
            }
        }
    }

    private fun finishWithUris(uris: List<Uri>) {
        if (uris.isEmpty()) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        val result = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size == 1) {
            result.data = uris[0]
        } else {
            val clip = ClipData.newRawUri("OpenZ", uris[0])
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            result.clipData = clip
        }
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}

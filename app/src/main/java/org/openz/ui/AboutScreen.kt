package org.openz.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openz.ui.i18n.LocalStrings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val repoUrl = "https://github.com/sunandar3221/OpenZ"
    val accentLight = Color(0xFFB5B0EB)
    val labelColor = Color(0xFF9A9AA6)
    val textColor = Color(0xFFF0F0F4)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF252635),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(s.about, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF1E1E24),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OpenZ 1.11.0", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = textColor)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(s.developer, fontSize = 13.5.sp, color = labelColor, modifier = Modifier.width(120.dp))
                        Text("sunandar3221", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = textColor)
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(s.repository, fontSize = 13.5.sp, color = labelColor, modifier = Modifier.width(120.dp))
                        Text(
                            text = repoUrl,
                            fontSize = 13.5.sp,
                            color = accentLight,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier.clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF1E1E24),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(s.license, fontSize = 13.5.sp, color = labelColor, modifier = Modifier.width(120.dp))
                        Text("GNU General Public License v3.0 (GPL-3.0)", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = textColor)
                    }
                    HorizontalDivider(color = Color(0xFF3A3A44))
                    Spacer(Modifier.height(2.dp))
                    Text(s.licenseExplanation, fontSize = 13.5.sp, color = labelColor, lineHeight = 20.sp)
                }
            }
        }
    }
}

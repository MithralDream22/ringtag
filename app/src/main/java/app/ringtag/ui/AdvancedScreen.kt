package app.ringtag.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ringtag.Prefs
import app.ringtag.sound.SoundRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdvancedScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val repo = remember { SoundRepository(context) }
    val scope = rememberCoroutineScope()

    var sim2 by remember { mutableStateOf(prefs.sim2Enabled) }
    var key by remember { mutableStateOf(prefs.sim2Key) }
    var scan by remember { mutableStateOf<List<Pair<String, String>>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Advanced") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Dual SIM", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Separate SIM 2 ringtone")
                    Text(
                        "Adds a SIM 2 slot to the Sounds screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = sim2, onCheckedChange = { sim2 = it; prefs.sim2Enabled = it })
            }
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; prefs.sim2Key = it },
                label = { Text("SIM 2 settings key") },
                singleLine = true,
                enabled = sim2,
                supportingText = {
                    Text("Honor/Huawei phones normally use “${Prefs.DEFAULT_SIM2_KEY}”. The scan below shows what your phone has; tap a key to use it.")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = {
                scope.launch { scan = withContext(Dispatchers.IO) { repo.scanSoundSettings() } }
            }) { Text("Scan sound-related system settings") }
            scan?.let { list ->
                if (list.isEmpty()) {
                    Text("Nothing found (the system may hide these values from apps).", style = MaterialTheme.typography.bodySmall)
                }
                list.forEach { (name, value) ->
                    ListItem(
                        headlineContent = { Text(name) },
                        supportingContent = {
                            Text(value.ifEmpty { "(empty)" }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        modifier = Modifier.clickable {
                            key = name
                            prefs.sim2Key = name
                        },
                    )
                }
            }

            HorizontalDivider()
            Text("If something is blocked", style = MaterialTheme.typography.titleMedium)
            Text(
                "If the “Modify system settings” screen is missing on your phone, you can grant it from a computer with ADB:",
                style = MaterialTheme.typography.bodyMedium,
            )
            CommandBox("adb shell appops set ${context.packageName} WRITE_SETTINGS allow")
            Text(
                "If MagicOS refuses the SIM 2 ringtone, RingTag shows the exact ADB command for the sound you picked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Monospace command with a copy button. */
@Composable
fun CommandBox(command: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            Text(
                command,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            )
            IconButton(onClick = { clipboard.setText(AnnotatedString(command)) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
            }
        }
    }
}

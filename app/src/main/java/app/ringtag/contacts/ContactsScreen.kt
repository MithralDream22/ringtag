package app.ringtag.contacts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.ringtag.sound.SoundRepository
import app.ringtag.sound.openAppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    refreshKey: Int,
    onPick: (ContactEntry) -> Unit,
    showMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { ContactRepository(context) }
    val sounds = remember { SoundRepository(context) }
    val scope = rememberCoroutineScope()

    var granted by remember { mutableStateOf(repo.hasPermissions()) }
    var reload by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyCustom by rememberSaveable { mutableStateOf(false) }
    var onlyWithPhone by rememberSaveable { mutableStateOf(true) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = repo.hasPermissions() }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result.values.all { it }
    }

    val contacts by produceState<List<ContactEntry>?>(null, granted, reload, refreshKey) {
        value = if (granted) withContext(Dispatchers.IO) { runCatching { repo.load() }.getOrDefault(emptyList()) } else null
    }
    val ringtoneTitles by produceState(emptyMap<String, String>(), contacts) {
        val list = contacts ?: return@produceState
        value = withContext(Dispatchers.IO) {
            list.mapNotNull { it.ringtone }.distinct().associate { it.toString() to sounds.titleOf(it) }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Contact ringtones") }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!granted) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Give a contact its own ringtone. RingTag needs access to your contacts for this.")
                    Button(onClick = { permLauncher.launch(ContactRepository.PERMISSIONS) }) { Text("Allow contacts access") }
                    TextButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search contacts") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, contentDescription = "Clear") } }
                    } else {
                        null
                    },
                    singleLine = true,
                )
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = onlyCustom, onClick = { onlyCustom = !onlyCustom }, label = { Text("Custom ringtone") })
                    FilterChip(selected = onlyWithPhone, onClick = { onlyWithPhone = !onlyWithPhone }, label = { Text("Has phone number") })
                }
                ContactList(
                    contacts = contacts,
                    query = query.trim(),
                    onlyCustom = onlyCustom,
                    onlyWithPhone = onlyWithPhone,
                    ringtoneTitles = ringtoneTitles,
                    onPick = onPick,
                    onReset = { c ->
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { runCatching { repo.setRingtone(c.id, null) }.getOrDefault(false) }
                            showMessage(if (ok) "${c.name} now uses the default ringtone" else "Couldn't update ${c.name}")
                            reload++
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ContactList(
    contacts: List<ContactEntry>?,
    query: String,
    onlyCustom: Boolean,
    onlyWithPhone: Boolean,
    ringtoneTitles: Map<String, String>,
    onPick: (ContactEntry) -> Unit,
    onReset: (ContactEntry) -> Unit,
) {
    if (contacts == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        return
    }
    val shown = contacts.filter {
        (!onlyCustom || it.ringtone != null) &&
            (!onlyWithPhone || it.hasPhone) &&
            (query.isEmpty() || it.name.contains(query, ignoreCase = true))
    }
    if (shown.isEmpty()) {
        Text("No contacts match.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(shown, key = { it.id }) { c ->
            val custom = c.ringtone
            ListItem(
                headlineContent = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(
                        if (custom == null) "Default ringtone"
                        else "\u266A " + (ringtoneTitles[custom.toString()] ?: "Custom ringtone"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (custom == null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    )
                },
                leadingContent = { Initials(c.name) },
                trailingContent = if (custom != null) {
                    {
                        IconButton(onClick = { onReset(c) }) {
                            Icon(Icons.Default.Clear, contentDescription = "Reset to default")
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.clickable { onPick(c) },
            )
        }
    }
}

@Composable
private fun Initials(name: String) {
    val letters = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(letters, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall)
    }
}

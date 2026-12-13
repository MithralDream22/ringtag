package app.ringtag.sound

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Choice {
    data object Silent : Choice
    data object Default : Choice
    data class Sound(val uri: Uri) : Choice
}

/**
 * Full-screen sound picker used both inside the app and as the system-wide
 * RINGTONE_PICKER replacement.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SoundChooser(
    title: String,
    type: Int,
    initial: Uri?,
    showSilent: Boolean,
    showDefault: Boolean,
    defaultUri: Uri?,
    defaultLabel: String,
    onCancel: () -> Unit,
    onConfirm: (Choice) -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { SoundRepository(context) }
    val preview = remember { SoundPreview(context) }
    DisposableEffect(Unit) { onDispose { preview.stop() } }
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember {
        mutableStateOf(
            when {
                initial == null -> if (showSilent) Choice.Silent else null
                showDefault && defaultUri != null && initial.plain() == defaultUri.plain() -> Choice.Default
                else -> Choice.Sound(initial)
            }
        )
    }
    var reload by remember { mutableIntStateOf(0) }
    var hasAudio by remember { mutableStateOf(repo.hasAudioPermission()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val sounds by produceState<List<SoundItem>?>(null, reload, hasAudio) {
        value = withContext(Dispatchers.IO) { repo.soundsFor(type) }
    }
    val library by produceState<List<AudioFile>?>(null, reload, hasAudio) {
        value = if (hasAudio) {
            withContext(Dispatchers.IO) { runCatching { repo.allAudio() }.getOrDefault(emptyList()) }
        } else {
            emptyList()
        }
    }
    val initialTitle by produceState<String?>(null) {
        if (initial != null) value = withContext(Dispatchers.IO) { repo.titleOf(initial) }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasAudio = granted
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            error = null
            scope.launch {
                try {
                    val newUri = withContext(Dispatchers.IO) { repo.importSound(uri, type) }
                    selected = Choice.Sound(newUri)
                    tab = 0
                    reload++
                } catch (e: Exception) {
                    error = "Couldn't add that file: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val q = query.trim()
    val shownSounds = remember(sounds, q) {
        sounds.orEmpty().filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }
    }
    val shownLibrary = remember(library, q) {
        library.orEmpty().filter {
            q.isEmpty() || it.title.contains(q, true) || it.artist.contains(q, true) ||
                it.album.contains(q, true) || it.displayName.contains(q, true)
        }
    }

    val currentSel = selected as? Choice.Sound
    val selTitle: String = when (val s = selected) {
        null -> "Nothing selected"
        Choice.Silent -> "Silent"
        Choice.Default -> defaultLabel
        is Choice.Sound -> sounds?.firstOrNull { it.uri.plain() == s.uri.plain() }?.title
            ?: library?.firstOrNull { it.uri.plain() == s.uri.plain() }?.title
            ?: (if (initial != null && initial.plain() == s.uri.plain()) initialTitle else null)
            ?: "Selected sound"
    }
    val selectedOutsideList = currentSel != null &&
        sounds?.none { it.uri.plain() == currentSel.uri.plain() } == true

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { preview.stop(); onCancel() }) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("audio/*", "application/ogg")) },
                        enabled = !busy,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add file")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        selTitle,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = {
                            preview.stop()
                            selected?.let(onConfirm)
                        },
                        enabled = selected != null && !busy,
                    ) { Text("Use") }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(typeLabel(type)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("All audio files") })
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, contentDescription = "Clear") } }
                } else {
                    null
                },
                singleLine = true,
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (tab == 0) {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (showDefault) {
                        item(key = "__default") {
                            ChoiceRow(defaultLabel, "Follows the system setting", selected == Choice.Default, false) {
                                preview.stop()
                                selected = Choice.Default
                            }
                        }
                    }
                    if (showSilent) {
                        item(key = "__silent") {
                            ChoiceRow("Silent", null, selected == Choice.Silent, false) {
                                preview.stop()
                                selected = Choice.Silent
                            }
                        }
                    }
                    if (currentSel != null && selectedOutsideList) {
                        item(key = "__current") {
                            ChoiceRow(selTitle, "Currently selected", true, preview.playing?.plain() == currentSel.uri.plain()) {
                                preview.toggle(currentSel.uri)
                            }
                        }
                    }
                    if (sounds == null) {
                        item(key = "__loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
                    }
                    items(shownSounds, key = { it.uri.toString() }) { s ->
                        ChoiceRow(
                            s.title,
                            listOf(s.subtitle, formatDuration(s.durationMs)).filter { it.isNotEmpty() }.joinToString(" · "),
                            (selected as? Choice.Sound)?.uri?.plain() == s.uri.plain(),
                            preview.playing == s.uri,
                        ) {
                            selected = Choice.Sound(s.uri)
                            preview.toggle(s.uri)
                        }
                    }
                }
            } else if (!hasAudio) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("To use any song or audio file, RingTag needs access to your audio files.")
                    Button(onClick = { permLauncher.launch(AUDIO_PERMISSION) }) { Text("Allow access") }
                    TextButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (library == null) {
                        item(key = "__loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
                    }
                    items(shownLibrary, key = { it.id }) { f ->
                        ChoiceRow(
                            f.title,
                            listOf(f.artist, f.folder, formatDuration(f.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                            (selected as? Choice.Sound)?.uri?.plain() == f.uri.plain(),
                            preview.playing == f.uri,
                        ) {
                            selected = Choice.Sound(f.uri)
                            preview.toggle(f.uri)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (!subtitle.isNullOrEmpty()) {
            { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        trailingContent = if (playing) {
            { Icon(Icons.Default.GraphicEq, contentDescription = "Playing", tint = MaterialTheme.colorScheme.primary) }
        } else {
            null
        },
        colors = if (selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

fun typeLabel(type: Int): String = when {
    (type and RingtoneManager.TYPE_RINGTONE) != 0 -> "Ringtones"
    (type and RingtoneManager.TYPE_NOTIFICATION) != 0 -> "Notification sounds"
    (type and RingtoneManager.TYPE_ALARM) != 0 -> "Alarm sounds"
    else -> "Sounds"
}

fun formatDuration(ms: Long): String =
    if (ms <= 0) "" else "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

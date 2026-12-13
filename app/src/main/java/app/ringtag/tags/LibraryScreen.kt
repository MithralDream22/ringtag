package app.ringtag.tags

import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.ringtag.sound.AUDIO_PERMISSION
import app.ringtag.sound.AudioFile
import app.ringtag.sound.openAppSettings

private data class Group(val key: String, val title: String, val subtitle: String, val files: List<AudioFile>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: TagViewModel) {
    val context = LocalContext.current
    fun hasPermission() = context.checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(hasPermission()) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasPermission() }
    LaunchedEffect(granted) { if (granted && !vm.loadedOnce) vm.load() }

    val selectionMode = vm.selection.isNotEmpty()
    BackHandler(enabled = selectionMode) { vm.clearSelection() }

    val q = vm.query.trim()
    val files = vm.files
    val filtered = remember(files, q) {
        if (q.isEmpty()) files
        else files.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) ||
                it.albumArtist.contains(q, true) || it.displayName.contains(q, true) || it.folder.contains(q, true)
        }
    }
    val mode = vm.group
    val groups = remember(filtered, mode) { groupFiles(filtered, mode) }
    var expanded by remember { mutableStateOf(setOf<String>()) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("${vm.selection.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { vm.clearSelection() }) { Icon(Icons.Default.Close, contentDescription = "Clear selection") }
                    },
                    actions = {
                        IconButton(onClick = { vm.selectAll(filtered.map { it.id }) }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all shown")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Tags") },
                    actions = {
                        IconButton(onClick = { vm.load() }, enabled = granted) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (selectionMode) {
                ExtendedFloatingActionButton(
                    onClick = { vm.openEditor(vm.files.filter { it.id in vm.selection }) },
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    text = { Text("Edit ${vm.selection.size}") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!granted) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Edit title, artist, album, artwork and more. RingTag needs access to your audio files for this.")
                    Button(onClick = { permLauncher.launch(AUDIO_PERMISSION) }) { Text("Allow access") }
                    TextButton(onClick = { openAppSettings(context) }) { Text("Open app settings") }
                }
            } else {
                OutlinedTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search title, artist, album, folder") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (vm.query.isNotEmpty()) {
                        { IconButton(onClick = { vm.query = "" }) { Icon(Icons.Default.Clear, contentDescription = "Clear") } }
                    } else {
                        null
                    },
                    singleLine = true,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    GroupMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { vm.group = m },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = GroupMode.entries.size),
                        ) { Text(m.label, maxLines = 1) }
                    }
                }
                if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                Text(
                    if (selectionMode) "Tap to add or remove · long-press a group to select all of it"
                    else if (mode == GroupMode.SONGS) "${filtered.size} files · tap to edit · long-press to select several"
                    else "${groups.size} ${mode.label.lowercase()} · tap one to edit all its tracks · long-press to select",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    if (mode == GroupMode.SONGS) {
                        items(filtered, key = { it.id }) { f ->
                            FileRow(
                                f = f,
                                selected = f.id in vm.selection,
                                selectionMode = selectionMode,
                                indent = false,
                                onClick = { if (selectionMode) vm.toggle(f.id) else vm.openEditor(listOf(f)) },
                                onLongClick = { vm.toggle(f.id) },
                            )
                        }
                    } else {
                        groups.forEach { g ->
                            val isExpanded = g.key in expanded
                            item(key = "g:" + g.key) {
                                val count = g.files.count { it.id in vm.selection }
                                val state = when (count) {
                                    0 -> ToggleableState.Off
                                    g.files.size -> ToggleableState.On
                                    else -> ToggleableState.Indeterminate
                                }
                                GroupRow(
                                    g = g,
                                    icon = when (mode) {
                                        GroupMode.ARTISTS -> Icons.Default.Person
                                        GroupMode.FOLDERS -> Icons.Default.Folder
                                        else -> Icons.Default.Album
                                    },
                                    expanded = isExpanded,
                                    selectionMode = selectionMode,
                                    state = state,
                                    onClick = {
                                        if (selectionMode) vm.toggleAll(g.files.map { it.id }) else vm.openEditor(g.files)
                                    },
                                    onLongClick = { vm.toggleAll(g.files.map { it.id }) },
                                    onExpand = { expanded = if (isExpanded) expanded - g.key else expanded + g.key },
                                )
                            }
                            if (isExpanded) {
                                items(g.files, key = { "f:" + g.key + ":" + it.id }) { f ->
                                    FileRow(
                                        f = f,
                                        selected = f.id in vm.selection,
                                        selectionMode = selectionMode,
                                        indent = true,
                                        onClick = { if (selectionMode) vm.toggle(f.id) else vm.openEditor(listOf(f)) },
                                        onLongClick = { vm.toggle(f.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupRow(
    g: Group,
    icon: ImageVector,
    expanded: Boolean,
    selectionMode: Boolean,
    state: ToggleableState,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onExpand: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium) },
        supportingContent = { Text(g.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            if (selectionMode) TriStateCheckbox(state = state, onClick = onLongClick)
            else Icon(icon, contentDescription = null)
        },
        trailingContent = {
            IconButton(onClick = onExpand) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Hide tracks" else "Show tracks",
                )
            }
        },
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    f: AudioFile,
    selected: Boolean,
    selectionMode: Boolean,
    indent: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val supported = TagEngine.isSupported(f)
    ListItem(
        headlineContent = { Text(f.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                listOf(f.artist, f.album).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { f.displayName },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = {
            when {
                selectionMode -> Checkbox(checked = selected, onCheckedChange = null)
                indent && f.track > 0 -> Text(
                    f.track.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(24.dp),
                )
                else -> Icon(Icons.Default.MusicNote, contentDescription = null)
            }
        },
        trailingContent = {
            Text(
                f.extension.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (supported) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        },
        colors = if (selected) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            ListItemDefaults.colors()
        },
        modifier = Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = if (indent) 16.dp else 0.dp),
    )
}

private fun groupFiles(files: List<AudioFile>, mode: GroupMode): List<Group> {
    if (mode == GroupMode.SONGS) return emptyList()

    fun keyOf(f: AudioFile): String = when (mode) {
        GroupMode.ALBUMS -> f.album
        GroupMode.ARTISTS -> f.artist
        else -> f.folder
    }

    val order = compareBy<AudioFile>({ it.disc }, { it.track }, { it.displayName.lowercase() })
    return files.groupBy { keyOf(it) }.map { (key, list) ->
        val title = key.ifBlank {
            when (mode) {
                GroupMode.ALBUMS -> "(no album)"
                GroupMode.ARTISTS -> "(no artist)"
                else -> "(top level)"
            }
        }
        val subtitle = when (mode) {
            GroupMode.ALBUMS -> {
                val artists = list.map { it.albumArtist.ifBlank { it.artist } }.filter { it.isNotBlank() }.distinct()
                val who = when (artists.size) {
                    0 -> "Unknown artist"
                    1 -> artists[0]
                    else -> "Various artists"
                }
                "$who · ${list.size} tracks"
            }
            GroupMode.ARTISTS -> {
                val albums = list.map { it.album }.filter { it.isNotBlank() }.distinct().size
                "$albums album(s) · ${list.size} tracks"
            }
            else -> "${list.size} files"
        }
        Group(key, title, subtitle, list.sortedWith(order))
    }.sortedBy { it.title.lowercase() }
}

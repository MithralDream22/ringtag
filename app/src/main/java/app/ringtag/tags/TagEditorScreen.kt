package app.ringtag.tags

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ringtag.Prefs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagEditorScreen(vm: TagViewModel, st: TagEditorState) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showFilenameTool by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }

    val leave: () -> Unit = {
        if (st.dirty) {
            confirmDiscard = true
        } else {
            vm.closeEditor()
        }
    }
    BackHandler(enabled = !st.saving) { leave() }

    val writeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            vm.save()
        } else {
            vm.message = "Write access wasn't granted, nothing was changed"
        }
    }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setArtwork(uri)
    }

    val startSave: () -> Unit = {
        if (!st.dirty) {
            vm.message = "No changes to save"
        } else {
            try {
                writeLauncher.launch(IntentSenderRequest.Builder(vm.writeRequest(st)).build())
            } catch (e: Exception) {
                vm.message = "Couldn't ask for write access: ${e.message}"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Edit tags")
                        Text(
                            if (st.isBatch) "${st.targets.size} files" else st.targets.first().displayName,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = leave, enabled = !st.saving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = startSave, enabled = st.loaded && !st.saving) { Text("Save") }
                },
            )
        },
        bottomBar = {
            if (st.saving) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        Text("Saving…", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
    ) { padding ->
        if (!st.loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                st.loadError?.let { err ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Some files couldn't be read", style = MaterialTheme.typography.titleSmall)
                            Text(err, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                ArtworkRow(
                    st = st,
                    onPick = { imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                )

                if (st.isBatch) {
                    Row(
                        Modifier.fillMaxWidth().clickable { showFiles = !showFiles }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Editing ${st.targets.size} files — empty fields marked “various” keep each file's own value",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(if (showFiles) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = "Show files")
                    }
                    if (showFiles) {
                        Column {
                            st.targets.forEach { f ->
                                val track = st.perFile[f.id]?.get(TagKey.TRACK)
                                Text(
                                    (if (track != null) "$track. " else "") + f.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { st.numberTracks() },
                        label = { Text(if (st.isBatch) "Number tracks 1–${st.targets.size}" else "Track 1 of 1") },
                        leadingIcon = { Icon(Icons.Default.FormatListNumbered, contentDescription = null) },
                    )
                    AssistChip(
                        onClick = { showFilenameTool = true },
                        label = { Text("From filename") },
                        leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) },
                    )
                    AssistChip(
                        onClick = { st.capitalize() },
                        label = { Text("Capitalize") },
                        leadingIcon = { Icon(Icons.Default.TextFields, contentDescription = null) },
                    )
                }

                FieldInput(st, TagKey.TITLE)
                FieldInput(st, TagKey.ARTIST)
                FieldInput(st, TagKey.ALBUM)
                FieldInput(st, TagKey.ALBUM_ARTIST)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldInput(st, TagKey.GENRE, Modifier.weight(2f))
                    FieldInput(st, TagKey.YEAR, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldInput(st, TagKey.TRACK, Modifier.weight(1f))
                    FieldInput(st, TagKey.TRACK_TOTAL, Modifier.weight(1f))
                    FieldInput(st, TagKey.DISC, Modifier.weight(1f))
                    FieldInput(st, TagKey.DISC_TOTAL, Modifier.weight(1f))
                }
                FieldInput(st, TagKey.COMPOSER)
                FieldInput(st, TagKey.COMMENT, singleLine = false)

                Button(
                    onClick = startSave,
                    enabled = !st.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (st.isBatch) "Save ${st.targets.size} files" else "Save") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits haven't been saved.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; vm.closeEditor() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") }
            },
        )
    }

    if (st.saveErrors.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { st.saveErrors = emptyList() },
            title = { Text("Some files weren't saved") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    st.saveErrors.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 6.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { st.saveErrors = emptyList() }) { Text("OK") } },
        )
    }

    if (showFilenameTool) {
        FilenameDialog(
            st = st,
            initialPattern = prefs.filenamePattern,
            onDismiss = { showFilenameTool = false },
            onApply = { pattern, results ->
                prefs.filenamePattern = pattern
                st.applyParsed(results)
                showFilenameTool = false
            },
        )
    }
}

@Composable
private fun ArtworkRow(st: TagEditorState, onPick: () -> Unit) {
    val image = when (st.artwork) {
        is ArtworkChange.Replace -> st.newArtPreview
        ArtworkChange.Remove -> null
        ArtworkChange.Keep -> st.artPreview
    }
    val status = when (st.artwork) {
        is ArtworkChange.Replace -> if (st.isBatch) "New artwork for all ${st.targets.size} files" else "New artwork"
        ArtworkChange.Remove -> "Artwork will be removed"
        ArtworkChange.Keep -> when {
            st.artMixed -> "Some files have artwork, some don't"
            st.anyArtwork -> if (st.isBatch) "Embedded artwork (first file shown)" else "Embedded artwork"
            else -> "No artwork"
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(
            Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = !st.saving, onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) {
                Image(image, contentDescription = "Artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Row {
                TextButton(onClick = onPick, enabled = !st.saving, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Choose image")
                }
                if (st.artwork != ArtworkChange.Keep) {
                    TextButton(
                        onClick = { st.artwork = ArtworkChange.Keep; st.newArtPreview = null },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("Undo") }
                } else if (st.anyArtwork) {
                    TextButton(
                        onClick = { st.artwork = ArtworkChange.Remove; st.newArtPreview = null },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
private fun FieldInput(
    st: TagEditorState,
    key: TagKey,
    modifier: Modifier = Modifier.fillMaxWidth(),
    singleLine: Boolean = true,
) {
    val fe = st.fields.getValue(key)
    val perFile = key in st.perFileKeys
    val changed = !perFile && fe.change() != null
    var focused by remember { mutableStateOf(false) }

    val label = when {
        perFile -> "${key.label} (per file)"
        fe.mixed && fe.clearAll -> "${key.label} (clear all)"
        fe.mixed && fe.text.isEmpty() -> "${key.label} (various)"
        else -> key.label
    }

    val trailing: (@Composable () -> Unit)? = when {
        perFile -> {
            { IconButton(onClick = { st.clearPerFile(key) }) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo per-file values") } }
        }
        key.numeric -> null
        changed -> {
            { IconButton(onClick = { fe.revert() }) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo") } }
        }
        fe.mixed && fe.text.isEmpty() && !fe.clearAll -> {
            { IconButton(onClick = { fe.clearAll = true }) { Icon(Icons.Default.DeleteSweep, contentDescription = "Clear in every file") } }
        }
        fe.text.isNotEmpty() -> {
            { IconButton(onClick = { fe.text = "" }) { Icon(Icons.Default.Clear, contentDescription = "Clear") } }
        }
        else -> null
    }

    Column(modifier) {
        OutlinedTextField(
            value = if (perFile) "" else fe.text,
            onValueChange = {
                fe.text = it
                if (it.isNotEmpty()) fe.clearAll = false
            },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            enabled = !perFile && !st.saving,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 2,
            keyboardOptions = KeyboardOptions(
                capitalization = if (key.numeric) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                keyboardType = if (key.numeric) KeyboardType.Number else KeyboardType.Text,
                imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
            ),
            trailingIcon = trailing,
            colors = if (changed) {
                OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = MaterialTheme.colorScheme.primary,
                )
            } else {
                OutlinedTextFieldDefaults.colors()
            },
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        if (focused && !perFile) {
            val all = st.suggestions[key].orEmpty()
            if (all.isNotEmpty()) {
                val text = fe.text.trim()
                val matches = remember(all, text) {
                    all.asSequence()
                        .filter { text.isEmpty() || (it.contains(text, ignoreCase = true) && !it.equals(text, ignoreCase = true)) }
                        .take(12)
                        .toList()
                }
                if (matches.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(matches) { s ->
                            SuggestionChip(
                                onClick = { fe.text = s; fe.clearAll = false },
                                label = { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilenameDialog(
    st: TagEditorState,
    initialPattern: String,
    onDismiss: () -> Unit,
    onApply: (String, Map<Long, Map<TagKey, String>>) -> Unit,
) {
    var pattern by remember { mutableStateOf(initialPattern) }
    val results = remember(pattern) {
        st.targets.associate { f -> f.id to FilenamePattern.parse(pattern, f.displayName) }
    }
    val usable = results.filterValues { !it.isNullOrEmpty() }.mapValues { it.value.orEmpty() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tags from filename") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("Pattern") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilenamePattern.TOKENS.forEach { token ->
                        SuggestionChip(onClick = { pattern += token }, label = { Text(token) })
                    }
                    SuggestionChip(onClick = { pattern = "" }, label = { Text("clear") })
                }
                Text(
                    "Example: “%track% - %artist% - %title%” reads “03 - Muse - Uprising.mp3”. Use %skip% for parts to ignore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("${usable.size} of ${st.targets.size} file(s) match", style = MaterialTheme.typography.titleSmall)
                st.targets.take(8).forEach { f ->
                    val r = results[f.id]
                    Column {
                        Text(f.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                r == null -> "doesn't match"
                                r.isEmpty() -> "no fields"
                                else -> r.entries.joinToString(" · ") { "${it.key.label}: ${it.value}" }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.isNullOrEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (st.targets.size > 8) {
                    Text("…and ${st.targets.size - 8} more", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(pattern, usable) }, enabled = usable.isNotEmpty()) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

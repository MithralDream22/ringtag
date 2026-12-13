package app.ringtag

import android.media.RingtoneManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.ringtag.contacts.ContactEntry
import app.ringtag.contacts.ContactRepository
import app.ringtag.contacts.ContactsScreen
import app.ringtag.sound.Choice
import app.ringtag.sound.SetResult
import app.ringtag.sound.Slot
import app.ringtag.sound.SoundChooser
import app.ringtag.sound.SoundRepository
import app.ringtag.tags.LibraryScreen
import app.ringtag.tags.TagEditorScreen
import app.ringtag.tags.TagViewModel
import app.ringtag.ui.AdvancedScreen
import app.ringtag.ui.CommandBox
import app.ringtag.ui.RingTagTheme
import app.ringtag.ui.SoundsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RingTagTheme {
                MainScreen()
            }
        }
    }
}

enum class HomeTab(val label: String, val icon: ImageVector) {
    SOUNDS("Sounds", Icons.Default.MusicNote),
    CONTACTS("Contacts", Icons.Default.Contacts),
    TAGS("Tags", Icons.Default.LibraryMusic),
}

private sealed interface Overlay {
    data class SlotPicker(val slot: Slot) : Overlay
    data class ContactPicker(val contact: ContactEntry) : Overlay
    data object Advanced : Overlay
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val repo = remember { SoundRepository(context) }
    val contactRepo = remember { ContactRepository(context) }
    val prefs = remember { Prefs(context) }
    val tagVm: TagViewModel = viewModel()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(HomeTab.SOUNDS) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var adbHelp by remember { mutableStateOf<SetResult.NeedsAdb?>(null) }

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val vmMessage = tagVm.message
    LaunchedEffect(vmMessage) {
        if (vmMessage != null) {
            tagVm.message = null
            showMessage(vmMessage)
        }
    }

    BackHandler(enabled = overlay != null) { overlay = null }

    val editor = tagVm.editor
    Box(Modifier.fillMaxSize()) {
        when (val ov = overlay) {
            is Overlay.SlotPicker -> {
                val current = remember(ov) { repo.currentUri(ov.slot, prefs) }
                SoundChooser(
                    title = ov.slot.label,
                    type = ov.slot.type,
                    initial = current,
                    showSilent = true,
                    showDefault = false,
                    defaultUri = null,
                    defaultLabel = "",
                    onCancel = { overlay = null },
                    onConfirm = { choice ->
                        overlay = null
                        val uri = (choice as? Choice.Sound)?.uri
                        scope.launch {
                            val (result, title) = withContext(Dispatchers.IO) {
                                repo.setDefault(ov.slot, uri, prefs) to repo.titleOf(uri)
                            }
                            when (result) {
                                SetResult.Ok -> showMessage("${ov.slot.label}: $title")
                                is SetResult.Failed -> showMessage("Couldn't set it: ${result.message}")
                                is SetResult.NeedsAdb -> adbHelp = result
                            }
                            refreshKey++
                        }
                    },
                )
            }

            is Overlay.ContactPicker -> {
                val c = ov.contact
                SoundChooser(
                    title = "Ringtone for ${c.name}",
                    type = RingtoneManager.TYPE_RINGTONE,
                    initial = c.ringtone ?: Settings.System.DEFAULT_RINGTONE_URI,
                    showSilent = false,
                    showDefault = true,
                    defaultUri = Settings.System.DEFAULT_RINGTONE_URI,
                    defaultLabel = "Phone's default ringtone",
                    onCancel = { overlay = null },
                    onConfirm = { choice ->
                        overlay = null
                        val uri = (choice as? Choice.Sound)?.uri
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { contactRepo.setRingtone(c.id, uri) }.getOrDefault(false)
                            }
                            showMessage(
                                when {
                                    !ok -> "Couldn't update ${c.name}"
                                    uri == null -> "${c.name} uses the default ringtone"
                                    else -> "Ringtone set for ${c.name}"
                                }
                            )
                            refreshKey++
                        }
                    },
                )
            }

            Overlay.Advanced -> AdvancedScreen(onBack = { overlay = null; refreshKey++ })

            null -> if (editor != null) {
                TagEditorScreen(tagVm, editor)
            } else {
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        NavigationBar {
                            HomeTab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { tab = t },
                                    icon = { Icon(t.icon, contentDescription = null) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        when (tab) {
                            HomeTab.SOUNDS -> SoundsScreen(
                                refreshKey = refreshKey,
                                onPick = { overlay = Overlay.SlotPicker(it) },
                                onAdvanced = { overlay = Overlay.Advanced },
                            )
                            HomeTab.CONTACTS -> ContactsScreen(
                                refreshKey = refreshKey,
                                onPick = { overlay = Overlay.ContactPicker(it) },
                                showMessage = showMessage,
                            )
                            HomeTab.TAGS -> LibraryScreen(tagVm)
                        }
                    }
                }
            }
        }

        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (overlay == null && editor == null) 80.dp else 72.dp),
        )

        adbHelp?.let { help ->
            AlertDialog(
                onDismissRequest = { adbHelp = null },
                title = { Text("SIM 2 ringtone") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(help.message)
                        CommandBox(help.command)
                    }
                },
                confirmButton = { TextButton(onClick = { adbHelp = null }) { Text("OK") } },
            )
        }
    }
}

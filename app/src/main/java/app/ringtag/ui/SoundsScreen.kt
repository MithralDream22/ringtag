package app.ringtag.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.ringtag.Prefs
import app.ringtag.sound.Slot
import app.ringtag.sound.SoundRepository
import app.ringtag.sound.openAppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundsScreen(
    refreshKey: Int,
    onPick: (Slot) -> Unit,
    onAdvanced: () -> Unit,
) {
    val context = LocalContext.current
    val repo = remember { SoundRepository(context) }
    val prefs = remember { Prefs(context) }

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }

    val canWrite = remember(resumeTick) { repo.canWriteSettings() }
    val slots = remember(resumeTick, refreshKey) {
        buildList {
            add(Slot.RINGTONE)
            if (prefs.sim2Enabled) add(Slot.RINGTONE_SIM2)
            add(Slot.NOTIFICATION)
            add(Slot.ALARM)
        }
    }
    val titles by produceState(emptyMap<Slot, String>(), slots, refreshKey, resumeTick) {
        value = withContext(Dispatchers.IO) {
            slots.associateWith { slot ->
                val uri = repo.currentUri(slot, prefs)
                if (slot == Slot.RINGTONE_SIM2 && uri == null) "Not set" else repo.titleOf(uri)
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Sounds") },
                actions = {
                    IconButton(onClick = onAdvanced) { Icon(Icons.Default.Settings, contentDescription = "Advanced") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!canWrite) {
                item(key = "perm") { WritePermissionCard() }
            }
            items(slots, key = { it.name }) { slot ->
                SlotCard(
                    slot = slot,
                    current = titles[slot],
                    enabled = canWrite || slot == Slot.RINGTONE_SIM2,
                    onClick = { onPick(slot) },
                )
            }
            item(key = "tip") {
                Text(
                    "Apps that ask you to choose a sound (Clock, Messages, notification categories in " +
                        "Settings, Contacts) open RingTag's picker too. Tap “Add file” in the picker to use " +
                        "any audio file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun WritePermissionCard() {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("One permission needed", style = MaterialTheme.typography.titleMedium)
            Text(
                "Android only lets apps change the default ringtone, notification and alarm sounds " +
                    "with the “Modify system settings” permission.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { openWriteSettings(context) }) { Text("Grant permission") }
        }
    }
}

@Composable
private fun SlotCard(slot: Slot, current: String?, enabled: Boolean, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(slot.label) },
            supportingContent = { Text(current ?: "…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = { Icon(slotIcon(slot), contentDescription = null) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

private fun slotIcon(slot: Slot): ImageVector = when (slot) {
    Slot.RINGTONE -> Icons.Default.Call
    Slot.RINGTONE_SIM2 -> Icons.Default.SimCard
    Slot.NOTIFICATION -> Icons.Default.Notifications
    Slot.ALARM -> Icons.Default.Alarm
}

fun openWriteSettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        openAppSettings(context)
    }
}

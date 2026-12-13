package app.ringtag

import android.content.ClipData
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import app.ringtag.sound.Choice
import app.ringtag.sound.SoundChooser
import app.ringtag.sound.typeLabel
import app.ringtag.ui.RingTagTheme

/**
 * Handles android.intent.action.RINGTONE_PICKER, so apps that ask the system for a
 * sound (Clock, Messages, notification-channel settings, contacts…) get this picker
 * instead of the OEM one that was removed.
 */
class PickerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val type = intent.getIntExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            .let { if (it == 0 || it == -1) RingtoneManager.TYPE_RINGTONE else it }
        val showDefault = intent.getBooleanExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        val showSilent = intent.getBooleanExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
        val existing: Uri? = IntentCompat.getParcelableExtra(intent, RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri::class.java)
        val defaultUri: Uri? = IntentCompat.getParcelableExtra(intent, RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Uri::class.java)
            ?: RingtoneManager.getDefaultUri(type)
        val title = intent.getCharSequenceExtra(RingtoneManager.EXTRA_RINGTONE_TITLE)?.toString()
            ?: "Choose: ${typeLabel(type).lowercase()}"

        setContent {
            RingTagTheme {
                SoundChooser(
                    title = title,
                    type = type,
                    initial = existing,
                    showSilent = showSilent,
                    showDefault = showDefault && defaultUri != null,
                    defaultUri = defaultUri,
                    defaultLabel = defaultLabel(type),
                    onCancel = {
                        setResult(RESULT_CANCELED)
                        finish()
                    },
                    onConfirm = { choice ->
                        val picked: Uri? = when (choice) {
                            Choice.Silent -> null
                            Choice.Default -> defaultUri
                            is Choice.Sound -> choice.uri
                        }
                        val data = Intent().putExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, picked)
                        if (picked != null && picked.authority == "media") {
                            // Let the calling app read the file we picked.
                            data.clipData = ClipData.newRawUri("sound", picked)
                            data.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        setResult(RESULT_OK, data)
                        finish()
                    },
                )
            }
        }
    }

    private fun defaultLabel(type: Int): String = when {
        (type and RingtoneManager.TYPE_RINGTONE) != 0 -> "Default ringtone"
        (type and RingtoneManager.TYPE_NOTIFICATION) != 0 -> "Default notification sound"
        (type and RingtoneManager.TYPE_ALARM) != 0 -> "Default alarm sound"
        else -> "Default"
    }
}

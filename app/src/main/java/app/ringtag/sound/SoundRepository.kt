package app.ringtag.sound

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import app.ringtag.Prefs
import java.io.IOException

/** A sound that can be picked as ringtone / notification / alarm. */
data class SoundItem(
    val uri: Uri,
    val title: String,
    val subtitle: String,
    val durationMs: Long,
)

/** An audio file from the device's media library. */
data class AudioFile(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val durationMs: Long,
    val displayName: String,
    val folder: String,
    val path: String?,
    val mime: String,
    val track: Int,
    val disc: Int,
    val year: Int,
) {
    val extension: String get() = displayName.substringAfterLast('.', "").lowercase()
}

enum class Slot(val label: String, val type: Int) {
    RINGTONE("Phone ringtone", RingtoneManager.TYPE_RINGTONE),
    RINGTONE_SIM2("Phone ringtone · SIM 2", RingtoneManager.TYPE_RINGTONE),
    NOTIFICATION("Notification sound", RingtoneManager.TYPE_NOTIFICATION),
    ALARM("Default alarm sound", RingtoneManager.TYPE_ALARM),
}

sealed interface SetResult {
    data object Ok : SetResult
    data class Failed(val message: String) : SetResult
    data class NeedsAdb(val message: String, val command: String) : SetResult
}

/** The same content URI without query parameters (title=…, canonical=1). */
fun Uri.plain(): Uri = buildUpon().clearQuery().fragment(null).build()

val AUDIO_PERMISSION: String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

class SoundRepository(context: Context) {
    private val context: Context = context.applicationContext
    private val cr get() = context.contentResolver

    fun canWriteSettings(): Boolean = Settings.System.canWrite(context)

    fun hasAudioPermission(): Boolean =
        context.checkSelfPermission(AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

    // ---------------------------------------------------------------- listing

    /** Sounds flagged as ringtone/notification/alarm (bitmask of RingtoneManager.TYPE_*). */
    fun soundsFor(typeMask: Int): List<SoundItem> {
        val cols = buildList {
            if ((typeMask and RingtoneManager.TYPE_RINGTONE) != 0) add(MediaStore.Audio.Media.IS_RINGTONE)
            if ((typeMask and RingtoneManager.TYPE_NOTIFICATION) != 0) add(MediaStore.Audio.Media.IS_NOTIFICATION)
            if ((typeMask and RingtoneManager.TYPE_ALARM) != 0) add(MediaStore.Audio.Media.IS_ALARM)
            if (isEmpty()) add(MediaStore.Audio.Media.IS_RINGTONE)
        }
        val selection = cols.joinToString(" OR ") { "$it != 0" }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DURATION,
        )
        val volumes = listOf(
            MediaStore.Audio.Media.INTERNAL_CONTENT_URI to "Built-in",
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) to "Added",
        )
        val out = LinkedHashMap<String, SoundItem>()
        for ((collection, label) in volumes) {
            try {
                cr.query(collection, projection, selection, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, c.getLong(0))
                        val title = c.getString(1)?.takeIf { it.isNotBlank() }
                            ?: c.getString(2)?.substringBeforeLast('.')
                            ?: "Untitled"
                        out[uri.toString()] = SoundItem(uri, title, label, c.getLong(3))
                    }
                }
            } catch (_: Exception) {
                // External volume without permission etc. – just skip it.
            }
        }
        return out.values.sortedBy { it.title.lowercase() }
    }

    /** Every audio file on shared storage (music, ringtones, recordings…). */
    fun allAudio(): List<AudioFile> {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
        )
        val out = ArrayList<AudioFile>()
        cr.query(collection, projection, null, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
            val iGenre = c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
            val iDuration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val name = c.getString(iName) ?: continue
                val trackRaw = c.getInt(iTrack)
                out += AudioFile(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = clean(c.getString(iTitle)).ifBlank { name.substringBeforeLast('.') },
                    artist = clean(c.getString(iArtist)),
                    album = clean(c.getString(iAlbum)),
                    albumArtist = clean(c.getString(iAlbumArtist)),
                    genre = clean(c.getString(iGenre)),
                    durationMs = c.getLong(iDuration),
                    displayName = name,
                    folder = c.getString(iRel)?.trimEnd('/') ?: "",
                    path = c.getString(iData),
                    mime = c.getString(iMime) ?: "",
                    track = trackRaw % 1000,
                    disc = trackRaw / 1000,
                    year = c.getInt(iYear),
                )
            }
        }
        return out.sortedBy { it.title.lowercase() }
    }

    private fun clean(s: String?): String =
        if (s == null || s == MediaStore.UNKNOWN_STRING) "" else s

    // ---------------------------------------------------------------- defaults

    fun currentUri(slot: Slot, prefs: Prefs): Uri? = try {
        if (slot == Slot.RINGTONE_SIM2) {
            Settings.System.getString(cr, prefs.sim2Key)?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        } else {
            RingtoneManager.getActualDefaultRingtoneUri(context, slot.type)
        }
    } catch (_: Exception) {
        null
    }

    /** Human-readable name for a sound URI. */
    fun titleOf(uri: Uri?): String {
        if (uri == null) return "Silent"
        when (uri) {
            Settings.System.DEFAULT_RINGTONE_URI -> return "Default ringtone"
            Settings.System.DEFAULT_NOTIFICATION_URI -> return "Default notification sound"
            Settings.System.DEFAULT_ALARM_ALERT_URI -> return "Default alarm sound"
        }
        try {
            uri.getQueryParameter("title")?.takeIf { it.isNotBlank() }?.let { return it }
        } catch (_: Exception) {
        }
        val candidates = listOfNotNull(
            runCatching { cr.uncanonicalize(uri) }.getOrNull(),
            uri.plain(),
            uri,
        ).distinct()
        for (u in candidates) {
            try {
                cr.query(u, arrayOf(MediaStore.MediaColumns.TITLE, MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c ->
                        if (c.moveToFirst()) {
                            val t = c.getString(0)?.takeIf { it.isNotBlank() }
                                ?: c.getString(1)?.substringBeforeLast('.')
                            if (t != null) return t
                        }
                    }
            } catch (_: Exception) {
            }
        }
        return try {
            RingtoneManager.getRingtone(context, uri)?.getTitle(context) ?: "Unknown sound"
        } catch (_: Exception) {
            "Unknown sound"
        }
    }

    fun setDefault(slot: Slot, uri: Uri?, prefs: Prefs): SetResult {
        return try {
            if (slot == Slot.RINGTONE_SIM2) {
                val key = prefs.sim2Key
                val ok = Settings.System.putString(cr, key, uri?.toString())
                val now = runCatching { Settings.System.getString(cr, key) }.getOrNull()
                if (ok && now == uri?.toString()) SetResult.Ok
                else sim2Adb(key, uri, "The system didn't accept the change.")
            } else {
                if (!canWriteSettings()) {
                    return SetResult.Failed("RingTag isn't allowed to modify system settings yet.")
                }
                RingtoneManager.setActualDefaultRingtoneUri(context, slot.type, uri)
                SetResult.Ok
            }
        } catch (e: Exception) {
            if (slot == Slot.RINGTONE_SIM2) {
                sim2Adb(prefs.sim2Key, uri, "MagicOS doesn't let apps write the setting “${prefs.sim2Key}”.")
            } else {
                SetResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun sim2Adb(key: String, uri: Uri?, why: String): SetResult.NeedsAdb {
        val cmd = if (uri == null) {
            "adb shell \"settings delete system $key\""
        } else {
            "adb shell \"settings put system $key '$uri'\""
        }
        return SetResult.NeedsAdb("$why You can set it once from a computer with ADB instead:", cmd)
    }

    /** Sound-related keys in the system settings table – helps find the OEM's SIM 2 key. */
    fun scanSoundSettings(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val interesting = Regex("ring|notif|alarm|sound|sms|mms|message|tone", RegexOption.IGNORE_CASE)
        try {
            cr.query(Settings.System.CONTENT_URI, arrayOf("name", "value"), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    if (interesting.containsMatchIn(name)) out += name to (c.getString(1) ?: "")
                }
            }
        } catch (e: Exception) {
            out += "(error)" to (e.message ?: e.javaClass.simpleName)
        }
        return out.sortedBy { it.first }
    }

    // ---------------------------------------------------------------- import

    /**
     * Copies a picked file into the shared Ringtones / Notifications / Alarms folder so the
     * system can play it, and returns its MediaStore URI.
     */
    fun importSound(src: Uri, type: Int): Uri {
        val name = displayName(src) ?: "sound_${System.currentTimeMillis()}.mp3"
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = audioMime(cr.getType(src), ext)
        val dir = when {
            (type and RingtoneManager.TYPE_NOTIFICATION) != 0 -> Environment.DIRECTORY_NOTIFICATIONS
            (type and RingtoneManager.TYPE_ALARM) != 0 && (type and RingtoneManager.TYPE_RINGTONE) == 0 ->
                Environment.DIRECTORY_ALARMS
            else -> Environment.DIRECTORY_RINGTONES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/")
            put(MediaStore.MediaColumns.TITLE, name.substringBeforeLast('.'))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.Audio.Media.IS_RINGTONE, if (dir == Environment.DIRECTORY_RINGTONES) 1 else 0)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, if (dir == Environment.DIRECTORY_NOTIFICATIONS) 1 else 0)
            put(MediaStore.Audio.Media.IS_ALARM, if (dir == Environment.DIRECTORY_ALARMS) 1 else 0)
            put(MediaStore.Audio.Media.IS_MUSIC, 0)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val dest = cr.insert(collection, values) ?: throw IOException("Couldn't create a file in $dir")
        try {
            val input = cr.openInputStream(src) ?: throw IOException("Couldn't open the picked file")
            input.use { i ->
                val output = cr.openOutputStream(dest) ?: throw IOException("Couldn't write to $dir")
                output.use { o -> i.copyTo(o) }
            }
            cr.update(dest, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { cr.delete(dest, null, null) }
            throw e
        }
        return dest
    }

    private fun displayName(uri: Uri): String? = try {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun audioMime(reported: String?, ext: String): String {
        if (reported != null && reported.startsWith("audio/")) return reported
        val fromExt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (fromExt != null && fromExt.startsWith("audio/")) return fromExt
        return when (ext) {
            "ogg", "oga", "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "wav" -> "audio/x-wav"
            "amr" -> "audio/amr"
            "mid", "midi" -> "audio/midi"
            else -> "audio/mpeg"
        }
    }
}

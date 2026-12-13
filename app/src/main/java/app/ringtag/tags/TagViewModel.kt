package app.ringtag.tags

import android.app.Application
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.ringtag.sound.AudioFile
import app.ringtag.sound.SoundRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.math.roundToInt

enum class GroupMode(val label: String) { SONGS("Songs"), ALBUMS("Albums"), ARTISTS("Artists"), FOLDERS("Folders") }

class TagViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication<Application>()
    private val repo = SoundRepository(app)

    var files by mutableStateOf<List<AudioFile>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadedOnce by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
    var group by mutableStateOf(GroupMode.ALBUMS)
    var selection by mutableStateOf<Set<Long>>(emptySet())
        private set
    var editor by mutableStateOf<TagEditorState?>(null)
        private set

    /** One-shot message for the snackbar. */
    var message by mutableStateOf<String?>(null)

    init {
        TagEngine.clearCache(app)
    }

    fun load() {
        if (loading) return
        loading = true
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { repo.allAudio() }.getOrDefault(emptyList()) }
            files = list
            val ids = list.mapTo(HashSet()) { it.id }
            selection = selection.filterTo(HashSet()) { it in ids }
            loading = false
            loadedOnce = true
        }
    }

    // ------------------------------------------------------------ selection

    fun toggle(id: Long) {
        selection = if (id in selection) selection - id else selection + id
    }

    fun toggleAll(ids: Collection<Long>) {
        selection = if (ids.all { it in selection }) selection - ids.toSet() else selection + ids
    }

    fun selectAll(ids: Collection<Long>) {
        selection = selection + ids
    }

    fun clearSelection() {
        selection = emptySet()
    }

    // ------------------------------------------------------------ editor

    fun openEditor(targets: List<AudioFile>) {
        val editable = targets.filter { TagEngine.isSupported(it) }
        if (editable.isEmpty()) {
            message = "That format can't be edited (supported: ${TagEngine.SUPPORTED.joinToString(", ")})"
            return
        }
        val skipped = targets.size - editable.size
        val sorted = editable.sortedWith(compareBy<AudioFile>({ it.disc }, { it.track }, { it.displayName.lowercase() }))
        val st = TagEditorState(sorted, buildSuggestions(files))
        editor = st
        if (skipped > 0) message = "$skipped file(s) in unsupported formats were left out"
        viewModelScope.launch { st.load(ctx) }
    }

    fun closeEditor() {
        editor = null
    }

    fun writeRequest(st: TagEditorState): IntentSender =
        MediaStore.createWriteRequest(ctx.contentResolver, st.targets.map { it.uri }).intentSender

    fun setArtwork(uri: Uri) {
        val st = editor ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { prepareArtwork(ctx, uri) } }
            result.onSuccess { (change, preview) ->
                st.artwork = change
                st.newArtPreview = preview
            }.onFailure {
                message = "Couldn't use that image: ${it.message}"
            }
        }
    }

    /** Called after the user granted write access. */
    fun save() {
        val st = editor ?: return
        if (st.saving) return
        val plan = st.targets.map { it to st.changesFor(it.id) }
        val art = st.artwork
        st.saving = true
        st.progress = 0f
        viewModelScope.launch {
            val errors = ArrayList<String>()
            val paths = ArrayList<String>()
            var written = 0
            plan.forEachIndexed { i, (file, changes) ->
                if (changes.isNotEmpty() || art != ArtworkChange.Keep) {
                    try {
                        withContext(Dispatchers.IO) { TagEngine.write(ctx, file, changes, art) }
                        written++
                        file.path?.let { paths += it }
                    } catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        errors += "${file.displayName}: ${e.message ?: e.javaClass.simpleName}"
                    }
                }
                st.progress = (i + 1f) / plan.size
            }
            scan(paths)
            st.saving = false
            if (errors.isEmpty()) {
                editor = null
                clearSelection()
                message = "Saved $written file(s)"
            } else {
                st.saveErrors = errors
            }
            load()
        }
    }

    private suspend fun scan(paths: List<String>) {
        if (paths.isEmpty()) return
        withTimeoutOrNull(8000) {
            suspendCancellableCoroutine<Unit> { cont ->
                val left = AtomicInteger(paths.size)
                MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ ->
                    if (left.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- editor state

/** One field in the editor. */
class FieldEdit(val key: TagKey) {
    /** Value shared by all files, or null when the files differ. */
    var original by mutableStateOf<String?>("")
        private set
    var text by mutableStateOf("")
    /** For mixed fields: the user asked to clear the field in every file. */
    var clearAll by mutableStateOf(false)

    val mixed: Boolean get() = original == null

    fun init(common: String?) {
        original = common
        text = common ?: ""
        clearAll = false
    }

    /** Value to apply to every file, or null to leave the field untouched. */
    fun change(): String? = when {
        mixed -> if (text.isNotEmpty()) text else if (clearAll) "" else null
        text != original -> text
        else -> null
    }

    fun revert() {
        text = original ?: ""
        clearAll = false
    }
}

class TagEditorState(
    val targets: List<AudioFile>,
    val suggestions: Map<TagKey, List<String>>,
) {
    val fields: Map<TagKey, FieldEdit> = TagKey.entries.associateWith { FieldEdit(it) }

    /** Values set by tools per file (track numbers, parsed filenames…). */
    val perFile = mutableStateMapOf<Long, Map<TagKey, String>>()

    var loaded by mutableStateOf(false)
    var loadError by mutableStateOf<String?>(null)
    var originals: Map<Long, TrackTags> = emptyMap()
        private set

    var artwork by mutableStateOf<ArtworkChange>(ArtworkChange.Keep)
    var artPreview by mutableStateOf<ImageBitmap?>(null)
    var newArtPreview by mutableStateOf<ImageBitmap?>(null)
    var anyArtwork by mutableStateOf(false)
    var artMixed by mutableStateOf(false)

    var saving by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var saveErrors by mutableStateOf<List<String>>(emptyList())

    val isBatch: Boolean get() = targets.size > 1

    val perFileKeys: Set<TagKey> get() = perFile.values.flatMapTo(HashSet()) { it.keys }

    val dirty: Boolean
        get() = fields.values.any { it.change() != null } || perFile.isNotEmpty() || artwork != ArtworkChange.Keep

    suspend fun load(ctx: Context) {
        val (map, errors) = withContext(Dispatchers.IO) {
            val m = LinkedHashMap<Long, TrackTags>()
            val errs = ArrayList<String>()
            for (f in targets) {
                try {
                    m[f.id] = TagEngine.read(ctx, f)
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    errs += "${f.displayName}: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            m to errs
        }
        originals = map
        for ((key, fe) in fields) {
            val values = map.values.map { it.values[key].orEmpty() }.distinct()
            fe.init(if (values.size <= 1) values.firstOrNull() ?: "" else null)
        }
        val arts = map.values.map { it.hasArtwork }.distinct()
        anyArtwork = arts.contains(true)
        artMixed = arts.size > 1
        artPreview = withContext(Dispatchers.IO) { loadArtPreview(ctx, targets.first().uri) }
        if (errors.isNotEmpty()) loadError = errors.joinToString("\n")
        loaded = true
    }

    /** What a field will be for one file after saving. */
    fun effective(id: Long, key: TagKey): String =
        perFile[id]?.get(key) ?: fields.getValue(key).change() ?: originals[id]?.values?.get(key).orEmpty()

    fun changesFor(id: Long): Map<TagKey, String> {
        val m = LinkedHashMap<TagKey, String>()
        for ((key, fe) in fields) fe.change()?.let { m[key] = it }
        perFile[id]?.let { m.putAll(it) }
        return m
    }

    private fun putPerFile(id: Long, key: TagKey, value: String) {
        perFile[id] = (perFile[id] ?: emptyMap()) + (key to value)
    }

    fun clearPerFile(key: TagKey) {
        for (id in perFile.keys.toList()) {
            val m = perFile[id].orEmpty() - key
            if (m.isEmpty()) perFile.remove(id) else perFile[id] = m
        }
    }

    // ------------------------------------------------------------ tools

    /** Numbers the files 1…N in the order shown and sets the track total. */
    fun numberTracks() {
        if (isBatch) {
            targets.forEachIndexed { i, f -> putPerFile(f.id, TagKey.TRACK, (i + 1).toString()) }
        } else {
            fields.getValue(TagKey.TRACK).text = "1"
        }
        fields.getValue(TagKey.TRACK_TOTAL).text = targets.size.toString()
    }

    fun applyParsed(results: Map<Long, Map<TagKey, String>>) {
        if (!isBatch) {
            results.values.firstOrNull()?.forEach { (k, v) -> fields.getValue(k).text = v }
        } else {
            results.forEach { (id, m) -> m.forEach { (k, v) -> putPerFile(id, k, v) } }
        }
    }

    fun capitalize() {
        val keys = listOf(TagKey.TITLE, TagKey.ARTIST, TagKey.ALBUM, TagKey.ALBUM_ARTIST)
        for (k in keys) {
            val fe = fields.getValue(k)
            if (!isBatch || (!fe.mixed && k !in perFileKeys)) {
                fe.text = titleCase(fe.text)
            } else {
                for (f in targets) {
                    val cur = effective(f.id, k)
                    val tc = titleCase(cur)
                    if (tc != cur) putPerFile(f.id, k, tc)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- helpers

private val SMALL_WORDS = setOf("a", "an", "and", "as", "at", "but", "by", "for", "in", "nor", "of", "on", "or", "the", "to", "vs", "feat", "feat.", "ft.")

fun titleCase(s: String): String {
    val words = s.split(' ')
    return words.mapIndexed { i, w ->
        when {
            w.isEmpty() -> w
            // leave words that already contain capitals alone (AC/DC, McCartney, iPhone)
            w.any { it.isUpperCase() } -> w
            i != 0 && i != words.lastIndex && w in SMALL_WORDS -> w
            else -> w.replaceFirstChar { it.titlecase() }
        }
    }.joinToString(" ")
}

object FilenamePattern {
    val TOKENS = listOf("%artist%", "%title%", "%album%", "%track%", "%albumartist%", "%year%", "%disc%", "%genre%", "%skip%")

    private val keys = mapOf(
        "title" to TagKey.TITLE,
        "artist" to TagKey.ARTIST,
        "album" to TagKey.ALBUM,
        "albumartist" to TagKey.ALBUM_ARTIST,
        "genre" to TagKey.GENRE,
        "year" to TagKey.YEAR,
        "track" to TagKey.TRACK,
        "disc" to TagKey.DISC,
        "composer" to TagKey.COMPOSER,
    )
    private val tokenRegex = Regex("%([a-zA-Z]+)%")

    /** Returns parsed fields, or null when the name doesn't fit the pattern. */
    fun parse(pattern: String, fileName: String): Map<TagKey, String>? {
        if (!tokenRegex.containsMatchIn(pattern)) return null
        val base = fileName.substringBeforeLast('.')
        val regex = StringBuilder("^")
        val groups = ArrayList<TagKey?>()
        val matches = tokenRegex.findAll(pattern).toList()
        var last = 0
        matches.forEachIndexed { idx, m ->
            regex.append(Regex.escape(pattern.substring(last, m.range.first)))
            val key = keys[m.groupValues[1].lowercase()]
            val atEnd = idx == matches.lastIndex && m.range.last == pattern.lastIndex
            regex.append(
                when {
                    key == TagKey.TRACK || key == TagKey.DISC || key == TagKey.YEAR -> "\\s*(\\d+)\\s*"
                    atEnd -> "(.+)"
                    else -> "(.+?)"
                }
            )
            groups += key
            last = m.range.last + 1
        }
        if (last < pattern.length) regex.append(Regex.escape(pattern.substring(last)))
        regex.append("$")
        val match = runCatching { Regex(regex.toString()).find(base) }.getOrNull() ?: return null
        val out = LinkedHashMap<TagKey, String>()
        groups.forEachIndexed { i, key ->
            if (key != null) {
                var v = match.groupValues[i + 1].trim()
                if (key == TagKey.TRACK || key == TagKey.DISC) v = v.trimStart('0').ifEmpty { "0" }
                if (v.isNotEmpty()) out[key] = v
            }
        }
        return out
    }
}

private val COMMON_GENRES = listOf(
    "Pop", "Rock", "Hip-Hop", "Electronic", "Dance", "Jazz", "Classical", "Metal", "R&B", "Soul",
    "Folk", "Country", "Indie", "Alternative", "Soundtrack", "Ambient", "Blues", "Reggae", "Punk", "Podcast",
)

fun buildSuggestions(files: List<AudioFile>): Map<TagKey, List<String>> {
    fun rank(values: List<String>): List<String> =
        values.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }

    val artists = rank(files.map { it.artist } + files.map { it.albumArtist })
    return mapOf(
        TagKey.ARTIST to artists,
        TagKey.ALBUM_ARTIST to artists,
        TagKey.COMPOSER to artists,
        TagKey.ALBUM to rank(files.map { it.album }),
        TagKey.GENRE to (rank(files.map { it.genre }) + COMMON_GENRES).distinctBy { it.lowercase() },
    )
}

fun decodeSampled(bytes: ByteArray, target: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

fun loadArtPreview(ctx: Context, uri: Uri): ImageBitmap? {
    val mmr = MediaMetadataRetriever()
    return try {
        mmr.setDataSource(ctx, uri)
        mmr.embeddedPicture?.let { decodeSampled(it, 400) }?.asImageBitmap()
    } catch (_: Exception) {
        null
    } finally {
        runCatching { mmr.release() }
    }
}

private const val MAX_ART = 1200

/** Loads a picked image, shrinking it to at most 1200 px (JPEG) if it's bigger. */
fun prepareArtwork(ctx: Context, uri: Uri): Pair<ArtworkChange.Replace, ImageBitmap> {
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Can't open the image")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a supported image")
    val mime = bounds.outMimeType ?: "image/jpeg"
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
    val change = if (maxDim <= MAX_ART && (mime == "image/jpeg" || mime == "image/png")) {
        ArtworkChange.Replace(bytes, mime, bounds.outWidth, bounds.outHeight)
    } else {
        var sample = 1
        while (maxDim / (sample * 2) >= MAX_ART) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Can't decode the image")
        val scale = MAX_ART.toFloat() / maxOf(bmp.width, bmp.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).roundToInt().coerceAtLeast(1),
                (bmp.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else {
            bmp
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        ArtworkChange.Replace(out.toByteArray(), "image/jpeg", scaled.width, scaled.height)
    }
    val preview = decodeSampled(change.bytes, 400)?.asImageBitmap() ?: throw IOException("Can't decode the image")
    return change to preview
}

package app.ringtag.tags

import android.content.Context
import android.net.Uri
import android.util.Base64
import app.ringtag.sound.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.ID3V2Version
import org.jaudiotagger.tag.reference.PictureTypes
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentFieldKey
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

enum class TagKey(val label: String, val field: FieldKey, val numeric: Boolean = false) {
    TITLE("Title", FieldKey.TITLE),
    ARTIST("Artist", FieldKey.ARTIST),
    ALBUM("Album", FieldKey.ALBUM),
    ALBUM_ARTIST("Album artist", FieldKey.ALBUM_ARTIST),
    GENRE("Genre", FieldKey.GENRE),
    YEAR("Year", FieldKey.YEAR, numeric = true),
    TRACK("Track", FieldKey.TRACK, numeric = true),
    TRACK_TOTAL("of", FieldKey.TRACK_TOTAL, numeric = true),
    DISC("Disc", FieldKey.DISC_NO, numeric = true),
    DISC_TOTAL("of", FieldKey.DISC_TOTAL, numeric = true),
    COMPOSER("Composer", FieldKey.COMPOSER),
    COMMENT("Comment", FieldKey.COMMENT),
}

sealed interface ArtworkChange {
    data object Keep : ArtworkChange
    data object Remove : ArtworkChange
    class Replace(val bytes: ByteArray, val mime: String, val width: Int, val height: Int) : ArtworkChange
}

data class TrackTags(val values: Map<TagKey, String>, val hasArtwork: Boolean)

/**
 * Reads and writes tags with jaudiotagger. Files are edited in a private temporary copy
 * and then written back through MediaStore, which works with Android's scoped storage.
 */
object TagEngine {
    val SUPPORTED = setOf("mp3", "flac", "ogg", "m4a", "m4b", "mp4", "wav", "aif", "aiff", "aifc", "wma", "dsf")

    @Volatile
    private var initialized = false

    private fun init() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                Logger.getLogger("org.jaudiotagger").level = Level.OFF
                TagOptionSingleton.getInstance().setAndroid(true)
                TagOptionSingleton.getInstance().setID3V2Version(ID3V2Version.ID3_V23)
                initialized = true
            }
        }
    }

    fun isSupported(file: AudioFile): Boolean = file.extension in SUPPORTED

    fun read(context: Context, file: AudioFile): TrackTags {
        init()
        return withLocalCopy(context, file, allowDirect = true) { local ->
            val af = AudioFileIO.read(local)
            val tag: Tag? = af.tag
            val values = TagKey.entries.associateWith { k ->
                if (tag == null) "" else (runCatching { tag.getFirst(k.field) }.getOrNull() ?: "")
            }
            val hasArt = tag != null && runCatching { tag.artworkList.isNotEmpty() }.getOrDefault(false)
            TrackTags(values, hasArt)
        }
    }

    /**
     * @param changes value per field; an empty string removes the field.
     * Caller must already hold write access to [file] (MediaStore.createWriteRequest).
     */
    fun write(context: Context, file: AudioFile, changes: Map<TagKey, String>, artwork: ArtworkChange) {
        init()
        val tmp = copyToCache(context, file.uri, file.extension)
        try {
            val af = AudioFileIO.read(tmp)
            val tag = af.tagOrCreateAndSetDefault
            for ((key, raw) in changes) {
                val value = raw.trim()
                try {
                    if (value.isEmpty()) tag.deleteField(key.field) else tag.setField(key.field, value)
                } catch (e: Exception) {
                    throw IOException("${fieldName(key)}: ${e.message ?: "invalid value"}", e)
                }
            }
            when (artwork) {
                ArtworkChange.Keep -> Unit
                ArtworkChange.Remove -> tag.deleteArtworkField()
                is ArtworkChange.Replace -> {
                    try {
                        tag.deleteArtworkField()
                        setArtwork(tag, artwork)
                    } catch (e: Exception) {
                        throw IOException("Artwork: ${e.message ?: "this format doesn't support it"}", e)
                    }
                }
            }
            af.commit()
            // Make sure the edited copy still parses before it replaces the original.
            AudioFileIO.read(tmp)
            writeBack(context, file.uri, tmp)
        } finally {
            tmp.delete()
        }
    }

    private fun fieldName(key: TagKey): String = when (key) {
        TagKey.TRACK_TOTAL -> "Track total"
        TagKey.DISC_TOTAL -> "Disc total"
        else -> key.label
    }

    private fun setArtwork(tag: Tag, art: ArtworkChange.Replace) {
        when (tag) {
            // jaudiotagger's Android artwork class can't decode images, so FLAC and Ogg
            // picture blocks are built here with explicit dimensions.
            is FlacTag -> tag.setField(
                tag.createArtworkField(art.bytes, PictureTypes.DEFAULT_ID, art.mime, "", art.width, art.height, 24, 0)
            )
            is VorbisCommentTag -> {
                val pic = MetadataBlockDataPicture(art.bytes, PictureTypes.DEFAULT_ID, art.mime, "", art.width, art.height, 24, 0)
                val b64 = Base64.encodeToString(pic.rawContent, Base64.NO_WRAP)
                tag.setField(tag.createField(VorbisCommentFieldKey.METADATA_BLOCK_PICTURE, b64))
            }
            else -> {
                val a = ArtworkFactory.getNew()
                a.binaryData = art.bytes
                a.mimeType = art.mime
                a.pictureType = PictureTypes.DEFAULT_ID
                a.width = art.width
                a.height = art.height
                tag.setField(a)
            }
        }
    }

    private inline fun <T> withLocalCopy(
        context: Context,
        file: AudioFile,
        allowDirect: Boolean,
        block: (File) -> T,
    ): T {
        if (allowDirect) {
            val path = file.path
            if (path != null) {
                val direct = File(path)
                if (direct.canRead()) {
                    try {
                        return block(direct)
                    } catch (_: Exception) {
                        // fall through to a private copy
                    }
                }
            }
        }
        val tmp = copyToCache(context, file.uri, file.extension)
        try {
            return block(tmp)
        } finally {
            tmp.delete()
        }
    }

    private fun copyToCache(context: Context, uri: Uri, extension: String): File {
        val dir = File(context.cacheDir, "tagwork").apply { mkdirs() }
        val tmp = File.createTempFile("tag", "." + extension.ifEmpty { "bin" }, dir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open the file")
            input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return tmp
    }

    private fun writeBack(context: Context, uri: Uri, edited: File) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
            ?: throw IOException("Can't open the file for writing")
        pfd.use {
            val out = FileOutputStream(it.fileDescriptor)
            edited.inputStream().use { input -> input.copyTo(out) }
            out.flush()
            out.channel.truncate(edited.length())
            out.fd.sync()
        }
    }

    /** Removes leftovers from interrupted edits. */
    fun clearCache(context: Context) {
        File(context.cacheDir, "tagwork").listFiles()?.forEach { it.delete() }
    }
}

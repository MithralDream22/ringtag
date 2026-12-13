package app.ringtag.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Plays one sound at a time for previewing. */
class SoundPreview(context: Context) {
    private val context: Context = context.applicationContext
    private var player: MediaPlayer? = null

    var playing: Uri? by mutableStateOf(null)
        private set

    fun toggle(uri: Uri) {
        if (playing == uri) stop() else play(uri)
    }

    fun play(uri: Uri) {
        stop()
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            p.setDataSource(context, uri)
            p.setOnPreparedListener { it.start() }
            p.setOnCompletionListener { if (player === it) stop() }
            p.setOnErrorListener { mp, _, _ ->
                if (player === mp) stop()
                true
            }
            player = p
            playing = uri
            p.prepareAsync()
        } catch (_: Exception) {
            p.release()
            player = null
            playing = null
        }
    }

    fun stop() {
        player?.let {
            try {
                it.stop()
            } catch (_: Exception) {
            }
            it.release()
        }
        player = null
        playing = null
    }
}

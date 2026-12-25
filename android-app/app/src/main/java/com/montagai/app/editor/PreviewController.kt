package com.montagai.app.editor

import android.content.Context
import android.util.Log
import android.view.Surface
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Size
import androidx.media3.transformer.CompositionPlayer
import com.montagai.app.data.EditorProject
import com.montagai.app.data.ExportSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max

/** Native WYSIWYG preview player backed by Media3 CompositionPlayer. */
class PreviewController(private val context: Context) {
    private val player: CompositionPlayer = CompositionPlayer.Builder(context).build()
    private val composer = NativeComposer(context)
    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _playing.value = playbackState == Player.STATE_READY && player.isPlaying
            if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                _positionMs.value = player.currentPosition.coerceIn(0L, max(0L, durationMs))
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playing.value = isPlaying
        }

        override fun onPlayerError(error: PlaybackException) {
            _playing.value = false
            prepared = false
            val detail = describe(error)
            _error.value = "تعذّر تشغيل المعاينة: $detail"
            Log.e(TAG, "Preview error: $detail", error)
        }
    }

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var surfaceSize: Size? = null
    private var lastSignature: String? = null
    private var prepared = false
    private var durationMs = 0L

    init {
        player.addListener(listener)
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
    }

    fun outputSize(project: EditorProject, settings: ExportSettings): Size =
        composer.outputSize(project, settings)

    /** The Surface is owned by SurfaceView; only the player binding is managed here. */
    fun attachSurface(surface: Surface, width: Int, height: Int) {
        val size = Size(width.coerceAtLeast(2), height.coerceAtLeast(2))
        surfaceSize = size
        player.setVideoSurface(surface, size)
    }

    fun detachSurface() {
        surfaceSize = null
        player.clearVideoSurface()
    }

    fun setComposition(project: EditorProject, settings: ExportSettings, force: Boolean = false) {
        val signature = signatureOf(project, settings)
        if (!force && signature == lastSignature && prepared) return
        lastSignature = signature
        durationMs = TimelineEngine.durationMs(project)
        _error.value = null
        val wasPlaying = player.isPlaying
        val pos = player.currentPosition.coerceIn(0L, max(0L, durationMs))
        runCatching {
            player.setComposition(composer.build(project, settings))
            // CompositionPlayer re-prepares its internal players when the composition changes.
            player.prepare()
            prepared = true
            player.seekTo(pos)
            if (wasPlaying) player.play()
        }.onFailure { e ->
            _error.value = "تعذّر تجهيز المعاينة: ${e.message ?: e.javaClass.simpleName}"
            Log.e(TAG, "Failed to set composition", e)
        }
        _positionMs.value = pos
    }

    fun retry(project: EditorProject, settings: ExportSettings) {
        setComposition(project, settings, force = true)
    }

    fun playPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (durationMs > 0 && player.currentPosition >= durationMs - 80L) seekTo(0L)
            player.play()
        }
    }

    fun play() {
        if (durationMs > 0 && player.currentPosition >= durationMs - 80L) seekTo(0L)
        player.play()
    }

    fun pause() {
        player.pause()
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, max(0L, durationMs))
        _positionMs.value = clamped
        player.seekTo(clamped)
    }

    fun tick() {
        if (player.isPlaying) {
            _positionMs.value = player.currentPosition.coerceIn(0L, max(0L, durationMs))
        }
    }

    fun release() {
        player.removeListener(listener)
        player.release()
    }

    private fun describe(error: PlaybackException): String {
        val root = generateSequence<Throwable>(error) { it.cause }.last()
        val detail = root.message ?: error.message ?: error.errorCodeName
        return "${error.errorCodeName}: $detail"
    }

    private fun signatureOf(project: EditorProject, settings: ExportSettings): String =
        project.copy(playheadMs = 0L).toString() + "|" + settings.toString()

    companion object {
        private const val TAG = "MontagePreview"
    }
}

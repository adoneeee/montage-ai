package com.montagai.app.editor

import android.content.Context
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

/** Native WYSIWYG preview player backed by Media3 CompositionPlayer. */
class PreviewController(private val context: Context) {
    private val player: CompositionPlayer = CompositionPlayer.Builder(context).build()
    private val composer = NativeComposer(context)
    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _playing.value = playbackState == Player.STATE_READY && player.isPlaying
            if (playbackState == Player.STATE_READY) _positionMs.value = player.currentPosition.coerceAtLeast(0L)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playing.value = isPlaying
        }

        override fun onPlayerError(error: PlaybackException) {
            _playing.value = false
            _error.value = error.message ?: "تعذّر تشغيل المعاينة"
        }
    }

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var attachedSurface: Surface? = null
    private var surfaceSize: Size? = null
    private var lastSignature: String? = null
    private var prepared = false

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

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        attachedSurface = surface
        surfaceSize = Size(width.coerceAtLeast(2), height.coerceAtLeast(2))
        player.setVideoSurface(surface, Size(width.coerceAtLeast(2), height.coerceAtLeast(2)))
    }

    fun detachSurface() {
        attachedSurface?.release()
        attachedSurface = null
        surfaceSize = null
        player.clearVideoSurface()
    }

    fun setComposition(project: EditorProject, settings: ExportSettings, force: Boolean = false) {
        val signature = signatureOf(project, settings)
        if (!force && signature == lastSignature && prepared) return
        lastSignature = signature
        _error.value = null
        val wasPlaying = player.isPlaying
        val pos = player.currentPosition.coerceAtLeast(0L)
        runCatching {
            player.setComposition(composer.build(project, settings))
            if (!prepared) {
                player.prepare()
                prepared = true
            }
            if (pos > 0) player.seekTo(pos)
            if (wasPlaying) player.play()
        }.onFailure { e ->
            _error.value = "تعذّر تجهيز المعاينة: ${e.message}"
        }
    }

    fun playPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() {
        player.pause()
    }

    fun seekTo(ms: Long) {
        _positionMs.value = ms
        player.seekTo(ms.coerceAtLeast(0L))
    }

    fun tick() {
        if (player.isPlaying) _positionMs.value = player.currentPosition.coerceAtLeast(0L)
    }

    fun release() {
        player.removeListener(listener)
        player.release()
    }

    private fun signatureOf(project: EditorProject, settings: ExportSettings): String = buildString {
        append(project.bgColor).append('|').append(project.aspect.name).append('|')
        append(settings.resolution).append('|').append(settings.fps).append('|').append(settings.includeAudio)
        append('|').append(project.media.joinToString(",") { "${it.id}:${it.filePath}" })
        append('|').append(project.clips.joinToString(";") { c ->
            "${c.id}:${c.type}:${c.mediaId}:${c.startMs}:${c.durationMs}:${c.sourceStartMs}:" +
                "${c.speed}:${c.filter.name}:${c.volume}:${c.fadeInMs}:${c.fadeOutMs}:" +
                "${c.text}:${c.fontSize}:${c.x}:${c.y}:${c.scale}:${c.rotation}:${c.bgEnabled}:${c.keyframesJson}"
        })
    }
}

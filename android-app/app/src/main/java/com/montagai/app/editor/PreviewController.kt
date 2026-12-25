package com.montagai.app.editor

import android.content.Context
import android.view.Surface
import androidx.media3.common.Player
import androidx.media3.common.util.Size
import androidx.media3.transformer.Composition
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
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playing.value = isPlaying
        }
    }

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private var attachedSurface: Surface? = null

    init {
        player.addListener(listener)
    }

    fun attachSurface(surface: Surface, width: Int, height: Int) {
        attachedSurface = surface
        player.setVideoSurface(surface, Size(width, height))
    }

    fun detachSurface() {
        attachedSurface?.release()
        attachedSurface = null
        player.clearVideoSurface()
    }

    fun setComposition(project: EditorProject, settings: ExportSettings) {
        val wasPlaying = player.isPlaying
        val pos = player.currentPosition.coerceAtLeast(0L)
        runCatching {
            player.setComposition(composer.build(project, settings))
            player.prepare()
            if (pos > 0) player.seekTo(pos)
            if (wasPlaying) player.play()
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
}

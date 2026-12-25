package com.montagai.app.editor

import android.content.Context
import android.os.Handler
import android.os.Looper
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

/**
 * Native WYSIWYG preview player backed by Media3 CompositionPlayer.
 *
 * Media3 1.11.x keeps its internal video graph and input sinks across setComposition() calls.
 * When the previous sequence players are released they tear down that graph, while the next
 * setComposition() reuses the same (now dead) sinks — so the preview turns black after the first
 * edit even though export (which builds a fresh Transformer pipeline every time) keeps working.
 * The reliable fix is to build a brand-new CompositionPlayer for every composition change and
 * release the old one, re-attaching the current Surface.
 */
class PreviewController(private val context: Context) {
    private val composer = NativeComposer(context)
    private val handler = Handler(Looper.getMainLooper())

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

    private var player: CompositionPlayer = createPlayer()
    private var surface: Surface? = null
    private var surfaceSize: Size? = null
    private var lastSignature: String? = null
    private var prepared = false
    private var durationMs = 0L
    private var pendingRebuild: Runnable? = null
    private var pendingProject: EditorProject? = null
    private var pendingSettings: ExportSettings? = null

    init {
        player.addListener(listener)
    }

    private fun createPlayer(): CompositionPlayer {
        val p = CompositionPlayer.Builder(context).build()
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        return p
    }

    fun outputSize(project: EditorProject, settings: ExportSettings): Size =
        composer.outputSize(project, settings)

    /** The Surface is owned by SurfaceView; only the player binding is managed here. */
    fun attachSurface(surface: Surface, width: Int, height: Int) {
        val size = Size(width.coerceAtLeast(2), height.coerceAtLeast(2))
        val changed = this.surface !== surface || surfaceSize != size
        this.surface = surface
        this.surfaceSize = size
        // The output size handed to CompositionPlayer must always equal the Surface's own buffer
        // size. Rendering at the view's size (instead of a fixed composition size) keeps the two
        // in sync no matter when the surface is created, resized or recreated.
        runCatching { player.setVideoSurface(surface, size) }
        if (changed) redrawIfPaused()
    }

    /**
     * A video pipeline only draws when it has a frame to draw. A paused player that receives a new
     * Surface (coming back from the background, reopening the editor, a layout resize) would stay
     * black until playback resumes, so ask it for one frame at the current position.
     */
    private fun redrawIfPaused() {
        val p = player
        if (!prepared) return
        if (runCatching { p.isPlaying }.getOrDefault(false)) return
        val pos = _positionMs.value.coerceIn(0L, max(0L, durationMs))
        // Seeking exactly to the end can leave the last frame undrawn; stop a hair before it.
        val target = if (durationMs > 250L && pos >= durationMs - 60L) durationMs - 120L else pos
        // Let the new surface info reach the playback thread first, otherwise the frame produced by
        // the seek can be dropped because the pipeline has no output surface yet.
        handler.postDelayed({
            if (player === p && prepared && !runCatching { p.isPlaying }.getOrDefault(false)) {
                runCatching { p.seekTo(target) }
            }
        }, 80L)
    }

    /**
     * Detaches [surface] (or whatever is attached when null). The surface is only cleared when it
     * is still the current one, because Compose can create the new SurfaceView before destroying
     * the old one when the output size changes.
     */
    fun detachSurface(surface: Surface? = null) {
        if (surface != null && this.surface != null && this.surface !== surface) return
        this.surface = null
        surfaceSize = null
        runCatching { player.clearVideoSurface() }
    }

    fun setComposition(project: EditorProject, settings: ExportSettings, force: Boolean = false) {
        val signature = signatureOf(project, settings)
        if (!force && signature == lastSignature && prepared) return
        lastSignature = signature
        durationMs = TimelineEngine.durationMs(project)
        pendingProject = project
        pendingSettings = settings
        _error.value = null
        pendingRebuild?.let { handler.removeCallbacks(it) }
        val task = Runnable { rebuildPlayer() }
        pendingRebuild = task
        // First composition is applied immediately; later edits are coalesced briefly so that
        // dragging a slider doesn't spawn a player per frame.
        handler.postDelayed(task, if (prepared) 90L else 0L)
    }

    private fun rebuildPlayer() {
        pendingRebuild = null
        val project = pendingProject ?: return
        val settings = pendingSettings ?: return
        val old = player
        val wasPlaying = runCatching { old.isPlaying }.getOrDefault(false)
        val pos = runCatching { old.currentPosition }.getOrDefault(_positionMs.value)
            .coerceIn(0L, max(0L, durationMs))
        old.removeListener(listener)
        runCatching { old.release() }

        val fresh = createPlayer()
        player = fresh
        fresh.addListener(listener)
        surface?.let { s -> surfaceSize?.let { sz -> runCatching { fresh.setVideoSurface(s, sz) } } }
        runCatching {
            fresh.setComposition(composer.build(project, settings), pos)
            fresh.prepare()
            prepared = true
            if (wasPlaying) fresh.play()
        }.onFailure { e ->
            prepared = false
            _error.value = "تعذّر تجهيز المعاينة: ${e.message ?: e.javaClass.simpleName}"
            Log.e(TAG, "Failed to set composition", e)
        }
        _positionMs.value = pos
        _playing.value = wasPlaying && prepared
        // Even with a surface already attached, a paused fresh player sometimes waits for its
        // first play() before drawing anything; nudge it to draw the frame at the current position.
        if (prepared) redrawIfPaused()
    }

    fun retry(project: EditorProject, settings: ExportSettings) {
        prepared = false
        lastSignature = null
        setComposition(project, settings, force = true)
    }

    fun playPause() {
        val p = player
        if (p.isPlaying) {
            p.pause()
        } else {
            if (durationMs > 0 && p.currentPosition >= durationMs - 80L) seekTo(0L)
            if (prepared) p.play()
        }
    }

    fun play() {
        val p = player
        if (durationMs > 0 && p.currentPosition >= durationMs - 80L) seekTo(0L)
        if (prepared) p.play()
    }

    fun pause() {
        runCatching { player.pause() }
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, max(0L, durationMs))
        _positionMs.value = clamped
        runCatching { player.seekTo(clamped) }
    }

    fun tick() {
        val p = player
        if (p.isPlaying) {
            _positionMs.value = p.currentPosition.coerceIn(0L, max(0L, durationMs))
        }
    }

    fun release() {
        pendingRebuild?.let { handler.removeCallbacks(it) }
        pendingRebuild = null
        player.removeListener(listener)
        runCatching { player.release() }
    }

    private fun describe(error: PlaybackException): String {
        val root = generateSequence<Throwable>(error) { it.cause }.last()
        val detail = root.message ?: error.message ?: error.errorCodeName
        return "${error.errorCodeName}: $detail"
    }

    /**
     * Only the fields that change what the preview renders take part in the signature. Saving a
     * project bumps `updatedAt`, renaming it changes `name`, typing an export file name changes
     * `settings.fileName` — none of those should tear down and rebuild the player.
     */
    private fun signatureOf(project: EditorProject, settings: ExportSettings): String = buildString {
        append(project.aspect).append('|').append(project.fps).append('|').append(project.bgColor)
        append('|').append(settings.resolution).append('|').append(settings.includeAudio)
        append("|media:")
        project.media.forEach {
            append(it.id).append(':').append(it.filePath).append(':').append(it.width).append('x')
                .append(it.height).append(':').append(it.durationMs).append(':').append(it.hasAudio)
                .append(';')
        }
        append("|clips:")
        project.clips.forEach { append(it.toString()).append(';') }
    }

    companion object {
        private const val TAG = "MontagePreview"
    }
}

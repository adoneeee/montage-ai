package com.montagai.app.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.SpeedParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size
import androidx.media3.effect.Brightness
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.Contrast
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.ExportSettings
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.ShapeKind
import com.montagai.app.data.TextAnimation
import com.montagai.app.data.TimelineClip
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Builds native Media3 Compositions from the editor timeline.
 * The same Composition powers both the WYSIWYG preview and the MP4 export.
 *
 * Media3 rules honoured here:
 *  - every EditedMediaItem (including gaps) has an explicit durationUs (required by CompositionPlayer);
 *  - images set MediaItem.imageDurationMs + EditedMediaItem.frameRate (required by ImageAssetLoader);
 *  - video clips keep their own audio track in the audio sequence, mixed with music/audio clips;
 *  - silence/blank gaps use EditedMediaItemSequence.addGap() instead of generated media files.
 */
class NativeComposer(private val context: Context) {

    fun outputSize(project: EditorProject, settings: ExportSettings): Size {
        val shortSide = settings.resolution.coerceIn(360, 1080)
        val aspect = project.aspect
        var w = aspect.width
        var h = aspect.height
        if (aspect == com.montagai.app.data.AspectRatio.ORIGINAL) {
            // "Original" keeps the first video/image's own aspect ratio.
            val asset = project.clips
                .sortedBy { it.startMs }
                .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
                .mapNotNull { c -> project.media.firstOrNull { it.id == c.mediaId } }
                .firstOrNull { it.width > 0 && it.height > 0 }
                ?: project.media.firstOrNull { it.width > 0 && it.height > 0 }
            if (asset != null) {
                w = asset.width
                h = asset.height
            }
        }
        val scale = shortSide / min(w, h).toFloat()
        return Size((w * scale).roundToLong().toInt(), (h * scale).roundToLong().toInt())
    }

    fun build(project: EditorProject, settings: ExportSettings, includeText: Boolean = true): Composition {
        val out = outputSize(project, settings)
        val totalMs = max(1000L, TimelineEngine.durationMs(project))
        val fps = settings.fps.coerceIn(24, 60)

        val visual = project.clips
            .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
            .sortedBy { it.startMs }

        // ---------- Video sequence (video + images + gaps) ----------
        val videoSeq = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        var cursor = 0L
        var videoAdded = 0
        for (clip in visual) {
            val asset = project.media.firstOrNull { it.id == clip.mediaId } ?: continue
            if (asset.filePath.isBlank() || !File(asset.filePath).exists()) continue
            val gap = clip.startMs - cursor
            if (gap > 40L) videoSeq.addGap(gap * 1000L)
            videoSeq.addItem(videoItem(clip, asset, fps))
            videoAdded++
            cursor = max(cursor, clip.startMs + clip.durationMs)
        }
        if (cursor < totalMs - 40L) videoSeq.addGap((totalMs - cursor) * 1000L)
        if (videoAdded == 0) videoSeq.addGap(totalMs * 1000L)

        // ---------- Audio sequence (video sound + audio clips + silence gaps) ----------
        val audioClips = project.clips
            .filter { clip ->
                val asset = project.media.firstOrNull { it.id == clip.mediaId } ?: return@filter false
                clip.type == ClipType.AUDIO ||
                    (clip.type == ClipType.VIDEO && hasAudioTrack(asset))
            }
            .sortedBy { it.startMs }
        val audioSeq = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        var aCursor = 0L
        var audioAdded = 0
        if (settings.includeAudio) {
            for (clip in audioClips) {
                val asset = project.media.firstOrNull { it.id == clip.mediaId } ?: continue
                if (asset.filePath.isBlank() || !File(asset.filePath).exists()) continue
                val gap = clip.startMs - aCursor
                if (gap > 40L) audioSeq.addGap(gap * 1000L)
                audioSeq.addItem(audioItem(clip, asset))
                audioAdded++
                aCursor = max(aCursor, clip.startMs + clip.durationMs)
            }
            if (audioAdded > 0 && aCursor < totalMs - 40L) audioSeq.addGap((totalMs - aCursor) * 1000L)
        }

        val sequences = mutableListOf(videoSeq.build())
        if (audioAdded > 0) sequences += audioSeq.build()

        val globalEffects = mutableListOf<Effect>(
            Presentation.createForWidthAndHeight(out.width, out.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
        )
        if (includeText) {
            val overlays = project.clips.filter {
                it.type == ClipType.TEXT || it.type == ClipType.STICKER || it.type == ClipType.SHAPE || it.type == ClipType.DRAW
            }
            if (overlays.isNotEmpty()) {
                globalEffects.add(OverlayEffect(listOf(TimelineCanvasOverlay(overlays, out.width, out.height))))
            }
        }

        return Composition.Builder(sequences)
            .setEffects(Effects(emptyList(), globalEffects))
            .build()
    }

    private fun videoItem(clip: TimelineClip, asset: MediaAsset, fps: Int): EditedMediaItem {
        val isImage = clip.type == ClipType.IMAGE
        if (isImage) {
            // ImageAssetLoader needs imageDurationMs + frameRate, and durationUs must equal the still duration.
            val dur = clip.durationMs.coerceAtLeast(1L)
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(File(asset.filePath)))
                .setImageDurationMs(dur)
                .build()
            return EditedMediaItem.Builder(mediaItem)
                .setDurationUs(dur * 1000L)
                .setFrameRate(fps)
                .setEffects(Effects(emptyList(), clipVideoEffects(clip)))
                .build()
        }

        val speed = clip.speed.coerceIn(0.25f, 4f)
        val sourceEndMs = clip.sourceStartMs + (clip.durationMs * speed).roundToLong()
        val sourceDurationMs = max(asset.durationMs, sourceEndMs).coerceAtLeast(1L)
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(File(asset.filePath)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.sourceStartMs.coerceAtLeast(0L))
                    .setEndPositionMs(max(sourceEndMs, clip.sourceStartMs + 1L))
                    .build(),
            )
            .build()
        val builder = EditedMediaItem.Builder(mediaItem)
            .setDurationUs(sourceDurationMs * 1000L)
            .setEffects(Effects(clipAudioEffects(clip), clipVideoEffects(clip)))
        if (abs(speed - 1f) > 0.01f) builder.setSpeed(constantSpeed(speed))
        return builder.build()
    }

    private fun audioItem(clip: TimelineClip, asset: MediaAsset): EditedMediaItem {
        val speed = clip.speed.coerceIn(0.25f, 4f)
        val sourceEndMs = clip.sourceStartMs + (clip.durationMs * speed).roundToLong()
        val sourceDurationMs = max(asset.durationMs, sourceEndMs).coerceAtLeast(1L)
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(File(asset.filePath)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.sourceStartMs.coerceAtLeast(0L))
                    .setEndPositionMs(max(sourceEndMs, clip.sourceStartMs + 1L))
                    .build(),
            )
            .build()
        val builder = EditedMediaItem.Builder(mediaItem)
            .setRemoveVideo(true)
            .setDurationUs(sourceDurationMs * 1000L)
            .setEffects(Effects(clipAudioEffects(clip), emptyList()))
        if (abs(speed - 1f) > 0.01f) builder.setSpeed(constantSpeed(speed))
        return builder.build()
    }

    private fun clipVideoEffects(clip: TimelineClip): List<Effect> = buildList {
        val f = clip.filter
        if (f != FilterPreset.NONE) {
            if (abs(f.brightness) > 0.001f) add(Brightness(f.brightness))
            if (abs(f.contrast - 1f) > 0.001f) add(Contrast(f.contrast))
            if (abs(f.saturation - 1f) > 0.001f) add(SaturationMatrix(f.saturation))
            if (abs(f.warmth) > 0.001f) add(WarmthMatrix(f.warmth))
        }
        if (clip.fadeInMs > 0 || clip.fadeOutMs > 0) {
            add(FadeRgbMatrix(clip.fadeInMs, clip.fadeOutMs, clip.durationMs))
        }
    }

    private fun clipAudioEffects(clip: TimelineClip): List<AudioProcessor> {
        if (abs(clip.volume - 1f) < 0.001f && clip.fadeInMs <= 0 && clip.fadeOutMs <= 0) return emptyList()
        // User audio processors run before Media3's speed changer, so fades are in source time.
        val speed = clip.speed.coerceIn(0.25f, 4f)
        return listOf(
            VolumeFadeProcessor(
                volume = clip.volume,
                fadeInMs = (clip.fadeInMs * speed).roundToLong(),
                fadeOutMs = (clip.fadeOutMs * speed).roundToLong(),
                durationMs = (clip.durationMs * speed).roundToLong().coerceAtLeast(1L),
            ),
        )
    }

    private fun constantSpeed(speed: Float): SpeedParameters =
        SpeedParameters(object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float = speed
            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = Long.MAX_VALUE
        }, true)

    private val audioProbeCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * Whether a video asset carries an audio track. Newly imported media stores this flag in Room;
     * projects created by older builds have it as false, so we probe the file once and cache it.
     */
    private fun hasAudioTrack(asset: MediaAsset): Boolean {
        if (asset.hasAudio) return true
        val path = asset.filePath
        if (asset.type != ClipType.VIDEO || path.isBlank() || !File(path).exists()) return false
        return audioProbeCache.getOrPut(path) {
            runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                } finally {
                    runCatching { r.release() }
                }
            }.getOrDefault(false)
        }
    }

    /** Applies clip volume + audio fade in/out to PCM samples. */
    private class VolumeFadeProcessor(
        private val volume: Float,
        private val fadeInMs: Long,
        private val fadeOutMs: Long,
        private val durationMs: Long,
    ) : BaseAudioProcessor() {
        private var positionFrames = 0L

        private var processable = true

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            // PCM 16-bit / float are the formats decoders emit; anything else passes through untouched.
            processable = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            return inputAudioFormat
        }

        override fun isActive(): Boolean = abs(volume - 1f) > 0.001f || fadeInMs > 0 || fadeOutMs > 0

        override fun queueInput(inputBuffer: ByteBuffer) {
            val bytesPerFrame = inputAudioFormat.bytesPerFrame
            val frames = inputBuffer.remaining() / bytesPerFrame
            val out = replaceOutputBuffer(inputBuffer.remaining())
            if (!isActive() || !processable || frames == 0) {
                out.put(inputBuffer)
                inputBuffer.clear()
                out.flip()
                return
            }
            val sampleRate = inputAudioFormat.sampleRate
            val channels = inputAudioFormat.channelCount
            val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            for (i in 0 until frames) {
                val tMs = (positionFrames + i) * 1000L / sampleRate
                val gain = volume * fadeGain(tMs)
                repeat(channels) {
                    if (isFloat) {
                        out.putFloat((inputBuffer.float * gain).coerceIn(-1f, 1f))
                    } else {
                        val sample = inputBuffer.short.toFloat() * gain
                        out.putShort(sample.coerceIn(-32768f, 32767f).toInt().toShort())
                    }
                }
            }
            positionFrames += frames
            inputBuffer.clear()
            out.flip()
        }

        private fun fadeGain(tMs: Long): Float {
            var g = 1f
            if (fadeInMs > 0 && tMs < fadeInMs) g *= tMs.coerceAtLeast(0L).toFloat() / fadeInMs
            if (fadeOutMs > 0 && durationMs - tMs < fadeOutMs) {
                g *= (durationMs - tMs).coerceAtLeast(0L).toFloat() / fadeOutMs
            }
            return g.coerceIn(0f, 1f)
        }

        override fun onReset() {
            positionFrames = 0L
        }
    }

    /** Fades visual clips to black at the start and end. */
    private class FadeRgbMatrix(
        private val fadeInMs: Long,
        private val fadeOutMs: Long,
        private val durationMs: Long,
    ) : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, isHorizontalFlip: Boolean): FloatArray {
            val tMs = (presentationTimeUs / 1000L).coerceIn(0L, durationMs.coerceAtLeast(1L))
            var a = 1f
            if (fadeInMs > 0 && tMs < fadeInMs) a *= tMs.toFloat() / fadeInMs
            if (fadeOutMs > 0 && durationMs - tMs < fadeOutMs) a *= (durationMs - tMs).toFloat() / fadeOutMs
            a = a.coerceIn(0f, 1f)
            return floatArrayOf(
                a, 0f, 0f, 0f, 0f,
                0f, a, 0f, 0f, 0f,
                0f, 0f, a, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        override fun isNoOp(width: Int, height: Int): Boolean = false
    }

    /** Saturation matrix blended with Rec.709 luminance. */
    private class SaturationMatrix(private val amount: Float) : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, isHorizontalFlip: Boolean): FloatArray {
            val s = amount.coerceIn(0f, 3f)
            val lr = 0.2126f * (1f - s)
            val lg = 0.7152f * (1f - s)
            val lb = 0.0722f * (1f - s)
            return floatArrayOf(
                lr + s, lg, lb, 0f, 0f,
                lr, lg + s, lb, 0f, 0f,
                lr, lg, lb + s, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        override fun isNoOp(width: Int, height: Int): Boolean = abs(amount - 1f) < 0.001f
    }

    /** Simple warm/cool color matrix effect. */
    private class WarmthMatrix(private val amount: Float) : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, isHorizontalFlip: Boolean): FloatArray {
            val r = 1f + max(0f, amount) * 0.22f
            val b = 1f + max(0f, -amount) * 0.22f
            return floatArrayOf(
                r, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, b, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )
        }

        override fun isNoOp(width: Int, height: Int): Boolean = abs(amount) < 0.001f
    }

    /**
     * Native Canvas overlay for text, stickers and geometric shapes.
     * Runs in both preview (CompositionPlayer) and export (Transformer) with the same timeline time,
     * so entrance/exit animations are truly WYSIWYG.
     */
    private class TimelineCanvasOverlay(
        private val clips: List<TimelineClip>,
        targetWidth: Int,
        targetHeight: Int,
    ) : CanvasOverlay(true) {
        private var canvasWidth = targetWidth
        private var canvasHeight = targetHeight

        override fun configure(outputSize: Size) {
            canvasWidth = outputSize.width.coerceAtLeast(1)
            canvasHeight = outputSize.height.coerceAtLeast(1)
            // useInputFrameSize = true, so super sets the canvas to the real output size.
            super.configure(outputSize)
        }

        override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
            // CanvasOverlay reuses one Bitmap for every frame, so it must be wiped before drawing.
            canvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            val timeMs = presentationTimeUs / 1000L
            val shortSide = min(canvasWidth, canvasHeight).toFloat()
            val designScale = shortSide / 1080f
            for (clip in clips) {
                if (timeMs < clip.startMs || timeMs > clip.startMs + clip.durationMs) continue
                val elapsed = timeMs - clip.startMs
                val remaining = clip.durationMs - elapsed
                var alpha = clip.opacity.coerceIn(0f, 1f)
                if (clip.fadeInMs > 0 && elapsed < clip.fadeInMs) alpha *= elapsed / clip.fadeInMs.toFloat()
                if (clip.fadeOutMs > 0 && remaining < clip.fadeOutMs) alpha *= remaining / clip.fadeOutMs.toFloat()

                val kf = TimelineEngine.parseKeyframes(clip.keyframesJson).lastOrNull { it.tMs <= elapsed }
                val x = (kf?.x ?: clip.x).coerceIn(0f, 1f)
                val y = (kf?.y ?: clip.y).coerceIn(0f, 1f)
                var scale = (kf?.scale ?: clip.scale).coerceIn(0.1f, 5f)
                var rotation = (kf?.rotation ?: clip.rotation)
                alpha *= (kf?.opacity ?: 1f)

                var tx = 0f
                var ty = 0f
                var reveal = 1f
                val animMs = clip.animMs.coerceIn(100L, max(100L, clip.durationMs / 2))
                val inAnim = TextAnimation.from(clip.animIn)
                if (inAnim != TextAnimation.NONE && elapsed < animMs) {
                    val p = (elapsed.toFloat() / animMs).coerceIn(0f, 1f)
                    val t = animation(inAnim, p, entrance = true, w = canvasWidth.toFloat(), h = canvasHeight.toFloat())
                    alpha *= t.alpha
                    scale *= t.scale
                    rotation += t.rotation
                    tx += t.tx
                    ty += t.ty
                    reveal = min(reveal, t.reveal)
                }
                val outAnim = TextAnimation.from(clip.animOut)
                if (outAnim != TextAnimation.NONE && remaining < animMs) {
                    val p = (remaining.toFloat() / animMs).coerceIn(0f, 1f)
                    val t = animation(outAnim, p, entrance = false, w = canvasWidth.toFloat(), h = canvasHeight.toFloat())
                    alpha *= t.alpha
                    scale *= t.scale
                    rotation += t.rotation
                    tx += t.tx
                    ty += t.ty
                    reveal = min(reveal, t.reveal)
                }
                alpha = alpha.coerceIn(0f, 1f)
                if (alpha <= 0.002f) continue
                val alphaInt = (alpha * 255f).roundToInt()
                val cx = canvasWidth * x + tx
                val cy = canvasHeight * y + ty

                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(rotation)
                canvas.scale(scale, scale)
                when (clip.type) {
                    ClipType.SHAPE -> drawShape(canvas, clip, shortSide, alphaInt)
                    ClipType.STICKER -> drawText(canvas, clip, designScale, alphaInt, 1f)
                    ClipType.DRAW -> {
                        // Strokes are stored in full-canvas normalized coordinates.
                        canvas.translate(-canvasWidth / 2f, -canvasHeight / 2f)
                        DrawRenderer.draw(
                            canvas = canvas,
                            strokes = DrawRenderer.parse(clip.drawJson),
                            width = canvasWidth.toFloat(),
                            height = canvasHeight.toFloat(),
                            alphaMul = alpha,
                        )
                    }
                    else -> drawText(canvas, clip, designScale, alphaInt, reveal)
                }
                canvas.restore()
            }
        }

        private fun drawText(canvas: Canvas, clip: TimelineClip, designScale: Float, alphaInt: Int, reveal: Float) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = alphaInt
                color = clip.textColor.toInt()
                textSize = (clip.fontSize * designScale).coerceIn(12f, 420f)
                isFakeBoldText = clip.bold
                textAlign = Paint.Align.CENTER
                typeface = if (clip.type == ClipType.STICKER) {
                    Typeface.DEFAULT
                } else {
                    Typeface.create("sans-serif", if (clip.bold) Typeface.BOLD else Typeface.NORMAL)
                }
            }
            val allLines = clip.text.split('\n')
            val lines: List<String> = if (reveal >= 0.999f) {
                allLines
            } else {
                val totalChars = allLines.sumOf { it.length }.coerceAtLeast(1)
                var budget = (totalChars * reveal.coerceIn(0f, 1f)).toInt()
                allLines.map { line ->
                    if (budget <= 0) {
                        ""
                    } else {
                        val take = min(line.length, budget)
                        budget -= take
                        line.substring(0, take)
                    }
                }
            }
            if (lines.all { it.isEmpty() }) return
            val lineHeight = paint.textSize * 1.25f
            val maxWidth = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
            if (clip.bgEnabled) {
                val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    alpha = alphaInt
                    color = clip.bgColor.toInt()
                }
                val padX = paint.textSize * 0.32f
                val padY = paint.textSize * 0.22f
                canvas.drawRoundRect(
                    -maxWidth / 2 - padX,
                    -lineHeight * lines.size / 2 - padY,
                    maxWidth / 2 + padX,
                    lineHeight * lines.size / 2 + padY,
                    paint.textSize * 0.25f,
                    paint.textSize * 0.25f,
                    boxPaint,
                )
            }
            val baselineOffset = (lines.size - 1) * lineHeight / 2f
            lines.forEachIndexed { index, line ->
                if (line.isEmpty()) return@forEachIndexed
                val yPos = -baselineOffset + index * lineHeight + paint.textSize * 0.35f
                if (clip.strokeColor.toInt() != Color.TRANSPARENT) {
                    val stroke = Paint(paint).apply {
                        alpha = alphaInt
                        style = Paint.Style.STROKE
                        strokeWidth = paint.textSize * 0.07f
                        color = clip.strokeColor.toInt()
                    }
                    canvas.drawText(line, 0f, yPos, stroke)
                }
                canvas.drawText(line, 0f, yPos, paint)
            }
        }

        private fun drawShape(canvas: Canvas, clip: TimelineClip, shortSide: Float, alphaInt: Int) {
            val base = shortSide * 0.32f
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = clip.textColor.toInt()
                alpha = alphaInt
                style = Paint.Style.FILL
            }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = clip.textColor.toInt()
                alpha = alphaInt
                style = Paint.Style.STROKE
                strokeWidth = base * 0.09f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            when (ShapeKind.from(clip.shape)) {
                ShapeKind.RECT -> {
                    val r = RectF(-base * 0.75f, -base * 0.46f, base * 0.75f, base * 0.46f)
                    canvas.drawRect(r, fill)
                }
                ShapeKind.ROUND_RECT -> {
                    val r = RectF(-base * 0.75f, -base * 0.46f, base * 0.75f, base * 0.46f)
                    canvas.drawRoundRect(r, base * 0.16f, base * 0.16f, fill)
                }
                ShapeKind.CIRCLE -> {
                    canvas.drawOval(RectF(-base * 0.52f, -base * 0.52f, base * 0.52f, base * 0.52f), fill)
                }
                ShapeKind.TRIANGLE -> {
                    val p = Path().apply {
                        moveTo(0f, -base * 0.56f)
                        lineTo(base * 0.58f, base * 0.46f)
                        lineTo(-base * 0.58f, base * 0.46f)
                        close()
                    }
                    canvas.drawPath(p, fill)
                }
                ShapeKind.ARROW -> {
                    val w = base * 0.9f
                    val h = base * 0.52f
                    val shaft = h * 0.42f
                    val p = Path().apply {
                        moveTo(-w, -shaft)
                        lineTo(w * 0.18f, -shaft)
                        lineTo(w * 0.18f, -h)
                        lineTo(w, 0f)
                        lineTo(w * 0.18f, h)
                        lineTo(w * 0.18f, shaft)
                        lineTo(-w, shaft)
                        close()
                    }
                    canvas.drawPath(p, fill)
                }
                ShapeKind.STAR -> {
                    val p = Path()
                    val outer = base * 0.62f
                    val inner = base * 0.27f
                    for (i in 0 until 10) {
                        val angle = -PI / 2 + i * PI / 5
                        val radius = if (i % 2 == 0) outer else inner
                        val px = (cos(angle) * radius).toFloat()
                        val py = (sin(angle) * radius).toFloat()
                        if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                    }
                    p.close()
                    canvas.drawPath(p, fill)
                }
                ShapeKind.LINE -> {
                    canvas.drawLine(-base * 0.8f, 0f, base * 0.8f, 0f, line)
                }
                ShapeKind.HEART -> {
                    val s = base * 0.55f
                    val p = Path().apply {
                        moveTo(0f, s * 0.8f)
                        cubicTo(-s * 1.25f, s * 0.05f, -s * 0.78f, -s * 1.0f, 0f, -s * 0.35f)
                        cubicTo(s * 0.78f, -s * 1.0f, s * 1.25f, s * 0.05f, 0f, s * 0.8f)
                        close()
                    }
                    canvas.drawPath(p, fill)
                }
                ShapeKind.DIAMOND -> {
                    val p = Path().apply {
                        moveTo(0f, -base * 0.6f)
                        lineTo(base * 0.5f, 0f)
                        lineTo(0f, base * 0.6f)
                        lineTo(-base * 0.5f, 0f)
                        close()
                    }
                    canvas.drawPath(p, fill)
                }
            }
        }

        private data class AnimState(
            val alpha: Float = 1f,
            val tx: Float = 0f,
            val ty: Float = 0f,
            val scale: Float = 1f,
            val rotation: Float = 0f,
            val reveal: Float = 1f,
        )

        private fun animation(kind: TextAnimation, p: Float, entrance: Boolean, w: Float, h: Float): AnimState {
            val e = easeOutCubic(p)
            val dir = if (entrance) 1f else -1f
            return when (kind) {
                TextAnimation.NONE -> AnimState()
                TextAnimation.FADE -> AnimState(alpha = e)
                TextAnimation.SLIDE_UP -> AnimState(alpha = e, ty = (1f - e) * h * 0.18f * dir)
                TextAnimation.SLIDE_DOWN -> AnimState(alpha = e, ty = -(1f - e) * h * 0.18f * dir)
                TextAnimation.SLIDE_LEFT -> AnimState(alpha = e, tx = -(1f - e) * w * 0.28f * dir)
                TextAnimation.SLIDE_RIGHT -> AnimState(alpha = e, tx = (1f - e) * w * 0.28f * dir)
                TextAnimation.ZOOM_IN -> AnimState(alpha = e, scale = 0.25f + 0.75f * e)
                TextAnimation.ZOOM_OUT -> AnimState(alpha = e, scale = 1.6f - 0.6f * e)
                TextAnimation.POP -> AnimState(
                    alpha = min(1f, p * 3f),
                    scale = (0.3f + 0.7f * easeOutBack(p)).coerceAtLeast(0.05f),
                )
                TextAnimation.BOUNCE -> AnimState(
                    alpha = min(1f, p * 2f),
                    ty = -abs(sin(p * PI.toFloat() * 1.5f)) * h * 0.06f,
                    scale = 0.85f + 0.15f * e,
                )
                TextAnimation.TYPEWRITER -> AnimState(reveal = p)
                TextAnimation.SPIN -> AnimState(
                    alpha = e,
                    scale = 0.4f + 0.6f * e,
                    rotation = (1f - e) * 180f * dir,
                )
                TextAnimation.ELASTIC -> AnimState(
                    alpha = min(1f, p * 2f),
                    scale = (0.45f + 0.55f * easeOutElastic(p)).coerceAtLeast(0.05f),
                )
            }
        }

        private fun easeOutCubic(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            return 1f - (1f - x) * (1f - x) * (1f - x)
        }

        private fun easeOutBack(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            val c1 = 1.70158f
            val c3 = c1 + 1f
            return 1f + c3 * (x - 1f) * (x - 1f) * (x - 1f) + c1 * (x - 1f) * (x - 1f)
        }

        private fun easeOutElastic(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            if (x <= 0f) return 0f
            if (x >= 1f) return 1f
            val c4 = (2.0 * PI / 3.0).toFloat()
            return (2f.pow(-10f * x) * sin((x * 10f - 0.75f) * c4) + 1f)
        }
    }
}

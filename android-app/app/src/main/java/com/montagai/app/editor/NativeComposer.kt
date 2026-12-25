package com.montagai.app.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import com.montagai.app.data.AspectRatio
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.ExportSettings
import com.montagai.app.data.TimelineClip
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Builds native Media3 Compositions from the editor timeline.
 * The same Composition powers both the WYSIWYG preview and the MP4 export.
 */
class NativeComposer(private val context: Context) {
    private val cacheDir = File(context.cacheDir, "montage_composition").apply { mkdirs() }

    fun outputSize(project: EditorProject, settings: ExportSettings): Size {
        val shortSide = settings.resolution.coerceIn(360, 1080)
        val aspect = project.aspect
        val scale = shortSide / min(aspect.width, aspect.height).toFloat()
        return Size((aspect.width * scale).roundToLong().toInt(), (aspect.height * scale).roundToLong().toInt())
    }

    fun build(project: EditorProject, settings: ExportSettings, includeText: Boolean = true): Composition {
        val out = outputSize(project, settings)
        val total = max(1000L, TimelineEngine.durationMs(project))

        val visual = project.clips
            .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
            .sortedBy { it.startMs }
        val audio = project.clips
            .filter { it.type == ClipType.AUDIO }
            .sortedBy { it.startMs }

        val videoItems = mutableListOf<EditedMediaItem>()
        var cursor = 0L
        visual.forEach { clip ->
            val asset = project.media.firstOrNull { it.id == clip.mediaId }
            val path = asset?.filePath
            if (path == null || !File(path).exists()) return@forEach
            if (clip.startMs - cursor > 40L) {
                videoItems += gapItem(clip.startMs - cursor, project.bgColor.toInt())
            }
            val clipUs = clip.durationMs * 1000L
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(File(path)))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.sourceStartMs.coerceAtLeast(0L))
                        .apply {
                            if (clip.type != ClipType.IMAGE) {
                                val sourceEnd = clip.sourceStartMs + (clip.durationMs * clip.speed).roundToLong()
                                setEndPositionMs(max(sourceEnd, clip.sourceStartMs + 1L))
                            }
                        }
                        .build(),
                )
                .build()
            val builder = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(clipAudioEffects(clip), clipVideoEffects(clip)))
            // Only images need an explicit duration; media files carry their own duration.
            if (clip.type == ClipType.IMAGE) builder.setDurationUs(clipUs)
            if (abs(clip.speed - 1f) > 0.01f && clip.type != ClipType.IMAGE) {
                builder.setSpeed(constantSpeed(clip.speed))
            }
            if (!settings.includeAudio && clip.type == ClipType.VIDEO) {
                builder.setRemoveAudio(true)
            }
            videoItems += builder.build()
            cursor = max(cursor, clip.startMs + clip.durationMs)
        }
        if (videoItems.isEmpty()) {
            videoItems += gapItem(total, project.bgColor.toInt())
        } else if (total - cursor > 40L) {
            videoItems += gapItem(total - cursor, project.bgColor.toInt())
        }

        val audioItems = mutableListOf<EditedMediaItem>()
        var aCursor = 0L
        audio.forEach { clip ->
            val asset = project.media.firstOrNull { it.id == clip.mediaId }
            val path = asset?.filePath
            if (path == null || !File(path).exists()) return@forEach
            if (clip.startMs - aCursor > 40L) {
                audioItems += silenceItem(clip.startMs - aCursor)
            }
            val sourceEnd = clip.sourceStartMs + (clip.durationMs * clip.speed).roundToLong()
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(File(path)))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.sourceStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(max(sourceEnd, clip.sourceStartMs + 1L))
                        .build(),
                )
                .build()
            val builder = EditedMediaItem.Builder(mediaItem)
                .setRemoveVideo(true)
                .setEffects(Effects(clipAudioEffects(clip), emptyList()))
            if (abs(clip.speed - 1f) > 0.01f) builder.setSpeed(constantSpeed(clip.speed))
            audioItems += builder.build()
            aCursor = max(aCursor, clip.startMs + clip.durationMs)
        }
        if (audioItems.isEmpty()) {
            audioItems += silenceItem(total)
        } else if (total - aCursor > 40L) {
            audioItems += silenceItem(total - aCursor)
        }

        val globalEffects = mutableListOf<Effect>(
            Presentation.createForWidthAndHeight(out.width, out.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
        )
        if (includeText) {
            val overlays = project.clips.filter { it.type == ClipType.TEXT || it.type == ClipType.STICKER }
            if (overlays.isNotEmpty()) {
                globalEffects.add(OverlayEffect(listOf(TimelineCanvasOverlay(overlays, out.width, out.height))))
            }
        }

        return Composition.Builder(
            EditedMediaItemSequence.withVideoFrom(videoItems),
            EditedMediaItemSequence.withAudioFrom(audioItems),
        )
            .setEffects(Effects(emptyList(), globalEffects))
            .build()
    }

    private fun clipVideoEffects(clip: TimelineClip): List<Effect> = buildList {
        val f = clip.filter
        if (f != com.montagai.app.data.FilterPreset.NONE) {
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
        return listOf(VolumeFadeProcessor(clip.volume, clip.fadeInMs, clip.fadeOutMs, clip.durationMs))
    }

    private fun gapItem(durationMs: Long, color: Int): EditedMediaItem {
        val file = File(cacheDir, "gap_${color and 0xFFFFFF}.png")
        if (!file.exists()) {
            val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(color)
            FileOutputStream(file).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        return EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
            .setDurationUs(durationMs * 1000L)
            .build()
    }

    private fun silenceItem(durationMs: Long): EditedMediaItem {
        val ms = durationMs.coerceIn(200L, 600_000L)
        val file = File(cacheDir, "silence_${ms}ms.wav")
        if (!file.exists()) {
            val sampleRate = 48000
            val samples = (ms * sampleRate / 1000L).toInt()
            val dataSize = samples * 2
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1.toShort())
            header.putShort(1.toShort())
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2.toShort())
            header.putShort(16.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)
            FileOutputStream(file).use { out ->
                out.write(header.array())
                out.write(ByteArray(dataSize))
            }
        }
        return EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
            .setRemoveVideo(true)
            .build()
    }

    /** Native Canvas text/sticker overlay drawn onto exported frames at exact timestamps. */
    private class TimelineCanvasOverlay(
        private val clips: List<TimelineClip>,
        private val targetWidth: Int,
        private val targetHeight: Int,
    ) : CanvasOverlay(false) {
        private var canvasWidth = targetWidth
        private var canvasHeight = targetHeight

        override fun configure(outputSize: Size) {
            canvasWidth = outputSize.width
            canvasHeight = outputSize.height
            super.configure(Size(targetWidth, targetHeight))
        }

        override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
            val timeMs = presentationTimeUs / 1000L
            val shortSide = min(canvasWidth, canvasHeight).toFloat()
            val designScale = shortSide / 1080f
            for (clip in clips) {
                if (timeMs < clip.startMs || timeMs > clip.startMs + clip.durationMs) continue
                val elapsed = timeMs - clip.startMs
                var alpha = 1f
                if (clip.fadeInMs > 0 && elapsed < clip.fadeInMs) alpha *= elapsed / clip.fadeInMs.toFloat()
                if (clip.fadeOutMs > 0 && clip.durationMs - elapsed < clip.fadeOutMs) {
                    alpha *= (clip.durationMs - elapsed) / clip.fadeOutMs.toFloat()
                }
                val kf = TimelineEngine.parseKeyframes(clip.keyframesJson)
                    .lastOrNull { it.tMs <= elapsed }
                val x = (kf?.x ?: clip.x).coerceIn(0f, 1f)
                val y = (kf?.y ?: clip.y).coerceIn(0f, 1f)
                val scale = (kf?.scale ?: clip.scale).coerceIn(0.1f, 5f)
                val rotation = (kf?.rotation ?: clip.rotation)
                val cx = canvasWidth * x
                val cy = canvasHeight * y
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(rotation)
                canvas.scale(scale, scale)
                val opacity = (alpha * (kf?.opacity ?: 1f)).coerceIn(0f, 1f)
                val alphaInt = (opacity * 255f).roundToInt()

                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.alpha = alphaInt
                    color = clip.textColor.toInt()
                    textSize = (clip.fontSize * designScale).coerceIn(12f, 420f)
                    isFakeBoldText = clip.bold
                    textAlign = Paint.Align.CENTER
                    typeface = if (clip.type == ClipType.STICKER) Typeface.DEFAULT else Typeface.create("sans-serif", Typeface.NORMAL)
                }
                val lines = clip.text.split('\n')
                val lineHeight = paint.textSize * 1.25f
                val maxWidth = lines.maxOfOrNull { paint.measureText(it) } ?: 0f
                if (clip.bgEnabled) {
                    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.alpha = alphaInt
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
                    val yPos = -baselineOffset + index * lineHeight + paint.textSize * 0.35f
                    if (clip.strokeColor.toInt() != Color.TRANSPARENT) {
                        val stroke = Paint(paint).apply {
                            this.alpha = alphaInt
                            style = Paint.Style.STROKE
                            strokeWidth = paint.textSize * 0.07f
                            color = clip.strokeColor.toInt()
                        }
                        canvas.drawText(line, 0f, yPos, stroke)
                    }
                    canvas.drawText(line, 0f, yPos, paint)
                }
                canvas.restore()
            }
        }
    }

    private fun constantSpeed(speed: Float): SpeedParameters =
        SpeedParameters(object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float = speed
            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = Long.MAX_VALUE
        }, false)

    /** Applies clip volume + audio fade in/out to PCM samples. */
    private class VolumeFadeProcessor(
        private val volume: Float,
        private val fadeInMs: Long,
        private val fadeOutMs: Long,
        private val durationMs: Long,
    ) : BaseAudioProcessor() {
        private var positionFrames = 0L

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
                inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
            ) {
                throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
            }
            return inputAudioFormat
        }

        override fun isActive(): Boolean = abs(volume - 1f) > 0.001f || fadeInMs > 0 || fadeOutMs > 0

        override fun queueInput(inputBuffer: ByteBuffer) {
            val bytesPerFrame = inputAudioFormat.bytesPerFrame
            val frames = inputBuffer.remaining() / bytesPerFrame
            val out = replaceOutputBuffer(inputBuffer.remaining())
            if (!isActive() || frames == 0) {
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
}

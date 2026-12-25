package com.montagai.app.ai

import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Base64
import android.util.Log
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.editor.TimelineEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One JPEG frame ready to be attached to a vision-capable chat message. */
data class FrameImage(val label: String, val base64Jpeg: String)

/** A frame sampled from the timeline at [timelineMs] (source position [sourceMs] inside the file). */
data class FrameSample(
    val timelineMs: Long,
    val sourceMs: Long,
    val base64Jpeg: String,
    val clipId: String = "",
    val mediaId: String = "",
)

/**
 * On-device media understanding used by the AI assistant so it can actually SEE and HEAR the video:
 *  - frame extraction (JPEG base64) for vision models;
 *  - PCM decoding of the audio track (for speech-to-text and loudness analysis);
 *  - motion / brightness / loudness analysis to find silent and static ("boring") ranges.
 */
object MediaInspector {
    private const val TAG = "MediaInspector"
    const val TARGET_RATE = 16000

    data class Window(val tMs: Long, val motion: Float, val luma: Float, val db: Float)

    data class Analysis(
        val durationMs: Long,
        val stepMs: Long,
        val hasVideo: Boolean,
        val windows: List<Window>,
        val silent: List<LongRange>,
        val static: List<LongRange>,
        val cuts: List<Long>,
    )

    fun clock(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%04.1f", safe / 60000, (safe % 60000) / 1000.0)
    }

    /* -------------------- frames -------------------- */

    fun extractFrameBase64(filePath: String, timeMs: Long, maxSide: Int = 512, quality: Int = 72): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            val frame = retriever.getFrameAtTime(
                timeMs.coerceAtLeast(0L) * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            ) ?: return null
            val scaled = scaleDown(frame, maxSide)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== frame) scaled.recycle()
            frame.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (t: Throwable) {
            Log.w(TAG, "frame extract failed: ${t.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDown(src: Bitmap, maxSide: Int): Bitmap {
        val longSide = max(src.width, src.height)
        if (longSide <= maxSide) return src
        val scale = maxSide.toFloat() / longSide
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /**
     * Builds a compact storyboard of the project: [maxFrames] frames spread over the timeline so a
     * vision model can "watch" the video. Images are sampled once each.
     */
    fun storyboard(project: EditorProject, maxFrames: Int = 6, maxSide: Int = 512): List<FrameSample> {
        val duration = TimelineEngine.durationMs(project)
        if (duration <= 0L) return emptyList()
        val visual = project.clips
            .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
            .sortedBy { it.startMs }
        if (visual.isEmpty()) return emptyList()
        val n = maxFrames.coerceIn(1, 8)
        val out = mutableListOf<FrameSample>()
        val seen = mutableSetOf<String>()
        for (i in 0 until n) {
            val t = ((i + 0.5) * duration / n).toLong()
            val clip = visual.firstOrNull { t >= it.startMs && t < it.startMs + it.durationMs } ?: continue
            val asset = project.media.firstOrNull { it.id == clip.mediaId } ?: continue
            val srcMs = if (clip.type == ClipType.IMAGE) {
                0L
            } else {
                clip.sourceStartMs + ((t - clip.startMs) * clip.speed).toLong()
            }
            val key = asset.id + ":" + (srcMs / 500L)
            if (!seen.add(key)) continue
            val b64 = extractFrameBase64(asset.filePath, srcMs, maxSide) ?: continue
            out += FrameSample(timelineMs = t, sourceMs = srcMs, base64Jpeg = b64, clipId = clip.id, mediaId = asset.id)
        }
        return out
    }

    /* -------------------- probes -------------------- */

    fun probeDurationMs(filePath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(filePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (t: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun hasVideoTrack(filePath: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(filePath)
            (0 until extractor.trackCount).any { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
        } catch (t: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    /* -------------------- audio decoding -------------------- */

    /**
     * Decodes the first audio track of [src] to mono float PCM at [TARGET_RATE] (16 kHz) and feeds
     * chunks to [onChunk] with the chunk's presentation time in ms. Returns decoded duration in ms
     * (0 when the file has no audio track).
     */
    fun decodeToMono16k(
        src: File,
        maxDurationMs: Long = 15 * 60_000L,
        onChunk: (FloatArray, Int, Long) -> Unit,
    ): Long {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var totalOut = 0L
        try {
            extractor.setDataSource(src.absolutePath)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track < 0 || fmt == null) return 0L
            extractor.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return 0L
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            var inRate = runCatching { fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(TARGET_RATE).coerceIn(8000, 96000)
            var channels = runCatching { fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(1).coerceIn(1, 8)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler = PcmResampler(inRate)

            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            val outFloats = FloatArray(16384)
            var lastPts = 0L
            var guard = 0

            while (!outputEos && guard++ < 2_000_000) {
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf == null) {
                            inputEos = true
                        } else {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    inRate = runCatching { of.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(inRate).coerceIn(8000, 96000)
                    channels = runCatching { of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(channels).coerceIn(1, 8)
                    if (android.os.Build.VERSION.SDK_INT >= 24 && of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        encoding = runCatching { of.getInteger(MediaFormat.KEY_PCM_ENCODING) }.getOrDefault(encoding)
                    }
                    resampler = PcmResampler(inRate)
                } else if (outIdx >= 0) {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val mono = pcmToMono(buf, channels, encoding)
                        if (mono != null && mono.isNotEmpty()) {
                            val produced = resampler.process(mono, mono.size, outFloats)
                            if (produced > 0) {
                                val ptsMs = if (info.presentationTimeUs > 0L) info.presentationTimeUs / 1000L else lastPts
                                lastPts = ptsMs
                                onChunk(outFloats, produced, ptsMs)
                                totalOut += produced
                                if (ptsMs > maxDurationMs) outputEos = true
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEos = true
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputEos) {
                    // Decoder drained without EOS flag — stop.
                    outputEos = true
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "audio decode failed: ${t.message}")
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
        return totalOut * 1000L / TARGET_RATE
    }

    private fun pcmToMono(buf: ByteBuffer, channels: Int, encoding: Int): FloatArray? {
        return try {
            when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val fb = buf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                    val frames = fb.remaining() / channels
                    if (frames <= 0) return null
                    FloatArray(frames) { i ->
                        var sum = 0f
                        for (c in 0 until channels) sum += fb.get(i * channels + c)
                        sum / channels
                    }
                }
                AudioFormat.ENCODING_PCM_8BIT -> {
                    val d = buf.duplicate()
                    val base = d.position()
                    val frames = d.remaining() / channels
                    if (frames <= 0) return null
                    FloatArray(frames) { i ->
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += (((d.get(base + i * channels + c).toInt()) and 0xFF) - 128) / 128f
                        }
                        sum / channels
                    }
                }
                else -> {
                    val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val frames = sb.remaining() / channels
                    if (frames <= 0) return null
                    FloatArray(frames) { i ->
                        var sum = 0f
                        for (c in 0 until channels) sum += sb.get(i * channels + c) / 32768f
                        sum / channels
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "pcm conversion failed: ${t.message}")
            null
        }
    }

    /** Decodes [src]'s audio to a 16 kHz mono 16-bit WAV file at [out]. Returns duration in ms. */
    fun writeWav(src: File, out: File, maxDurationMs: Long = 12 * 60_000L): Long {
        out.parentFile?.mkdirs()
        val raf = RandomAccessFile(out, "rw")
        var dataBytes = 0L
        var durationMs = 0L
        try {
            raf.setLength(0L)
            raf.write(ByteArray(44))
            val bytes = ByteArray(16384)
            durationMs = decodeToMono16k(src, maxDurationMs) { chunk, n, _ ->
                var bi = 0
                var i = 0
                while (i < n) {
                    val v = (chunk[i].coerceIn(-1f, 1f) * 32767f).toInt()
                    bytes[bi++] = (v and 0xFF).toByte()
                    bytes[bi++] = ((v shr 8) and 0xFF).toByte()
                    if (bi >= bytes.size - 2) {
                        raf.write(bytes, 0, bi)
                        dataBytes += bi
                        bi = 0
                    }
                    i++
                }
                if (bi > 0) {
                    raf.write(bytes, 0, bi)
                    dataBytes += bi
                }
            }
            raf.seek(0L)
            raf.write(wavHeader(TARGET_RATE, 1, 16, dataBytes))
        } finally {
            runCatching { raf.close() }
        }
        return durationMs
    }

    private fun wavHeader(sampleRate: Int, channels: Int, bits: Int, dataBytes: Long): ByteArray {
        val byteRate = sampleRate * channels * bits / 8
        val blockAlign = channels * bits / 8
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray())
        h.putInt((36 + dataBytes).toInt())
        h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray())
        h.putInt(16)
        h.putShort(1)
        h.putShort(channels.toShort())
        h.putInt(sampleRate)
        h.putInt(byteRate)
        h.putShort(blockAlign.toShort())
        h.putShort(bits.toShort())
        h.put("data".toByteArray())
        h.putInt(dataBytes.toInt())
        return h.array()
    }

    /* -------------------- analysis -------------------- */

    /**
     * Analyses the file: per-window motion (0..255 mean luma delta), brightness and loudness (dBFS).
     * [sensitivity] 0..1 scales the "static" threshold (higher = keeps more).
     */
    fun analyze(
        filePath: String,
        durationMs: Long,
        sensitivity: Float = 0.5f,
        onProgress: (String) -> Unit = {},
    ): Analysis {
        val file = File(filePath)
        val dur = if (durationMs > 0L) durationMs else probeDurationMs(filePath)
        if (dur <= 0L || !file.exists()) {
            return Analysis(0L, 500L, false, emptyList(), emptyList(), emptyList(), emptyList())
        }
        val step = if (dur > 180_000L) 1000L else 500L
        val count = ((dur + step - 1) / step).toInt().coerceIn(1, 2400)
        val hasVideo = hasVideoTrack(filePath)

        onProgress("تحليل الصوت...")
        val sums = DoubleArray(count)
        val perWindow = (TARGET_RATE * step / 1000L).toInt().coerceAtLeast(1)
        var anyAudio = false
        decodeToMono16k(file, maxDurationMs = dur + 1000L) { chunk, n, ptsMs ->
            anyAudio = true
            val base = (ptsMs * TARGET_RATE / 1000L).toInt()
            for (i in 0 until n) {
                val w = (base + i) / perWindow
                if (w in 0 until count) sums[w] += (chunk[i] * chunk[i]).toDouble()
            }
        }

        val motion = FloatArray(count)
        val luma = FloatArray(count)
        if (hasVideo) {
            onProgress("تحليل اللقطات...")
            // Sample at most ~200 frames even for long videos.
            val every = max(1, ((count / 200)).coerceAtLeast(1))
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                var prev: IntArray? = null
                var lastMotion = 0f
                var lastLuma = 0f
                for (w in 0 until count) {
                    if (w % every != 0) {
                        motion[w] = lastMotion
                        luma[w] = lastLuma
                        continue
                    }
                    val bmp = retriever.getFrameAtTime(w * step * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp == null) {
                        motion[w] = lastMotion
                        luma[w] = lastLuma
                        continue
                    }
                    val grid = lumaGrid(bmp)
                    bmp.recycle()
                    var sum = 0f
                    for (v in grid) sum += v
                    lastLuma = sum / grid.size
                    if (prev != null) {
                        var d = 0f
                        for (i in grid.indices) d += abs(grid[i] - prev!![i])
                        lastMotion = d / grid.size
                    }
                    motion[w] = lastMotion
                    luma[w] = lastLuma
                    prev = grid
                }
            } catch (t: Throwable) {
                Log.w(TAG, "video sampling failed: ${t.message}")
            } finally {
                runCatching { retriever.release() }
            }
        }

        val windows = (0 until count).map { w ->
            val rms = sqrt(sums[w] / perWindow).toFloat()
            val db = if (anyAudio) (20f * log10(rms + 1e-5f)).coerceIn(-60f, 0f) else -60f
            Window(w * step, motion[w], luma[w], db)
        }

        val silent = rangesWhere(windows, step) { it.db < -40f }.filter { it.last + 1 - it.first >= 1200L }
        val motionThreshold = 0.8f + sensitivity.coerceIn(0f, 1f) * 1.6f
        val static = if (hasVideo) {
            rangesWhere(windows, step) { it.motion in 0f..motionThreshold }.filter { it.last + 1 - it.first >= 2000L }
        } else emptyList()
        val moving = windows.map { it.motion }.filter { it > 0.05f }
        val avgMotion = if (moving.isEmpty()) 0f else moving.average().toFloat()
        val cutThreshold = max(8f, avgMotion * 3f)
        val cuts = windows.filter { it.motion > cutThreshold }.map { it.tMs }.take(60)

        return Analysis(dur, step, hasVideo, windows, silent, static, cuts)
    }

    private fun lumaGrid(src: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(src, 32, 32, true)
        val px = IntArray(32 * 32)
        small.getPixels(px, 0, 32, 0, 0, 32, 32)
        if (small !== src) small.recycle()
        return IntArray(px.size) { i ->
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            (r * 77 + g * 150 + b * 29) shr 8
        }
    }

    private fun rangesWhere(windows: List<Window>, step: Long, pred: (Window) -> Boolean): List<LongRange> {
        val out = mutableListOf<LongRange>()
        var start = -1L
        var last = -1L
        for (w in windows) {
            if (pred(w)) {
                if (start < 0) start = w.tMs
                last = w.tMs
            } else if (start >= 0) {
                out += start until (last + step)
                start = -1L
            }
        }
        if (start >= 0) out += start until (last + step)
        return out
    }

    /** Compact human/model readable metric line for a window. */
    fun metricLine(w: Window): String =
        String.format(Locale.US, "%s m=%.1f b=%.0f db=%.0f", clock(w.tMs), w.motion, w.luma, w.db)
}

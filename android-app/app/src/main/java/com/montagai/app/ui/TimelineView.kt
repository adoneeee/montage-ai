package com.montagai.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.TimelineEngine
import com.montagai.app.ui.theme.Cyan400
import com.montagai.app.ui.theme.Ink600
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Rose400
import com.montagai.app.ui.theme.Violet400
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val TL_BG = Color(0xFF0D0E14)
private val TL_LANE = Color(0xFF1B1C27)
private val TL_RULER_TEXT = Color(0xFFB9BDD0)
private val TL_DOT = Color(0xFF6B7088)

private const val RULER_H = 24f
private const val MAIN_TOP = 28f
private const val MAIN_H = 58f
private const val OVERLAY_H = 28f
private const val AUDIO_H = 28f
private const val ROW_GAP = 4f
private const val BOTTOM_PAD = 8f

/**
 * CapCut-style timeline:
 *  - the playhead is fixed at the horizontal centre of the screen, and the ruler + clips scroll
 *    underneath it (scrolling = scrubbing, exactly like CapCut);
 *  - a time ruler with second labels sits directly above the tracks, and the current/total time is
 *    pinned at the top-left;
 *  - the main track is a real filmstrip of thumbnails with rounded clips, speed badges, trim
 *    handles when selected, and a "+" button at the end of the track;
 *  - text / sticker / shape / drawing overlays and audio get their own compact rows below.
 */
@Composable
fun TimelineView(
    project: EditorProject,
    playheadMs: Long,
    playing: Boolean,
    selectedClipId: String?,
    pxPerSec: Float,
    onSeek: (Long) -> Unit,
    onSelect: (String) -> Unit,
    onTrim: (String, String, Long) -> Unit,
    onMove: (String, Long) -> Unit,
    onAdd: () -> Unit,
) {
    val density = LocalDensity.current
    val pxPerSecPx = pxPerSec * density.density
    val duration = TimelineEngine.durationMs(project)
    val scroll = rememberScrollState()

    val mainClips = remember(project.clips) {
        project.clips.filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }.sortedBy { it.startMs }
    }
    val overlayClips = remember(project.clips) {
        project.clips.filter { TimelineEngine.isOverlayType(it.type) }.sortedBy { it.startMs }
    }
    val audioClips = remember(project.clips) {
        project.clips.filter { it.type == ClipType.AUDIO }.sortedBy { it.startMs }
    }
    val hasOverlay = overlayClips.isNotEmpty()
    val hasAudio = audioClips.isNotEmpty()
    val overlayTop = MAIN_TOP + MAIN_H + ROW_GAP
    val audioTop = if (hasOverlay) overlayTop + OVERLAY_H + ROW_GAP else MAIN_TOP + MAIN_H + ROW_GAP
    val totalH = when {
        hasAudio -> audioTop + AUDIO_H + BOTTOM_PAD
        hasOverlay -> overlayTop + OVERLAY_H + BOTTOM_PAD
        else -> MAIN_TOP + MAIN_H + BOTTOM_PAD
    }
    val mainEndMs = mainClips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L

    // Scrolling the timeline scrubs the playhead, like CapCut.
    var lastScrubMs by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(scroll, pxPerSecPx, duration) {
        snapshotFlow { scroll.value to scroll.isScrollInProgress }.collect { (value, dragging) ->
            if (dragging && pxPerSecPx > 0f) {
                val ms = (value / pxPerSecPx * 1000f).toLong().coerceIn(0L, duration.coerceAtLeast(0L))
                if (abs(ms - lastScrubMs) >= 8L) {
                    lastScrubMs = ms
                    onSeek(ms)
                }
            }
        }
    }
    // Keep the timeline scrolled to the playhead (during playback and external seeks).
    LaunchedEffect(playheadMs, playing, pxPerSecPx, duration, project.id) {
        // Never fight the finger: while the user is dragging the ruler/clips, their scroll position
        // is the source of truth (it drives onSeek above).
        if (scroll.isScrollInProgress) return@LaunchedEffect
        val target = (playheadMs / 1000f * pxPerSecPx).roundToInt().coerceAtLeast(0)
        if (abs(scroll.value - target) > 2) scroll.scrollTo(target)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(totalH.dp)
                .background(TL_BG),
        ) {
            val viewportPx = constraints.maxWidth.toFloat()
            val centerX = viewportPx / 2f
            val durationPx = duration / 1000f * pxPerSecPx
            val contentWidthPx = viewportPx + durationPx
            val contentWidthDp = with(density) { contentWidthPx.toDp() }

            Box(
                Modifier
                    .fillMaxSize()
                    .horizontalScroll(scroll),
            ) {
                Box(Modifier.width(contentWidthDp).height(totalH.dp)) {
                    // ---- Time ruler ----
                    val textMeasurer = rememberTextMeasurer()
                    Canvas(
                        Modifier
                            .width(contentWidthDp)
                            .height(RULER_H.dp)
                            .pointerInput(pxPerSecPx, duration) {
                                detectTapGestures { offset ->
                                    val ms = ((offset.x - centerX) / pxPerSecPx * 1000f).toLong()
                                    onSeek(ms.coerceIn(0L, duration.coerceAtLeast(0L)))
                                }
                            },
                    ) {
                        val stepMs = when {
                            pxPerSecPx >= 96f -> 1000L
                            pxPerSecPx >= 52f -> 2000L
                            pxPerSecPx >= 26f -> 5000L
                            else -> 10_000L
                        }
                        val stepPx = stepMs / 1000f * pxPerSecPx
                        // thin baseline
                        drawLine(Color(0xFF232532), Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
                        var t = 0L
                        while (t <= duration + stepMs && stepPx > 4f) {
                            val x = centerX + t / 1000f * pxPerSecPx
                            if (x in -80f..size.width + 80f) {
                                val layout = textMeasurer.measure(
                                    AnnotatedString(formatTime(t)),
                                    style = TextStyle(fontSize = 10.sp, color = TL_RULER_TEXT, fontWeight = FontWeight.Medium),
                                )
                                drawText(layout, topLeft = Offset(x + 4.dp.toPx(), 3.dp.toPx()))
                                // CapCut's little dot between second labels
                                drawCircle(TL_DOT, radius = 1.2.dp.toPx(), center = Offset(x + stepPx / 2f, size.height * 0.62f))
                            }
                            t += stepMs
                        }
                    }

                    // ---- Track lanes ----
                    Canvas(
                        Modifier
                            .width(contentWidthDp)
                            .height(totalH.dp)
                            .pointerInput(pxPerSecPx, duration) {
                                detectTapGestures { offset ->
                                    if (offset.y > RULER_H * density.density) {
                                        val ms = ((offset.x - centerX) / pxPerSecPx * 1000f).toLong()
                                        onSeek(ms.coerceIn(0L, duration.coerceAtLeast(0L)))
                                    }
                                }
                            },
                    ) {
                        val laneStart = (centerX - 4.dp.toPx()).coerceAtLeast(0f)
                        val laneEnd = centerX + (durationPx).coerceAtLeast(40.dp.toPx()) + 4.dp.toPx()
                        fun lane(topDp: Float, hDp: Float) {
                            drawRoundRect(
                                color = TL_LANE,
                                topLeft = Offset(laneStart, topDp.dp.toPx()),
                                size = Size((laneEnd - laneStart).coerceAtLeast(8f), hDp.dp.toPx()),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
                            )
                        }
                        lane(MAIN_TOP, MAIN_H)
                        if (hasOverlay) lane(overlayTop, OVERLAY_H)
                        if (hasAudio) lane(audioTop, AUDIO_H)
                    }

                    // ---- Main track clips (filmstrip) ----
                    mainClips.forEach { clip ->
                        val asset = project.media.firstOrNull { it.id == clip.mediaId }
                        ClipBlock(
                            clip = clip,
                            asset = asset,
                            pxPerSecPx = pxPerSecPx,
                            centerX = centerX,
                            topDp = MAIN_TOP,
                            heightDp = MAIN_H,
                            mainTrack = true,
                            selected = clip.id == selectedClipId,
                            onSelect = { onSelect(clip.id) },
                            onTrim = { edge, newTime -> onTrim(clip.id, edge, newTime) },
                            onMove = { newStart -> onMove(clip.id, newStart) },
                        )
                    }

                    // ---- "+" button at the end of the main track ----
                    val plusXPx = centerX + mainEndMs / 1000f * pxPerSecPx + with(density) { 8.dp.toPx() }
                    Box(
                        Modifier
                            .offset(x = with(density) { plusXPx.toDp() }, y = (MAIN_TOP + (MAIN_H - 34f) / 2f).dp)
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFFF4F5FA))
                            .clickable { onAdd() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = Color(0xFF111111), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }

                    // ---- Overlay track (text / sticker / shape / drawing) ----
                    if (hasOverlay) {
                        overlayClips.forEach { clip ->
                            ClipBlock(
                                clip = clip,
                                asset = null,
                                pxPerSecPx = pxPerSecPx,
                                centerX = centerX,
                                topDp = overlayTop,
                                heightDp = OVERLAY_H,
                                mainTrack = false,
                                selected = clip.id == selectedClipId,
                                onSelect = { onSelect(clip.id) },
                                onTrim = { edge, newTime -> onTrim(clip.id, edge, newTime) },
                                onMove = { newStart -> onMove(clip.id, newStart) },
                            )
                        }
                    }

                    // ---- Audio track ----
                    if (hasAudio) {
                        audioClips.forEach { clip ->
                            val asset = project.media.firstOrNull { it.id == clip.mediaId }
                            ClipBlock(
                                clip = clip,
                                asset = asset,
                                pxPerSecPx = pxPerSecPx,
                                centerX = centerX,
                                topDp = audioTop,
                                heightDp = AUDIO_H,
                                mainTrack = false,
                                selected = clip.id == selectedClipId,
                                onSelect = { onSelect(clip.id) },
                                onTrim = { edge, newTime -> onTrim(clip.id, edge, newTime) },
                                onMove = { newStart -> onMove(clip.id, newStart) },
                            )
                        }
                    }
                }
            }

            // ---- Fixed centre playhead (spans ruler + tracks) ----
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .width(1.5.dp)
                    .height(totalH.dp)
                    .background(Color.White),
            )
            // tiny cap at the top of the playhead
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-2).dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )

            // ---- Pinned current / total time (CapCut style) ----
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .background(TL_BG.copy(alpha = 0.92f), RoundedCornerShape(bottomEnd = 8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    formatTime(playheadMs),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "/ ${formatTime(duration)}",
                    color = TL_RULER_TEXT,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun ClipBlock(
    clip: TimelineClip,
    asset: MediaAsset?,
    pxPerSecPx: Float,
    centerX: Float,
    topDp: Float,
    heightDp: Float,
    mainTrack: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onTrim: (String, Long) -> Unit,
    onMove: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val densityValue = density.density
    val baseXPx = centerX + clip.startMs / 1000f * pxPerSecPx
    val widthPx = (clip.durationMs / 1000f * pxPerSecPx).coerceAtLeast(18f * densityValue)

    var dragPx by remember(clip.id) { mutableFloatStateOf(0f) }
    var dragMode by remember(clip.id) { mutableStateOf("move") }
    val visualX = if (dragMode == "move" || dragMode == "start") baseXPx + dragPx else baseXPx
    val visualWidthPx = when (dragMode) {
        "start" -> (widthPx - dragPx).coerceAtLeast(18f * densityValue)
        "end" -> (widthPx + dragPx).coerceAtLeast(18f * densityValue)
        else -> widthPx
    }

    val baseColor = when (clip.type) {
        ClipType.VIDEO -> Violet400
        ClipType.IMAGE -> Cyan400
        ClipType.AUDIO -> Color(0xFF3BB273)
        ClipType.TEXT -> Rose400
        ClipType.STICKER -> Color(0xFFFFB85C)
        ClipType.SHAPE -> Color(clip.textColor.toInt() or 0xFF000000.toInt())
        ClipType.DRAW -> Color(0xFF4CD4E8)
    }

    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .offset(x = with(density) { visualX.toDp() }, y = topDp.dp)
            .width(with(density) { visualWidthPx.toDp() })
            .height(heightDp.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.border(2.dp, Color.White, shape)
                else Modifier.border(0.6.dp, Color(0x33FFFFFF), shape),
            )
            .clickable { onSelect() }
            .pointerInput(clip.id, clip.startMs, clip.durationMs, pxPerSecPx) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragPx = 0f
                        dragMode = when {
                            mainTrack && offset.x < 26f * densityValue -> "start"
                            mainTrack && offset.x > size.width - 26f * densityValue -> "end"
                            else -> "move"
                        }
                    },
                    onDragEnd = {
                        val deltaMs = (dragPx / pxPerSecPx * 1000L).roundToLong()
                        when (dragMode) {
                            "start" -> onTrim(
                                "start",
                                (clip.startMs + deltaMs).coerceIn(0L, clip.startMs + clip.durationMs - 200L),
                            )
                            "end" -> onTrim(
                                "end",
                                (clip.startMs + clip.durationMs + deltaMs).coerceAtLeast(clip.startMs + 200L),
                            )
                            else -> onMove((clip.startMs + deltaMs).coerceAtLeast(0L))
                        }
                        dragPx = 0f
                        dragMode = "move"
                    },
                    onDragCancel = {
                        dragPx = 0f
                        dragMode = "move"
                    },
                ) { change, dragAmount ->
                    dragPx += dragAmount.x
                    change.consume()
                }
            },
    ) {
        if (mainTrack) {
            // Filmstrip of thumbnails across the clip (CapCut style).
            val tileCount = (with(density) { visualWidthPx.toDp().value } / 44f).roundToInt().coerceIn(1, 6)
            val thumbs = rememberClipThumbs(clip, asset, tileCount)
            if (thumbs.isNotEmpty()) {
                Row(Modifier.fillMaxSize()) {
                    thumbs.forEach { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            } else {
                Box(Modifier.fillMaxSize().background(baseColor.copy(alpha = 0.45f)))
            }
            // speed badge (e.g. 4.5x) like CapCut
            if (abs(clip.speed - 1f) > 0.01f) {
                val label = if (abs(clip.speed - clip.speed.roundToInt()) < 0.05f) "${clip.speed.roundToInt()}x" else String.format(java.util.Locale.US, "%.1fx", clip.speed)
                Text(
                    label,
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(3.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        } else {
            val bg = if (clip.type == ClipType.AUDIO) baseColor.copy(alpha = 0.85f) else baseColor.copy(alpha = 0.28f)
            Row(
                Modifier
                    .fillMaxSize()
                    .background(bg)
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val glyph = when (clip.type) {
                    ClipType.TEXT -> "T"
                    ClipType.STICKER -> "☺"
                    ClipType.SHAPE -> "◆"
                    ClipType.DRAW -> "✎"
                    ClipType.AUDIO -> "♪"
                    else -> ""
                }
                Text(glyph, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    when (clip.type) {
                        ClipType.AUDIO -> asset?.name ?: "صوت"
                        ClipType.DRAW -> "رسم"
                        ClipType.STICKER -> clip.text
                        ClipType.SHAPE -> clip.text.ifBlank { "شكل" }
                        else -> clip.text.ifBlank { "نص" }
                    },
                    color = Color.White,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Trim handles on the selected main clip (CapCut's white bars).
        if (selected && mainTrack) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(Color.White),
            )
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(Color.White),
            )
        }
    }
}

/* -------------------- Thumbnail filmstrip cache -------------------- */

private val thumbCache = object : LruCache<String, List<Bitmap>>(18) {}

private fun loadThumbs(asset: MediaAsset, clip: TimelineClip, count: Int): List<Bitmap> {
    val path = asset.filePath
    if (path.isBlank()) return emptyList()
    val key = "$path|${clip.sourceStartMs}|${clip.durationMs}|${clip.speed}|$count"
    thumbCache.get(key)?.let { return it }
    val result = runCatching {
        if (asset.type == ClipType.IMAGE || clip.type == ClipType.IMAGE) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            val bmp = BitmapFactory.decodeFile(path, opts)
            if (bmp != null) listOf(bmp) else emptyList()
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(path)
                val out = mutableListOf<Bitmap>()
                val span = (clip.durationMs * clip.speed).roundToLong().coerceAtLeast(1L)
                for (i in 0 until count) {
                    val tMs = clip.sourceStartMs + span * i / count
                    val frame = retriever.getFrameAtTime(
                        (tMs.coerceAtLeast(0L)) * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    ) ?: continue
                    out += Bitmap.createScaledBitmap(frame, 144, 144, true).also {
                        if (it !== frame) frame.recycle()
                    }
                }
                out
            } finally {
                runCatching { retriever.release() }
            }
        }
    }.getOrDefault(emptyList())
    if (result.isNotEmpty()) thumbCache.put(key, result)
    return result
}

@Composable
private fun rememberClipThumbs(clip: TimelineClip, asset: MediaAsset?, count: Int): List<Bitmap> {
    val path = asset?.filePath ?: ""
    val state = produceState(
        emptyList<Bitmap>(),
        clip.id,
        clip.sourceStartMs,
        clip.durationMs,
        count,
        path,
    ) {
        value = if (asset == null || path.isBlank()) emptyList()
        else withContext(Dispatchers.IO) { runCatching { loadThumbs(asset, clip, count) }.getOrDefault(emptyList()) }
    }
    return state.value
}

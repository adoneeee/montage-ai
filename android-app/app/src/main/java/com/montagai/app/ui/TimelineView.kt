package com.montagai.app.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.TimelineEngine
import com.montagai.app.ui.theme.Cyan400
import com.montagai.app.ui.theme.Ink600
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Ink800
import com.montagai.app.ui.theme.Rose400
import com.montagai.app.ui.theme.Violet500
import kotlin.math.roundToLong

private val TRACK_ROWS = listOf(
    "نصوص" to listOf(TimelineEngine.TRACK_TEXT, TimelineEngine.TRACK_OVERLAY),
    "رئيسي" to listOf(TimelineEngine.TRACK_MAIN),
    "صوت" to listOf(TimelineEngine.TRACK_AUDIO),
)

private const val ROW_HEIGHT = 46
private const val RULER_HEIGHT = 28
private const val LABEL_WIDTH = 50

/**
 * Clean timeline: fixed track labels on the right (RTL), a scrollable time ruler glued to the tracks,
 * a visible playhead, thumbnails, and drag-to-trim / drag-to-move with correct density math.
 * The transport/time bar lives above this widget (see EditorScreen).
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
) {
    val duration = TimelineEngine.durationMs(project).coerceAtLeast(1000L)
    val density = LocalDensity.current.density
    val pxPerSecPx = pxPerSec * density
    val totalWidth = ((duration / 1000f * pxPerSec) + 120f).dp
    val scroll = rememberScrollState()
    val tracksHeight = (ROW_HEIGHT * TRACK_ROWS.size).dp

    // Keep the playhead visible while playing.
    LaunchedEffect(playheadMs, playing) {
        if (!playing) return@LaunchedEffect
        val viewport = scroll.viewportSize
        if (viewport <= 0) return@LaunchedEffect
        val x = (playheadMs / 1000f * pxPerSecPx).toInt()
        val margin = (70 * density).toInt()
        if (x < scroll.value + margin || x > scroll.value + viewport - margin) {
            scroll.scrollTo((x - viewport / 3).coerceAtLeast(0))
        }
    }

    // The timeline canvas is always LTR (like CapCut), even in Arabic RTL locales:
    // Modifier.offset is mirrored in RTL, which would put the ruler/clips/playhead in the wrong place.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier
                .fillMaxWidth()
                .height((RULER_HEIGHT + ROW_HEIGHT * TRACK_ROWS.size).dp)
                .background(Ink800),
        ) {
        // Ruler + tracks share one horizontal scroll so the time scale stays glued to the clips
        Column(Modifier.weight(1f).horizontalScroll(scroll)) {
            Box(
                modifier = Modifier
                    .width(totalWidth)
                    .height(RULER_HEIGHT.dp)
                    .background(Ink700)
                    .pointerInput(pxPerSecPx, duration) {
                        detectTapGestures { offset ->
                            onSeek(((offset.x / pxPerSecPx) * 1000f).toLong().coerceIn(0L, duration))
                        }
                    }
                    .pointerInput(pxPerSecPx, duration) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                onSeek(((offset.x / pxPerSecPx) * 1000f).toLong().coerceIn(0L, duration))
                            },
                            onDrag = { change, _ ->
                                onSeek(((change.position.x / pxPerSecPx) * 1000f).toLong().coerceIn(0L, duration))
                            },
                        )
                    },
            ) {
                val stepSec = if (pxPerSec >= 120f) 1 else if (pxPerSec >= 60f) 2 else 5
                var t = 0
                while (t * 1000L <= duration + stepSec * 1000L) {
                    Box(
                        Modifier
                            .offset(x = (t * pxPerSec).dp)
                            .width(1.dp)
                            .height(if (t % (stepSec * 2) == 0) 13.dp else 7.dp)
                            .align(Alignment.BottomStart)
                            .background(Color(0xFF4A4E64)),
                    )
                    Text(
                        formatTime(t * 1000L),
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = (t * pxPerSec + 3).dp, y = 2.dp),
                    )
                    t += stepSec
                }
                // Big, visible playhead handle in the ruler
                Box(
                    Modifier
                        .offset(x = (playheadMs / 1000f * pxPerSec - 6).dp)
                        .width(12.dp)
                        .height(RULER_HEIGHT.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Rose400),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .width(2.dp)
                            .height(RULER_HEIGHT.dp)
                            .background(Color.White),
                    )
                }
            }

            Box(modifier = Modifier.width(totalWidth).background(Ink700)) {
                TRACK_ROWS.forEach { (_, trackIndexes) ->
                    Box(
                        Modifier
                            .height(ROW_HEIGHT.dp)
                            .fillMaxWidth()
                            .border(0.5.dp, Color(0xFF2E3142)),
                    ) {
                        project.clips.filter { it.trackIndex in trackIndexes }.forEach { clip ->
                            ClipBlock(
                                clip = clip,
                                project = project,
                                pxPerSec = pxPerSec,
                                selected = clip.id == selectedClipId,
                                onSelect = { onSelect(clip.id) },
                                onTrim = { edge, newTime -> onTrim(clip.id, edge, newTime) },
                                onMove = { newStart -> onMove(clip.id, newStart) },
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .offset(x = (playheadMs / 1000f * pxPerSec - 1).dp)
                        .width(2.dp)
                        .height(tracksHeight)
                        .background(Rose400),
                )
            }
        }
        // Fixed labels column (never scrolls away)
        Column(Modifier.width(LABEL_WIDTH.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(RULER_HEIGHT.dp)
                    .background(Ink700),
                contentAlignment = Alignment.Center,
            ) {
                Text("الوقت", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TRACK_ROWS.forEach { (label, _) ->
                Box(
                    Modifier
                        .height(ROW_HEIGHT.dp)
                        .fillMaxWidth()
                        .background(Ink600)
                        .border(0.5.dp, Color(0xFF2E3142))
                        .padding(2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }

        }
    }
}

@Composable
private fun ClipBlock(
    clip: TimelineClip,
    project: EditorProject,
    pxPerSec: Float,
    selected: Boolean,
    onSelect: () -> Unit,
    onTrim: (String, Long) -> Unit,
    onMove: (Long) -> Unit,
) {
    val density = LocalDensity.current.density
    val pxPerSecPx = pxPerSec * density
    val left = (clip.startMs / 1000f * pxPerSec).dp
    val width = ((clip.durationMs / 1000f * pxPerSec).coerceAtLeast(20f)).dp
    val baseColor = when (clip.type) {
        ClipType.VIDEO -> Violet500
        ClipType.IMAGE -> Cyan400
        ClipType.AUDIO -> Color(0xFF3BB273)
        ClipType.TEXT -> Rose400
        ClipType.STICKER -> Color(0xFFFFB85C)
        ClipType.SHAPE -> Color(clip.textColor).let { if (it.alpha < 0.3f) Color(0xFFFFB85C) else it }
    }
    val bg = if (selected) baseColor.copy(alpha = 0.85f) else baseColor.copy(alpha = 0.42f)
    val thumb = remember(clip.mediaId, clip.sourceStartMs, clip.type) {
        if (clip.type != ClipType.VIDEO && clip.type != ClipType.IMAGE) return@remember null
        val path = project.media.firstOrNull { it.id == clip.mediaId }?.filePath ?: return@remember null
        runCatching {
            val r = MediaMetadataRetriever().apply { setDataSource(path) }
            val frame = r.getFrameAtTime(
                (clip.sourceStartMs * 1000L).coerceAtLeast(0L),
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
            r.release()
            frame?.let { Bitmap.createScaledBitmap(it, 120, 68, true) }
        }.getOrNull()
    }
    DisposableEffect(thumb) { onDispose { thumb?.recycle() } }

    var dragPx by remember(clip.id) { mutableFloatStateOf(0f) }
    var dragMode by remember(clip.id) { mutableStateOf("move") }
    val dragDp = (dragPx / density).dp
    val visualLeft = if (dragMode == "move" || dragMode == "start") left + dragDp else left
    val visualWidth = when (dragMode) {
        "start" -> (width - dragDp).coerceAtLeast(14.dp)
        "end" -> (width + dragDp).coerceAtLeast(14.dp)
        else -> width
    }

    Box(
        modifier = Modifier
            .offset(x = visualLeft, y = 3.dp)
            .width(visualWidth)
            .height((ROW_HEIGHT - 6).dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else baseColor, RoundedCornerShape(6.dp))
            .clickable { onSelect() }
            .pointerInput(clip.id, pxPerSecPx, density) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragPx = 0f
                        dragMode = when {
                            offset.x < 24f * density -> "start"
                            offset.x > size.width - 24f * density -> "end"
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
        contentAlignment = Alignment.CenterStart,
    ) {
        if (thumb != null) {
            Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth().background(Color(0x55000000)))
        }
        val label = when (clip.type) {
            ClipType.TEXT, ClipType.STICKER, ClipType.SHAPE -> clip.text.ifBlank { "نص" }
            else -> clip.text.ifBlank { "${clip.type.name} ${formatTime(clip.durationMs)}" }
        }
        Text(
            label,
            color = Color.White,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        // Wide trim handles for easy grabbing
        Box(Modifier.width(5.dp).height(28.dp).background(if (selected) Color.White else baseColor.copy(alpha = 0.9f)))
        Box(Modifier.align(Alignment.CenterEnd).width(5.dp).height(28.dp).background(if (selected) Color.White else baseColor.copy(alpha = 0.9f)))
    }
}

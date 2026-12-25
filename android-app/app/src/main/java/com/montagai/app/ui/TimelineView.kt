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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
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
import com.montagai.app.ui.theme.Violet400
import com.montagai.app.ui.theme.Violet500
import kotlin.math.roundToLong

private val TRACK_ROWS = listOf(
    "نصوص" to listOf(TimelineEngine.TRACK_TEXT, TimelineEngine.TRACK_OVERLAY),
    "رئيسي" to listOf(TimelineEngine.TRACK_MAIN),
    "صوت" to listOf(TimelineEngine.TRACK_AUDIO),
)

private const val ROW_HEIGHT = 46

/** Timeline with an attached transport bar, time ruler, thumbnails, trimming and drag-to-move. */
@Composable
fun TimelineView(
    project: EditorProject,
    playheadMs: Long,
    playing: Boolean,
    selectedClipId: String?,
    pxPerSec: Float,
    previewError: String? = null,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSelect: (String) -> Unit,
    onTrim: (String, String, Long) -> Unit,
    onMove: (String, Long) -> Unit,
    onZoom: (Float) -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
) {
    val duration = TimelineEngine.durationMs(project).coerceAtLeast(10_000L)
    val totalWidth = (duration / 1000f * pxPerSec + 160f).dp
    val scroll = rememberScrollState()
    val hasSelection = selectedClipId != null

    Column(Modifier.fillMaxWidth().background(Ink800)) {
        // Transport + quick tools, attached directly above the ruler
        Row(
            Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPlayPause, modifier = Modifier.size(36.dp)) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (playing) "إيقاف" else "تشغيل", tint = Violet400)
            }
            Text(formatTime(playheadMs), fontSize = 11.sp, color = Violet400)
            Text(" / ${formatTime(TimelineEngine.durationMs(project))}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (hasSelection) {
                IconButton(onClick = onSplit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.ContentCut, contentDescription = "تقسيم عند المؤشر", tint = MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = onDuplicate, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Tune, contentDescription = "تكرار/تعديل", tint = MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Delete, contentDescription = "حذف", tint = Rose400)
                }
                TextButton(onClick = onEdit) { Text("تفاصيل", fontSize = 11.sp) }
            }
            TextButton(onClick = { onZoom((pxPerSec + 20f).coerceAtMost(200f)) }) { Text("+", fontSize = 13.sp) }
            TextButton(onClick = { onZoom((pxPerSec - 20f).coerceAtLeast(40f)) }) { Text("−", fontSize = 13.sp) }
        }

        if (previewError != null) {
            Text(
                previewError,
                fontSize = 10.sp,
                color = Rose400,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth().background(Ink600).padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }

        // Ruler + tracks share one horizontal scroll so the time scale stays glued to the clips
        Column(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
            Row(Modifier.height(22.dp)) {
                Spacer(Modifier.width(48.dp))
                Box(
                    modifier = Modifier
                        .width(totalWidth)
                        .height(22.dp)
                        .background(Ink700)
                        .pointerInput(pxPerSec) {
                            detectTapGestures { offset ->
                                onSeek((offset.x / pxPerSec * 1000f).toLong().coerceAtLeast(0L))
                            }
                        },
                ) {
                    val stepSec = if (pxPerSec >= 120f) 1 else if (pxPerSec >= 60f) 2 else 5
                    var t = 0
                    while (t * 1000L <= duration + stepSec * 1000L) {
                        Box(
                            Modifier
                                .offset(x = (t * pxPerSec).dp)
                                .width(1.dp)
                                .height(if (t % (stepSec * 2) == 0) 10.dp else 5.dp)
                                .align(Alignment.BottomStart)
                                .background(Color(0xFF4A4E64)),
                        )
                        Text(
                            formatTime(t * 1000L),
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.offset(x = (t * pxPerSec + 2).dp, y = 2.dp),
                        )
                        t += stepSec
                    }
                    // Playhead handle inside the ruler
                    Box(
                        Modifier
                            .offset(x = (playheadMs / 1000f * pxPerSec - 4).dp)
                            .size(9.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Rose400),
                    )
                }
            }
            Row {
                Column(Modifier.width(48.dp)) {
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
                            .offset(x = (playheadMs / 1000f * pxPerSec).dp)
                            .width(2.dp)
                            .height((TRACK_ROWS.size * ROW_HEIGHT).dp)
                            .background(Rose400),
                    )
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
    val left = (clip.startMs / 1000f * pxPerSec).dp
    val width = ((clip.durationMs / 1000f * pxPerSec).coerceAtLeast(20f)).dp
    val baseColor = when (clip.type) {
        ClipType.VIDEO -> Violet500
        ClipType.IMAGE -> Cyan400
        ClipType.AUDIO -> Color(0xFF3BB273)
        ClipType.TEXT -> Rose400
        ClipType.STICKER -> Color(0xFFFFB85C)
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

    var dragStartX = 0f
    var dragMode = "move"
    Box(
        modifier = Modifier
            .offset(x = left, y = 3.dp)
            .width(width)
            .height((ROW_HEIGHT - 6).dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else baseColor, RoundedCornerShape(6.dp))
            .clickable { onSelect() }
            .pointerInput(clip.id, pxPerSec) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragStartX = 0f
                        dragMode = when {
                            offset.x < 16f -> "start"
                            offset.x > size.width - 16f -> "end"
                            else -> "move"
                        }
                    },
                    onDragEnd = {
                        val deltaMs = (dragStartX / pxPerSec * 1000L).roundToLong()
                        when (dragMode) {
                            "start" -> onTrim("start", (clip.startMs + deltaMs).coerceIn(0L, clip.startMs + clip.durationMs - 200L))
                            "end" -> onTrim("end", (clip.durationMs + deltaMs).coerceAtLeast(200L))
                            else -> onMove((clip.startMs + deltaMs).coerceAtLeast(0L))
                        }
                    },
                ) { _, dragAmount ->
                    dragStartX += dragAmount.x
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (thumb != null) {
            Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth().background(Color(0x55000000)))
        }
        val label = when (clip.type) {
            ClipType.TEXT, ClipType.STICKER -> clip.text.ifBlank { "نص" }
            else -> clip.text.ifBlank { "${clip.type.name} ${formatTime(clip.durationMs)}" }
        }
        Text(
            label,
            color = Color.White,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        // Trim handles
        Box(Modifier.offset(x = 0.dp).width(3.dp).height(30.dp).background(if (selected) Color.White else baseColor.copy(alpha = 0.8f)))
        Box(Modifier.align(Alignment.CenterEnd).width(3.dp).height(30.dp).background(if (selected) Color.White else baseColor.copy(alpha = 0.8f)))
    }
}

package com.montagai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
import com.montagai.app.ui.theme.Rose400
import com.montagai.app.ui.theme.Violet500

private val TRACKS = listOf(
    TimelineEngine.TRACK_TEXT to "نصوص",
    TimelineEngine.TRACK_OVERLAY to "تراكب",
    TimelineEngine.TRACK_MAIN to "رئيسي",
    TimelineEngine.TRACK_AUDIO to "صوت",
)

@Composable
fun TimelineView(
    project: EditorProject,
    playheadMs: Long,
    selectedClipId: String?,
    pxPerSec: Float,
    onSeek: (Long) -> Unit,
    onSelect: (String) -> Unit,
    onTrim: (String, String, Long) -> Unit,
) {
    val duration = TimelineEngine.durationMs(project).coerceAtLeast(10_000L)
    val totalWidth = (duration / 1000f * pxPerSec + 120f).dp
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
        Row(Modifier.height(28.dp)) {
            Spacer(Modifier.width(56.dp))
            Box(
                modifier = Modifier
                    .width(totalWidth)
                    .height(28.dp)
                    .background(Ink700)
                    .pointerInput(pxPerSec) {
                        detectTapGestures { offset ->
                            onSeek((offset.x / pxPerSec * 1000f).toLong().coerceAtLeast(0L))
                        }
                    },
            ) {
                var t = 0
                while (t * 1000L <= duration + 5000L) {
                    Text(
                        formatTime(t * 1000L),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = (t * pxPerSec).dp, y = 4.dp),
                    )
                    t += 2
                }
            }
        }
        Row {
            Column(Modifier.width(56.dp)) {
                TRACKS.forEach { (_, label) ->
                    Box(
                        Modifier
                            .height(56.dp)
                            .fillMaxWidth()
                            .background(Ink600)
                            .border(0.5.dp, Color(0xFF2E3142))
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            Box(modifier = Modifier.width(totalWidth).background(Ink700)) {
                TRACKS.forEach { (trackIndex, _) ->
                    Box(
                        Modifier
                            .height(56.dp)
                            .fillMaxWidth()
                            .border(0.5.dp, Color(0xFF2E3142)),
                    ) {
                        project.clips.filter { it.trackIndex == trackIndex }.forEach { clip ->
                            ClipBlock(
                                clip = clip,
                                pxPerSec = pxPerSec,
                                selected = clip.id == selectedClipId,
                                onSelect = { onSelect(clip.id) },
                                onTrim = { edge, newTime -> onTrim(clip.id, edge, newTime) },
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .offset(x = (playheadMs / 1000f * pxPerSec).dp)
                        .width(2.dp)
                        .height((TRACKS.size * 56).dp)
                        .background(Rose400),
                )
            }
        }
    }
}

@Composable
private fun ClipBlock(
    clip: TimelineClip,
    pxPerSec: Float,
    selected: Boolean,
    onSelect: () -> Unit,
    onTrim: (String, Long) -> Unit,
) {
    val left = (clip.startMs / 1000f * pxPerSec).dp
    val width = ((clip.durationMs / 1000f * pxPerSec).coerceAtLeast(16f)).dp
    val baseColor = when (clip.type) {
        ClipType.VIDEO -> Violet500
        ClipType.IMAGE -> Cyan400
        ClipType.AUDIO -> Color(0xFF3BB273)
        ClipType.TEXT -> Rose400
        ClipType.STICKER -> Color(0xFFFFB85C)
    }
    val bg = if (selected) baseColor.copy(alpha = 0.95f) else baseColor.copy(alpha = 0.45f)
    Box(
        modifier = Modifier
            .offset(x = left, y = 4.dp)
            .width(width)
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else baseColor, RoundedCornerShape(8.dp))
            .clickable { onSelect() }
            .pointerInput(clip.id, pxPerSec) {
                detectHorizontalDragGestures { change, _ ->
                    val edge = if (change.position.x < 18f) "start" else if (change.position.x > size.width - 18f) "end" else null
                    if (edge != null) {
                        val deltaMs = (change.position.x / pxPerSec * 1000L).toLong()
                        if (edge == "start") onTrim("start", clip.startMs + deltaMs)
                        else onTrim("end", clip.startMs + deltaMs)
                    }
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val label = when (clip.type) {
            ClipType.TEXT, ClipType.STICKER -> clip.text.ifBlank { "نص" }
            else -> clip.text.ifBlank { "مقطع ${formatTime(clip.durationMs)}" }
        }
        Text(label, color = Color.White, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

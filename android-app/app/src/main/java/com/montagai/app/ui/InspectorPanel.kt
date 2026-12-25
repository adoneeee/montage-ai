package com.montagai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.montagai.app.data.ClipType
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.TimelineEngine
import kotlin.math.roundToLong

@Composable
fun InspectorPanel(
    clip: TimelineClip,
    playheadMs: Long,
    onUpdate: (TimelineClip) -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onAddKeyframe: (Map<String, Float>) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("خصائص المقطع", style = MaterialTheme.typography.titleMedium)
        Text("${clip.type.name} · ${formatTime(clip.startMs)} → ${formatTime(clip.startMs + clip.durationMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (clip.type == ClipType.TEXT || clip.type == ClipType.STICKER) {
            OutlinedTextField(
                value = clip.text,
                onValueChange = { onUpdate(clip.copy(text = it)) },
                label = { Text("المحتوى") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 3,
            )
            SliderRow("حجم الخط", clip.fontSize.toFloat(), 16f, 220f) { onUpdate(clip.copy(fontSize = it.roundToLong().toInt())) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostAction("عنوان", { onUpdate(clip.copy(fontSize = 96, y = 0.42f, bold = true)) }, Modifier.weight(1f))
                GhostAction("ترجمة", { onUpdate(clip.copy(fontSize = 44, y = 0.84f, bold = true, bgEnabled = true)) }, Modifier.weight(1f))
            }
        }

        SliderRow("الموضع الأفقي X", clip.x, 0f, 1f) { onUpdate(clip.copy(x = it)) }
        SliderRow("الموضع العمودي Y", clip.y, 0f, 1f) { onUpdate(clip.copy(y = it)) }
        SliderRow("الحجم", clip.scale, 0.2f, 3f) { onUpdate(clip.copy(scale = it)) }
        SliderRow("الدوران", clip.rotation, -180f, 180f) { onUpdate(clip.copy(rotation = it)) }
        SliderRow("السرعة", clip.speed, 0.25f, 3f) { onUpdate(clip.copy(speed = it.coerceAtLeast(0.25f))) }
        SliderRow("الصوت", clip.volume, 0f, 2f) { onUpdate(clip.copy(volume = it)) }
        SliderRow("تلاشي الدخول (ث)", clip.fadeInMs / 1000f, 0f, 3f) { onUpdate(clip.copy(fadeInMs = (it * 1000).roundToLong())) }
        SliderRow("تلاشي الخروج (ث)", clip.fadeOutMs / 1000f, 0f, 3f) { onUpdate(clip.copy(fadeOutMs = (it * 1000).roundToLong())) }

        Text("الفلتر", style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(FilterPreset.entries) { f ->
                FilterChip(
                    selected = clip.filter == f,
                    onClick = { onUpdate(clip.copy(filter = f)) },
                    label = { Text(f.label) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostAction("تقسيم", onSplit, Modifier.weight(1f))
            GhostAction("تكرار", onDuplicate, Modifier.weight(1f))
            GhostAction("إطار مفتاحي", {
                val local = (playheadMs - clip.startMs).coerceIn(0L, clip.durationMs)
                onAddKeyframe(mapOf("x" to clip.x, "y" to clip.y, "scale" to clip.scale, "rotation" to clip.rotation, "opacity" to 1f))
                Unit
            }, Modifier.weight(1f))
        }
        GhostAction("حذف المقطع", onDelete, Modifier.fillMaxWidth())
        val kfCount = TimelineEngine.parseKeyframes(clip.keyframesJson).size
        if (kfCount > 0) Text("$kfCount إطار مفتاحي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, from: Float, to: Float, onChange: (Float) -> Unit) {
    Text("$label: ${"%.2f".format(value)}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value.coerceIn(from, to), onValueChange = onChange, valueRange = from..to)
}

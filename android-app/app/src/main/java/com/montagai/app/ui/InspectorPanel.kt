package com.montagai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.montagai.app.data.ClipType
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.ShapeKind
import com.montagai.app.data.TextAnimation
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.TimelineEngine
import kotlin.math.roundToLong

val EDITOR_COLORS: List<Pair<String, Long>> = listOf(
    "أبيض" to 0xFFFFFFFFL,
    "أسود" to 0xFF000000L,
    "أحمر" to 0xFFFF3B30L,
    "أزرق" to 0xFF0A84FFL,
    "أخضر" to 0xFF34C759L,
    "أصفر" to 0xFFFFCC00L,
    "بنفسجي" to 0xFFAF52DEL,
    "برتقالي" to 0xFFFF9500L,
    "وردي" to 0xFFFF2D55L,
    "سماوي" to 0xFF32ADE6L,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectorPanel(
    clip: TimelineClip,
    playheadMs: Long,
    onUpdate: (TimelineClip) -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onAddKeyframe: (Map<String, Float>) -> Unit,
    onCutRange: (Long, Long, Boolean) -> Unit,
    onPreview: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("خصائص المقطع", style = MaterialTheme.typography.titleMedium)
        Text(
            "${clipTypeLabel(clip.type)} · ${formatTime(clip.startMs)} → ${formatTime(clip.startMs + clip.durationMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (clip.type == ClipType.TEXT || clip.type == ClipType.STICKER) {
            OutlinedTextField(
                value = clip.text,
                onValueChange = { onUpdate(clip.copy(text = it)) },
                label = { Text("المحتوى") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 3,
            )
            SliderRow("حجم الخط", clip.fontSize.toFloat(), 16f, 220f) {
                onUpdate(clip.copy(fontSize = it.roundToLong().toInt()))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostAction("عنوان", { onUpdate(clip.copy(fontSize = 96, y = 0.42f, bold = true)) }, Modifier.weight(1f))
                GhostAction("ترجمة", { onUpdate(clip.copy(fontSize = 44, y = 0.84f, bold = true, bgEnabled = true)) }, Modifier.weight(1f))
            }
            Text("لون النص", style = MaterialTheme.typography.bodySmall)
            ColorRow(selected = clip.textColor, onPick = { onUpdate(clip.copy(textColor = it)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostAction(
                    if (clip.bgEnabled) "خلفية النص: تشغيل" else "خلفية النص: إيقاف",
                    { onUpdate(clip.copy(bgEnabled = !clip.bgEnabled)) },
                    Modifier.weight(1f),
                )
                GhostAction(
                    if (clip.bold) "عريض: نعم" else "عريض: لا",
                    { onUpdate(clip.copy(bold = !clip.bold)) },
                    Modifier.weight(1f),
                )
            }
        }

        if (clip.type == ClipType.SHAPE) {
            Text("نوع الشكل", style = MaterialTheme.typography.bodySmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ShapeKind.entries) { k ->
                    FilterChip(
                        selected = ShapeKind.from(clip.shape) == k,
                        onClick = { onUpdate(clip.copy(shape = k.key, text = k.label)) },
                        label = { Text("${k.glyph} ${k.label}", fontSize = 11.sp) },
                    )
                }
            }
            Text("لون الشكل", style = MaterialTheme.typography.bodySmall)
            ColorRow(selected = clip.textColor, onPick = { onUpdate(clip.copy(textColor = it)) })
        }

        if (clip.type == ClipType.TEXT || clip.type == ClipType.STICKER || clip.type == ClipType.SHAPE || clip.type == ClipType.DRAW) {
            Spacer(Modifier.height(2.dp))
            Text("حركة الدخول", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(TextAnimation.entranceOptions) { a ->
                    FilterChip(
                        selected = TextAnimation.from(clip.animIn) == a,
                        onClick = { onUpdate(clip.copy(animIn = a.key)) },
                        label = { Text(a.label, fontSize = 11.sp) },
                    )
                }
            }
            Text("حركة الخروج", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(TextAnimation.exitOptions) { a ->
                    FilterChip(
                        selected = TextAnimation.from(clip.animOut) == a,
                        onClick = { onUpdate(clip.copy(animOut = a.key)) },
                        label = { Text(a.label, fontSize = 11.sp) },
                    )
                }
            }
            SliderRow("مدة الحركة (ث)", clip.animMs / 1000f, 0.2f, 2f) {
                onUpdate(clip.copy(animMs = (it * 1000).roundToLong()))
            }
            GhostAction("▶ معاينة الحركة", onPreview, Modifier.fillMaxWidth())
        }

        SliderRow("الموضع الأفقي X", clip.x, 0f, 1f) { onUpdate(clip.copy(x = it)) }
        SliderRow("الموضع العمودي Y", clip.y, 0f, 1f) { onUpdate(clip.copy(y = it)) }
        SliderRow("الحجم", clip.scale, 0.2f, 3f) { onUpdate(clip.copy(scale = it)) }
        SliderRow("الدوران", clip.rotation, -180f, 180f) { onUpdate(clip.copy(rotation = it)) }
        if (clip.type != ClipType.VIDEO && clip.type != ClipType.AUDIO && clip.type != ClipType.IMAGE) {
            SliderRow("الشفافية", clip.opacity, 0f, 1f) { onUpdate(clip.copy(opacity = it)) }
        }
        if (clip.type == ClipType.VIDEO || clip.type == ClipType.AUDIO) {
            SliderRow("السرعة", clip.speed, 0.25f, 3f) { onUpdate(clip.copy(speed = it.coerceAtLeast(0.25f))) }
            SliderRow("الصوت", clip.volume, 0f, 2f) { onUpdate(clip.copy(volume = it)) }
        }
        SliderRow("تلاشي الدخول (ث)", clip.fadeInMs / 1000f, 0f, 3f) {
            onUpdate(clip.copy(fadeInMs = (it * 1000).roundToLong()))
        }
        SliderRow("تلاشي الخروج (ث)", clip.fadeOutMs / 1000f, 0f, 3f) {
            onUpdate(clip.copy(fadeOutMs = (it * 1000).roundToLong()))
        }

        if (clip.type == ClipType.VIDEO || clip.type == ClipType.IMAGE) {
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
        }

        // ---------- CapCut-style cut: pick a range inside the clip ----------
        Spacer(Modifier.height(6.dp))
        Text("قص المقطع (من جزء إلى جزء)", style = MaterialTheme.typography.titleSmall)
        Text(
            "اسحب النطاق: «اقتصاص» يُبقي الجزء المحدد فقط، و«حذف النطاق» يقطع الجزء ويُغلق الفراغ مثل CapCut.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val durationSec = (clip.durationMs / 1000f).coerceAtLeast(0.2f)
        var fromSec by remember(clip.id) { mutableFloatStateOf(0f) }
        var toSec by remember(clip.id) { mutableFloatStateOf(durationSec) }
        LaunchedEffect(clip.durationMs, clip.id) {
            val d = (clip.durationMs / 1000f).coerceAtLeast(0.2f)
            if (toSec > d) toSec = d
            if (fromSec > toSec) fromSec = toSec
        }
        RangeSlider(
            value = fromSec..toSec,
            onValueChange = { range ->
                fromSec = range.start.coerceIn(0f, durationSec)
                toSec = range.endInclusive.coerceIn(fromSec, durationSec)
            },
            valueRange = 0f..durationSec,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${formatTime((fromSec * 1000).toLong())} → ${formatTime((toSec * 1000).toLong())}  (المدة ${formatTime(((toSec - fromSec) * 1000).toLong())})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostAction(
                "اقتصاص للنطاق",
                { onCutRange((fromSec * 1000).toLong(), (toSec * 1000).toLong(), false) },
                Modifier.weight(1f),
                enabled = toSec - fromSec >= 0.15f,
            )
            GhostAction(
                "حذف النطاق",
                { onCutRange((fromSec * 1000).toLong(), (toSec * 1000).toLong(), true) },
                Modifier.weight(1f),
                enabled = toSec - fromSec >= 0.15f,
            )
        }
        Text(
            "تلميح: يمكنك أيضاً سحب الحافة البيضاء لأي مقطع في التايملاين للقص المباشر.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostAction("تقسيم", onSplit, Modifier.weight(1f))
            GhostAction("تكرار", onDuplicate, Modifier.weight(1f))
            GhostAction("إطار مفتاحي", {
                onAddKeyframe(mapOf("x" to clip.x, "y" to clip.y, "scale" to clip.scale, "rotation" to clip.rotation, "opacity" to clip.opacity))
            }, Modifier.weight(1f))
        }
        GhostAction("حذف المقطع", onDelete, Modifier.fillMaxWidth())
        val kfCount = TimelineEngine.parseKeyframes(clip.keyframesJson).size
        if (kfCount > 0) {
            Text("$kfCount إطار مفتاحي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
fun ColorRow(selected: Long, onPick: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(EDITOR_COLORS) { (_, color) ->
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(color))
                    .border(
                        width = if (selected == color) 3.dp else 1.dp,
                        color = if (selected == color) Color.White else Color(0xFF3A3D52),
                        shape = CircleShape,
                    )
                    .clickable { onPick(color) },
            )
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, from: Float, to: Float, onChange: (Float) -> Unit) {
    Text("$label: ${"%.2f".format(value)}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value.coerceIn(from, to), onValueChange = onChange, valueRange = from..to)
}

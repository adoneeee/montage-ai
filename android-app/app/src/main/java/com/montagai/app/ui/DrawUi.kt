package com.montagai.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.montagai.app.data.DrawStroke
import com.montagai.app.editor.DrawRenderer
import com.montagai.app.ui.theme.Ink600
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Rose400
import com.montagai.app.ui.theme.TextPrimary
import com.montagai.app.ui.theme.TextSecondary
import com.montagai.app.ui.theme.Violet400
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

val DRAW_COLORS: List<Long> = listOf(
    0xFFFFFFFFL, 0xFFC7C7CCL, 0xFF8E8E93L, 0xFF48484AL, 0xFF000000L,
    0xFFFFCC00L, 0xFFFF9500L, 0xFFFF3B30L, 0xFFFF2D55L, 0xFFAF52DEL,
    0xFF007AFFL, 0xFF32ADE6L, 0xFF34C759L,
)

private val BRUSH_SAMPLE = listOf(0.14f, 0.68f, 0.30f, 0.34f, 0.44f, 0.60f, 0.58f, 0.36f, 0.74f, 0.50f, 0.88f, 0.40f)

/** Tab for the freehand drawing tool: brush styles, colors, size, opacity, pen/eraser. */
@Composable
fun DrawTab(
    aspectRatio: Float,
    backdropPath: String?,
    backdropTimeMs: Long,
    onCommit: (String) -> Unit,
) {
    var style by remember { mutableStateOf("solid") }
    var color by remember { mutableLongStateOf(0xFFFF3B30L) }
    var width by remember { mutableFloatStateOf(0.018f) }
    var opacity by remember { mutableFloatStateOf(1f) }
    var eraser by remember { mutableStateOf(false) }
    var showCanvas by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF4CD4E8).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) { Text("✎", fontSize = 20.sp, color = Color(0xFF4CD4E8)) }
                Column(Modifier.weight(1f)) {
                    Text("الرسم على الفيديو", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "قلم، نيون، قلم عريض، منقّط وسهم — مع ممحاة وألوان وحجم وشفافية. ارسم فوق إطار الفيديو ثم أضف الرسم للتايملاين.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(DrawRenderer.brushStyles) { (key, label) ->
                    BrushTile(key, label, color, selected = !eraser && style == key) { style = key; eraser = false }
                }
                item { EraserTile(eraser) { eraser = !eraser } }
            }
        }
        item { DrawColorRow(color) { color = it; eraser = false } }
        item {
            Column {
                Text("الحجم ${(width * 1000).toInt()}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Slider(value = width, onValueChange = { width = it }, valueRange = 0.004f..0.08f)
                Text("الشفافية ${(opacity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.15f..1f)
            }
        }
        item {
            PrimaryAction("ابدأ الرسم على الفيديو", { showCanvas = true }, Modifier.fillMaxWidth())
        }
        item {
            Text(
                "الرسم يُضاف كمقطع شفاف فوق الفيديو عند مؤشر الوقت الحالي — تقدر تنقله وتكرره وتغيّر مدته من التايملاين، ويظهر في المعاينة والتصدير.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showCanvas) {
        DrawCanvasDialog(
            aspectRatio = aspectRatio,
            backdropPath = backdropPath,
            backdropTimeMs = backdropTimeMs,
            initialStyle = style,
            initialColor = color,
            initialWidth = width,
            initialOpacity = opacity,
            initialEraser = eraser,
            onDismiss = { showCanvas = false },
            onDone = { strokes ->
                showCanvas = false
                onCommit(DrawRenderer.encode(strokes))
            },
        )
    }
}

@Composable
private fun BrushTile(
    style: String,
    label: String,
    color: Long,
    selected: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val tileW = if (compact) 50.dp else 60.dp
    val tileH = if (compact) 38.dp else 44.dp
    Column(
        Modifier.width(tileW).clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(tileH)
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) Color(0xFF2C2F42) else Ink700)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) Violet400 else Color(0xFF383C54),
                    RoundedCornerShape(10.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp)) {
                val sample = listOf(
                    DrawStroke(
                        points = BRUSH_SAMPLE,
                        color = if (color == 0xFF000000L) 0xFFFFFFFFL else color,
                        width = if (style == "marker") 0.11f else 0.075f,
                        alpha = 1f,
                        style = style,
                    ),
                )
                drawIntoCanvas { c -> DrawRenderer.draw(c.nativeCanvas, sample, size.width, size.height) }
            }
        }
        Text(label, fontSize = 9.sp, color = if (selected) TextPrimary else TextSecondary, maxLines = 1)
    }
}

@Composable
private fun EraserTile(selected: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val tileW = if (compact) 50.dp else 60.dp
    val tileH = if (compact) 38.dp else 44.dp
    Column(
        Modifier.width(tileW).clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(tileH)
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) Color(0xFF3A2230) else Ink700)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) Rose400 else Color(0xFF383C54),
                    RoundedCornerShape(10.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("⌫", color = if (selected) Rose400 else TextPrimary, fontSize = 18.sp)
        }
        Text("ممحاة", fontSize = 9.sp, color = if (selected) TextPrimary else TextSecondary, maxLines = 1)
    }
}

@Composable
private fun DrawColorRow(color: Long, onPick: (Long) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(DRAW_COLORS) { c ->
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (color == c) 2.dp else 1.dp,
                        color = if (color == c) Color.White else Color(0xFF44485E),
                        shape = CircleShape,
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .clickable { onPick(c) },
            )
        }
    }
}

/** Full-screen drawing canvas over the current video frame, with live tools (CapCut Draw style). */
@Composable
private fun DrawCanvasDialog(
    aspectRatio: Float,
    backdropPath: String?,
    backdropTimeMs: Long,
    initialStyle: String,
    initialColor: Long,
    initialWidth: Float,
    initialOpacity: Float,
    initialEraser: Boolean,
    onDismiss: () -> Unit,
    onDone: (List<DrawStroke>) -> Unit,
) {
    var style by remember { mutableStateOf(initialStyle) }
    var color by remember { mutableLongStateOf(initialColor) }
    var width by remember { mutableFloatStateOf(initialWidth) }
    var opacity by remember { mutableFloatStateOf(initialOpacity) }
    var eraser by remember { mutableStateOf(initialEraser) }
    val strokes = remember { mutableStateListOf<DrawStroke>() }
    var active by remember { mutableStateOf<DrawStroke?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val backdrop by produceState<Bitmap?>(initialValue = null, backdropPath, backdropTimeMs) {
        value = withContext(Dispatchers.IO) { loadFrameBitmap(backdropPath, backdropTimeMs) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF0B0B10)) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                    Text(
                        "ارسم بإصبعك على الفيديو",
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    SmallAddAction("تم", onClick = {
                        if (strokes.isNotEmpty()) onDone(strokes.toList()) else onDismiss()
                    })
                }

                // Drawing surface
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .aspectRatio(aspectRatio.coerceIn(0.4f, 2.4f))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF14151D))
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(style, color, width, opacity, eraser, canvasSize) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val w = canvasSize.width.coerceAtLeast(1).toFloat()
                                        val h = canvasSize.height.coerceAtLeast(1).toFloat()
                                        active = DrawStroke(
                                            points = listOf(
                                                (offset.x / w).coerceIn(0f, 1f),
                                                (offset.y / h).coerceIn(0f, 1f),
                                            ),
                                            color = color,
                                            width = width,
                                            alpha = opacity,
                                            style = style,
                                            erase = eraser,
                                        )
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val s = active ?: return@detectDragGestures
                                        val w = canvasSize.width.coerceAtLeast(1).toFloat()
                                        val h = canvasSize.height.coerceAtLeast(1).toFloat()
                                        val nx = (change.position.x / w).coerceIn(0f, 1f)
                                        val ny = (change.position.y / h).coerceIn(0f, 1f)
                                        val pts = s.points
                                        val lx = pts[pts.size - 2]
                                        val ly = pts[pts.size - 1]
                                        if (hypot(nx - lx, ny - ly) > 0.0035f) {
                                            active = s.copy(points = pts + listOf(nx, ny))
                                        }
                                    },
                                    onDragEnd = {
                                        active?.let { if (it.points.size >= 2) strokes.add(it) }
                                        active = null
                                    },
                                    onDragCancel = { active = null },
                                )
                            },
                    ) {
                        backdrop?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alpha = 0.55f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            val live = active
                            val list = if (live != null) strokes.toList() + live else strokes.toList()
                            drawIntoCanvas { c -> DrawRenderer.draw(c.nativeCanvas, list, size.width, size.height) }
                        }
                    }
                }

                // Live tools
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF111219))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(DrawRenderer.brushStyles) { (key, label) ->
                                BrushTile(key, label, color, selected = !eraser && style == key, compact = true) {
                                    style = key
                                    eraser = false
                                }
                            }
                        }
                        EraserTile(eraser, compact = true) { eraser = !eraser }
                    }
                    DrawColorRow(color) { color = it; eraser = false }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("الحجم", fontSize = 11.sp, color = TextSecondary, modifier = Modifier.width(46.dp))
                        Slider(value = width, onValueChange = { width = it }, valueRange = 0.004f..0.08f, modifier = Modifier.weight(1f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("الشفافية", fontSize = 11.sp, color = TextSecondary, modifier = Modifier.width(46.dp))
                        Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.15f..1f, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GhostAction("تراجع", { strokes.removeLastOrNull(); active = null }, Modifier.weight(1f))
                        GhostAction("مسح الكل", { strokes.clear(); active = null }, Modifier.weight(1f))
                        Text("${strokes.size} لمسة", fontSize = 11.sp, color = TextSecondary)
                    }
                }
            }
        }
    }
}

/** Grabs a still frame from a video/image file to show behind the drawing canvas. */
fun loadFrameBitmap(path: String?, timeMs: Long): Bitmap? {
    if (path.isNullOrBlank() || !File(path).exists()) return null
    return runCatching {
        val lower = path.lowercase()
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(path, opts)
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                r.getFrameAtTime((timeMs * 1000L).coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                runCatching { r.release() }
            }
        }
    }.getOrNull()
}

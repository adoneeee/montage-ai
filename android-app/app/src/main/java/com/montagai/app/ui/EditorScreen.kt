package com.montagai.app.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.montagai.app.EditorViewModel
import com.montagai.app.data.AspectRatio
import com.montagai.app.data.ClipType
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.TextPreset
import com.montagai.app.editor.ExportState
import com.montagai.app.editor.TimelineEngine
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Ink800
import com.montagai.app.ui.theme.Violet400
import com.montagai.app.ui.theme.Violet500
import java.io.File
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onPickMedia: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val project by vm.project.collectAsState()
    val selected by vm.selectedClip.collectAsState()
    val selectedId by vm.selectedClipId.collectAsState()
    val playing by vm.preview.playing.collectAsState()
    val position by vm.preview.positionMs.collectAsState()
    val chat by vm.chat.collectAsState()
    val aiBusy by vm.aiBusy.collectAsState()
    val aiStatus by vm.aiStatus.collectAsState()
    val aiSettings by vm.aiSettings.collectAsState()
    val exportState by vm.exportState.collectAsState()
    val exportSettings by vm.exportSettings.collectAsState()
    val canUndo by vm.canUndo.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(80f) }
    var showExport by remember { mutableStateOf(false) }
    var showInspector by remember { mutableStateOf(false) }

    LaunchedEffect(project.clips, project.aspect, project.bgColor, exportSettings.resolution, exportSettings.fps) {
        vm.preview.setComposition(project, exportSettings)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(project.name, maxLines = 1, fontWeight = FontWeight.Bold)
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع للمشاريع")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.undo() }, enabled = canUndo, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "تراجع")
                    }
                    IconButton(onClick = { vm.redo() }, enabled = true, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "إعادة")
                    }
                    IconButton(onClick = { showExport = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = "تصدير الفيديو", tint = Violet400)
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Ink800),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Native WYSIWYG preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .height(260.dp)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val ratio = project.aspect.width.toFloat() / project.aspect.height
                Box(
                    modifier = Modifier
                        .height(248.dp)
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF050507)),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        holder.setFixedSize(project.aspect.width / 2, project.aspect.height / 2)
                                        vm.preview.attachSurface(holder.surface, project.aspect.width / 2, project.aspect.height / 2)
                                    }

                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                        vm.preview.attachSurface(holder.surface, width, height)
                                    }

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        vm.preview.detachSurface()
                                    }
                                })
                            }
                        },
                    )
                }
            }

            // Transport
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.preview.playPause() }, modifier = Modifier.size(48.dp)) {
                    Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (playing) "إيقاف" else "تشغيل", tint = Violet400)
                }
                Text(formatTime(position), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = position.toFloat().coerceAtMost(TimelineEngine.durationMs(project).toFloat().coerceAtLeast(1f)),
                    onValueChange = { vm.setPlayheadUi(it.roundToLong()) },
                    valueRange = 0f..TimelineEngine.durationMs(project).toFloat().coerceAtLeast(1f),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(formatTime(TimelineEngine.durationMs(project)), style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { zoom = (zoom + 20f).coerceAtMost(200f) }) { Text("+") }
                TextButton(onClick = { zoom = (zoom - 20f).coerceAtLeast(40f) }) { Text("−") }
            }

            // Tabs
            val tabs = listOf("وسائط", "نصوص", "قوالب", "المساعد", "تصدير")
            TabRow(selectedTabIndex = tab, containerColor = Ink800, contentColor = Violet400) {
                tabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index; showInspector = false }, text = { Text(title) })
                }
            }

            // Tab content
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> MediaTab(project, onPickMedia, onAddMedia = { vm.addMediaToTimeline(it) })
                    1 -> TextTab(
                        onAddText = { text, preset -> vm.addText(text, preset) },
                        onAddSticker = { vm.addStickerUi(it) },
                    )
                    2 -> TemplatesTab(
                        currentAspect = project.aspect,
                        onAspect = { vm.updateProjectSettings { p -> p.copy(aspect = it) } },
                        onTemplate = { vm.applyTemplateUi(it) },
                    )
                    3 -> AiChatPanel(
                        messages = chat,
                        busy = aiBusy,
                        status = aiStatus,
                        apiKeyConfigured = aiSettings.apiKey.isNotBlank() || aiSettings.provider == com.montagai.app.data.AiProvider.OLLAMA,
                        onSend = { vm.sendAiMessage(it) },
                        onClear = { vm.clearChat() },
                        onSettings = onOpenSettings,
                    )
                    4 -> ExportTab(
                        exportSettings = exportSettings,
                        exportState = exportState,
                        onUpdate = { vm.updateExportSettings { it } },
                        onExport = { vm.startExport() },
                        onCancel = { vm.cancelExport() },
                    )
                }

                val sel = selected
                if (showInspector && sel != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(0xCC08080C))
                            .clickable { showInspector = false },
                    )
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(380.dp)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                            .background(Ink800),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("التفاصيل", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { showInspector = false }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "إغلاق")
                            }
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            item {
                                InspectorPanel(
                                    clip = sel,
                                    playheadMs = position,
                                    onUpdate = { patch -> vm.updateClip(sel.id) { patch } },
                                    onSplit = { vm.splitAtPlayhead(sel.id, position) },
                                    onDuplicate = { vm.duplicateClipUi(sel.id) },
                                    onDelete = { vm.deleteClipUi(sel.id); showInspector = false },
                                    onAddKeyframe = { props -> vm.addKeyframeUi(sel.id, position - sel.startMs, props) },
                                )
                            }
                        }
                    }
                }
            }

            // Timeline
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(252.dp)
                    .background(Ink800)
                    .border(0.5.dp, Color(0xFF2E3142)),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("التايملاين", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    if (selectedId != null) {
                        TextButton(onClick = { showInspector = true }) { Text("تعديل المقطع") }
                    }
                }
                TimelineView(
                    project = project,
                    playheadMs = position,
                    selectedClipId = selectedId,
                    pxPerSec = zoom,
                    onSeek = { vm.setPlayheadUi(it) },
                    onSelect = { vm.selectClip(it); showInspector = true },
                    onTrim = { id, edge, newTime -> vm.updateClip(id) { TimelineEngine.trimClip(project, id, edge, newTime) ?: it } },
                )
            }
        }
    }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { if (!exportState.running) showExport = false },
            title = { Text("تصدير الفيديو") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("يُصدَّر المشروع محلياً بصيغة MP4 (H.264/AAC) ويُحفظ في التنزيلات/Montage AI.")
                    Text("الدقة: ${exportSettings.resolution}p · ${exportSettings.fps} fps · ${project.aspect.label}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(360, 720, 1080).forEach { res ->
                            FilterChip(label = { Text("$res p") }, selected = exportSettings.resolution == res, onClick = { vm.updateExportSettings { it.copy(resolution = res) } })
                        }
                    }
                    if (exportState.running) {
                        LinearProgressIndicator(progress = { exportState.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        Text(exportState.message)
                    }
                    exportState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                PrimaryAction("ابدأ التصدير", { vm.startExport(); showExport = false }, enabled = !exportState.running)
            },
            dismissButton = {
                TextButton(onClick = { if (exportState.running) vm.cancelExport(); showExport = false }) { Text(if (exportState.running) "إلغاء" else "إغلاق") }
            },
        )
    }
}

@Composable
private fun MediaTab(project: com.montagai.app.data.EditorProject, onPick: () -> Unit, onAddMedia: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryAction("+ استيراد فيديو / صور / صوت", onPick, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text("اضغط على أي عنصر لإضافته للتايملاين", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(columns = GridCells.Adaptive(112.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(project.media, key = { it.id }) { asset ->
                MediaTile(asset, onClick = { onAddMedia(asset.id) })
            }
        }
    }
}

@Composable
private fun MediaTile(asset: MediaAsset, onClick: () -> Unit) {
    SurfaceCard(modifier = Modifier.clickable { onClick() }, color = Ink700) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(Ink800),
                contentAlignment = Alignment.Center,
            ) {
                when (asset.type) {
                    ClipType.IMAGE -> AsyncImage(
                        model = File(asset.filePath),
                        contentDescription = asset.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    ClipType.AUDIO -> Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = Violet400)
                    else -> VideoThumb(asset.filePath, asset.name)
                }
            }
            Text(asset.name, maxLines = 1, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(6.dp))
        }
    }
}

@Composable
private fun VideoThumb(path: String, name: String) {
    val bmp = remember(path) {
        runCatching {
            val r = MediaMetadataRetriever().apply { setDataSource(path) }
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            r.release()
            frame?.let { Bitmap.createScaledBitmap(it, 160, 90, true) }
        }.getOrNull()
    }
    DisposableEffect(bmp) { onDispose { bmp?.recycle() } }
    if (bmp != null) {
        androidx.compose.foundation.Image(bitmap = bmp.asImageBitmap(), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else {
        Icon(Icons.Outlined.VideoFile, contentDescription = name, tint = Violet400)
    }
}

@Composable
private fun TextTab(onAddText: (String, TextPreset) -> Unit, onAddSticker: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("اكتب النص أو الترجمة...") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TextPreset.entries) { p ->
                SecondaryAction(p.label, { onAddText(text.ifBlank { p.label }, p) })
            }
        }
        Text("ملصقات", style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("✨", "🔥", "❤️", "🎬", "⭐", "🎉", "🚀", "💡", "👏", "💯")) { emoji ->
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink700)
                        .clickable { onAddSticker(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
            }
        }
    }
}

@Composable
private fun TemplatesTab(currentAspect: AspectRatio, onAspect: (AspectRatio) -> Unit, onTemplate: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SectionTitle("نسبة العرض") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AspectRatio.entries) { a ->
                    FilterChip(selected = currentAspect == a, onClick = { onAspect(a) }, label = { Text(a.label) })
                }
            }
        }
        item { SectionTitle("قوالب جاهزة") }
        item {
            val templates = listOf(
                "cinematic" to "سينمائي 🎬",
                "vivid" to "حيوي ✨",
                "noir" to "أبيض وأسود 🖤",
                "warm" to "دافئ ☀️",
                "fade" to "باهت 🌫️",
                "reels" to "ريلز 9:16 📱",
                "youtube" to "يوتيوب 16:9 ▶️",
                "square" to "مربع 1:1 ⬜",
            )
            Box(Modifier.height(260.dp)) {
                LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(templates) { (id, label) ->
                    SurfaceCard(modifier = Modifier.clickable { onTemplate(id) }, color = Ink700) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Add, contentDescription = null, tint = Violet400)
                            Spacer(Modifier.width(6.dp))
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun ExportTab(
    exportSettings: com.montagai.app.data.ExportSettings,
    exportState: ExportState,
    onUpdate: (com.montagai.app.data.ExportSettings) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("إعدادات التصدير المحلي", style = MaterialTheme.typography.titleMedium)
        Text("الدقة", style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(360, 720, 1080)) { res ->
                FilterChip(selected = exportSettings.resolution == res, onClick = { onUpdate(exportSettings.copy(resolution = res)) }, label = { Text("$res p") })
            }
        }
        Text("معدل الإطارات", style = MaterialTheme.typography.bodySmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(24, 30, 60)) { fps ->
                FilterChip(selected = exportSettings.fps == fps, onClick = { onUpdate(exportSettings.copy(fps = fps)) }, label = { Text("$fps fps") })
            }
        }
        OutlinedTextField(
            value = exportSettings.fileName,
            onValueChange = { onUpdate(exportSettings.copy(fileName = it)) },
            label = { Text("اسم الملف") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        if (exportState.running) {
            LinearProgressIndicator(progress = { exportState.progress / 100f }, modifier = Modifier.fillMaxWidth())
            Text(exportState.message)
            GhostAction("إلغاء التصدير", onCancel, Modifier.fillMaxWidth())
        } else {
            PrimaryAction("تصدير MP4 وحفظه في التنزيلات", onExport, Modifier.fillMaxWidth())
        }
        exportState.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("يتم التصدير عبر Media3 Transformer الأصلي على جهازك دون أي رفع للملفات.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

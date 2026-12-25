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
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.montagai.app.EditorViewModel
import com.montagai.app.data.AspectRatio
import com.montagai.app.data.ClipType
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.ShapeKind
import com.montagai.app.data.TextPreset
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.ExportState
import com.montagai.app.editor.TimelineEngine
import com.montagai.app.ui.theme.Ink600
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Ink800
import com.montagai.app.ui.theme.Rose400
import com.montagai.app.ui.theme.TextPrimary
import com.montagai.app.ui.theme.TextSecondary
import com.montagai.app.ui.theme.Violet400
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
    val context = LocalContext.current
    val project by vm.project.collectAsState()
    val selected by vm.selectedClip.collectAsState()
    val selectedId by vm.selectedClipId.collectAsState()
    val playing by vm.preview.playing.collectAsState()
    val position by vm.preview.positionMs.collectAsState()
    val previewError by vm.preview.error.collectAsState()
    val chat by vm.chat.collectAsState()
    val aiBusy by vm.aiBusy.collectAsState()
    val aiStatus by vm.aiStatus.collectAsState()
    val aiSettings by vm.aiSettings.collectAsState()
    val exportState by vm.exportState.collectAsState()
    val exportSettings by vm.exportSettings.collectAsState()
    val canUndo by vm.canUndo.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(80f) }
    var showInspector by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    val out = remember(project.aspect, exportSettings.resolution) {
        vm.preview.outputSize(project, exportSettings)
    }
    val totalMs = remember(project.clips) { TimelineEngine.durationMs(project).coerceAtLeast(1000L) }

    LaunchedEffect(project.clips, project.aspect, project.bgColor, project.media, exportSettings.resolution, exportSettings.fps) {
        vm.preview.setComposition(project, exportSettings)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        project.name,
                        maxLines = 1,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { renameText = project.name; showRename = true },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع للمشاريع")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.undo() }, enabled = canUndo, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "تراجع")
                    }
                    IconButton(onClick = { vm.redo() }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "إعادة")
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Outlined.Settings, contentDescription = "الإعدادات")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Ink800),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // WYSIWYG native preview (no HTML, no WebView) — takes the biggest share of the screen
            // above the timeline, with the video letterboxed at the project's real aspect ratio.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.46f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val ratio = out.width.toFloat() / out.height
                Box(
                    modifier = Modifier
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF050507)),
                ) {
                    // Recreate the SurfaceView when the output size changes so its buffer matches the composition.
                    key(out.width, out.height) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                SurfaceView(ctx).apply {
                                    holder.addCallback(object : SurfaceHolder.Callback {
                                        override fun surfaceCreated(holder: SurfaceHolder) {
                                            holder.setFixedSize(out.width, out.height)
                                            vm.preview.attachSurface(holder.surface, out.width, out.height)
                                        }

                                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                            vm.preview.attachSurface(holder.surface, out.width, out.height)
                                        }

                                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                                            vm.preview.detachSurface(holder.surface)
                                        }
                                    })
                                }
                            },
                        )
                    }
                }
                previewError?.let { err ->
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color(0xCC1A0A12))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            err,
                            color = Rose400,
                            fontSize = 10.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "إعادة المحاولة",
                                color = Violet400,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { vm.preview.retry(project, exportSettings) },
                            )
                        }
                    }
                }
            }

            // Transport / time bar above the timeline (play + time + zoom), like CapCut
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(Ink700)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.preview.playPause() }, modifier = Modifier.size(42.dp)) {
                    Icon(
                        if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (playing) "إيقاف مؤقت" else "تشغيل",
                        tint = Violet400,
                    )
                }
                Text(
                    "${formatTime(position)} / ${formatTime(totalMs)}",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.weight(1f))
                ZoomButton("−") { zoom = (zoom - 20f).coerceIn(30f, 300f) }
                Text("${zoom.toInt()}", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 5.dp))
                ZoomButton("+") { zoom = (zoom + 20f).coerceIn(30f, 300f) }
            }

            // Quick actions for the selected clip (split / duplicate / delete / details)
            if (selected != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(Ink800)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "${clipTypeLabel(selected!!.type)} · ${formatTime(selected!!.durationMs)}",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    ChipAction("قص عند المؤشر") { vm.splitAtPlayhead(selectedId, position) }
                    ChipAction("تكرار") { selectedId?.let { vm.duplicateClipUi(it) } }
                    ChipAction("حذف") { selectedId?.let { vm.deleteClipUi(it); showInspector = false } }
                    ChipAction("تفاصيل", active = true) { showInspector = true }
                }
            }

            // Time ruler + tracks share one horizontal scroll; the time bar sits right above it
            TimelineView(
                project = project,
                playheadMs = position,
                playing = playing,
                selectedClipId = selectedId,
                pxPerSec = zoom,
                onSeek = { vm.setPlayheadUi(it) },
                onSelect = { vm.selectClip(it) },
                onTrim = { id, edge, newTime -> vm.trimClipUi(id, edge, newTime) },
                onMove = { id, newStart -> vm.moveClipUi(id, newStart) },
                onAdd = { tab = 0 },
            )

            // Bottom workspace: tabs and all add/edit controls live INSIDE the panel
            Column(Modifier.weight(0.54f).fillMaxWidth().background(Ink800)) {
                val tabs = listOf("وسائط", "نصوص", "رسم", "تأثيرات", "قوالب", "AI", "تصدير")
                TabRow(selectedTabIndex = tab, containerColor = Ink800, contentColor = Violet400) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = tab == index,
                            onClick = { tab = index; showInspector = false },
                            text = { Text(title, fontSize = 10.sp, maxLines = 1, fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal) },
                            unselectedContentColor = TextSecondary,
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> MediaTab(
                            project = project,
                            onPick = onPickMedia,
                            onAddMedia = { vm.addMediaToTimeline(it) },
                            onAddAll = { vm.addAllMediaToTimeline() },
                        )
                        1 -> TextTab(
                            onAddText = { text, preset -> vm.addText(text, preset) },
                            onAddSticker = { vm.addStickerUi(it) },
                            onAddShape = { kind, color -> vm.addShapeUi(kind, color) },
                        )
                        2 -> {
                            val visualAtPlayhead = project.clips
                                .filter {
                                    (it.type == ClipType.VIDEO || it.type == ClipType.IMAGE) &&
                                        position >= it.startMs && position <= it.startMs + it.durationMs
                                }
                                .firstOrNull()
                                ?: project.clips
                                    .filter { it.type == ClipType.VIDEO || it.type == ClipType.IMAGE }
                                    .minByOrNull { kotlin.math.abs(it.startMs - position) }
                            val drawAsset = visualAtPlayhead?.let { c -> project.media.firstOrNull { it.id == c.mediaId } }
                            val sourceTime = visualAtPlayhead?.let { c ->
                                c.sourceStartMs + ((position - c.startMs).coerceAtLeast(0L) * c.speed).toLong()
                            } ?: 0L
                            val drawDuration = visualAtPlayhead
                                ?.let { (it.startMs + it.durationMs - position).coerceIn(300L, 3000L) }
                                ?: 3000L
                            DrawTab(
                                aspectRatio = out.width.toFloat() / out.height.coerceAtLeast(1),
                                backdropPath = drawAsset?.filePath,
                                backdropTimeMs = sourceTime,
                                onCommit = { json -> vm.addDrawUi(json, position, drawDuration) },
                            )
                        }
                        3 -> EffectsTab(
                            selected = selected,
                            onUpdate = { patch -> selected?.let { c -> vm.updateClip(c.id) { patch(c) } } },
                            onApplyAll = { vm.applyFilterToAll(it) },
                        )
                        4 -> TemplatesTab(
                            currentAspect = project.aspect,
                            onAspect = { vm.updateProjectSettings { p -> p.copy(aspect = it) } },
                            onTemplate = { vm.applyTemplateUi(it) },
                        )
                        5 -> AiChatPanel(
                            messages = chat,
                            busy = aiBusy,
                            status = aiStatus,
                            apiKeyConfigured = aiSettings.apiKey.isNotBlank() || aiSettings.provider == com.montagai.app.data.AiProvider.OLLAMA,
                            onSend = { vm.sendAiMessage(it) },
                            onClear = { vm.clearChat() },
                            onSettings = onOpenSettings,
                        )
                        6 -> ExportTab(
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
                                .height(360.dp)
                                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                .background(Ink800),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("تفاصيل المقطع", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                IconButton(onClick = { showInspector = false }, modifier = Modifier.size(44.dp)) {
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
                                        onCutRange = { from, to, remove -> vm.cutRangeUi(sel.id, from, to, remove) },
                                        onPreview = { vm.previewClip(sel.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("اسم المشروع") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, label = { Text("اكتب الاسم") }, singleLine = true)
            },
            confirmButton = {
                PrimaryAction("حفظ", { vm.renameProject(renameText); showRename = false })
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("إلغاء") } },
        )
    }
}

internal fun clipTypeLabel(type: ClipType): String = when (type) {
    ClipType.VIDEO -> "فيديو"
    ClipType.IMAGE -> "صورة"
    ClipType.AUDIO -> "صوت"
    ClipType.TEXT -> "نص"
    ClipType.STICKER -> "ملصق"
    ClipType.SHAPE -> "شكل"
    ClipType.DRAW -> "رسم"
}

@Composable
private fun ZoomButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Ink600)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ChipAction(text: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Violet400.copy(alpha = 0.22f) else Ink600)
            .border(0.6.dp, if (active) Violet400 else Color(0xFF33374A), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 10.sp, color = if (active) Violet400 else TextPrimary, maxLines = 1)
    }
}

@Composable
private fun MediaTab(
    project: com.montagai.app.data.EditorProject,
    onPick: () -> Unit,
    onAddMedia: (String) -> Unit,
    onAddAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("مكتبة الوسائط (${project.media.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onAddAll, enabled = project.media.isNotEmpty()) { Text("الكل +", fontSize = 12.sp) }
            SmallAddAction("+ استيراد", onPick)
        }
        Spacer(Modifier.height(4.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                    .height(72.dp)
                    .background(Ink600),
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
            Text(asset.name, maxLines = 1, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(5.dp))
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
private fun TextTab(
    onAddText: (String, TextPreset) -> Unit,
    onAddSticker: (String) -> Unit,
    onAddShape: (ShapeKind, Long) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var shapeColor by remember { mutableStateOf(0xFFE53935L) }
    val shapeColors = listOf(
        0xFFE53935L to "أحمر",
        0xFF1E88E5L to "أزرق",
        0xFF43A047L to "أخضر",
        0xFFFDD835L to "أصفر",
        0xFF8E24AAL to "بنفسجي",
        0xFFFFFFFFL to "أبيض",
        0xFF111111L to "أسود",
        0xFFFF7043L to "برتقالي",
    )
    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("اكتب النص أو الترجمة...") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 2,
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TextPreset.entries) { p ->
                    SecondaryAction(p.label, { onAddText(text.ifBlank { p.label }, p) })
                }
            }
        }
        item { Text("أشكال هندسية (تُضاف فوق الفيديو)", style = MaterialTheme.typography.titleSmall) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(shapeColors) { (color, name) ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Color(color))
                            .border(
                                width = if (shapeColor == color) 2.dp else 1.dp,
                                color = if (shapeColor == color) Violet400 else Color(0xFF44485E),
                                shape = RoundedCornerShape(15.dp),
                            )
                            .clickable { shapeColor = color },
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ShapeKind.entries) { kind ->
                    Column(
                        Modifier
                            .width(62.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink700)
                            .clickable { onAddShape(kind, shapeColor) }
                            .padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(kind.glyph, color = Color(shapeColor), fontSize = 20.sp)
                        Text(kind.label, color = TextSecondary, fontSize = 9.sp, maxLines = 1)
                    }
                }
            }
        }
        item { Text("ملصقات سريعة", style = MaterialTheme.typography.titleSmall) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("✨", "🔥", "❤️", "🎬", "⭐", "🎉", "🚀", "💡", "👏", "💯")) { emoji ->
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ink700)
                            .clickable { onAddSticker(emoji) },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}

@Composable
private fun EffectsTab(
    selected: TimelineClip?,
    onUpdate: ((TimelineClip) -> TimelineClip) -> Unit,
    onApplyAll: (FilterPreset) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (selected == null) {
            Text("اختر مقطعاً من التايملاين لتعديل الفلاتر والسرعة والصوت، أو طبّق فلتراً على المشروع كاملاً.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("المقطع المحدد: ${selected.type.name} · ${formatTime(selected.durationMs)}", style = MaterialTheme.typography.titleSmall)
        }
        Text("فلاتر سريعة", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(FilterPreset.entries) { f ->
                FilterChip(selected = selected?.filter == f, onClick = {
                    if (selected != null) onUpdate { it.copy(filter = f) } else onApplyAll(f)
                }, label = { Text(f.label, fontSize = 11.sp) })
            }
        }
        if (selected != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostAction("تطبيق على الكل", { onApplyAll(selected.filter) }, Modifier.weight(1f))
                GhostAction("كتم / إرجاع الصوت", { onUpdate { it.copy(volume = if (it.volume > 0.01f) 0f else 1f) } }, Modifier.weight(1f))
            }
            EffectSlider("السرعة", selected.speed, 0.25f, 3f) { onUpdate { c -> c.copy(speed = it.coerceAtLeast(0.25f)) } }
            EffectSlider("مستوى الصوت", selected.volume, 0f, 2f) { onUpdate { c -> c.copy(volume = it) } }
            EffectSlider("تلاشي الدخول (ث)", selected.fadeInMs / 1000f, 0f, 3f) { onUpdate { c -> c.copy(fadeInMs = (it * 1000).roundToLong()) } }
            EffectSlider("تلاشي الخروج (ث)", selected.fadeOutMs / 1000f, 0f, 3f) { onUpdate { c -> c.copy(fadeOutMs = (it * 1000).roundToLong()) } }
        }
    }
}

@Composable
private fun EffectSlider(label: String, value: Float, from: Float, to: Float, onChange: (Float) -> Unit) {
    Text("$label: ${"%.2f".format(value)}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value.coerceIn(from, to), onValueChange = onChange, valueRange = from..to)
}

@Composable
private fun TemplatesTab(currentAspect: AspectRatio, onAspect: (AspectRatio) -> Unit, onTemplate: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SectionTitle("نسبة العرض (Ratio)") }
        item { RatioPicker(currentAspect, onAspect) }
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
            Box(Modifier.height(200.dp)) {
                LazyVerticalGrid(columns = GridCells.Adaptive(140.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(templates) { (id, label) ->
                        SurfaceCard(modifier = Modifier.clickable { onTemplate(id) }, color = Ink700) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** CapCut-style ratio picker: icon tiles with a white selection frame and labels underneath. */
@Composable
private fun RatioPicker(current: AspectRatio, onPick: (AspectRatio) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(AspectRatio.pickerOrder) { a ->
            val selected = current == a
            Column(
                Modifier
                    .width(62.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onPick(a) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Color(0xFF2A2C3A) else Ink700)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) Color.White else Color(0xFF343850),
                            shape = RoundedCornerShape(14.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (a == AspectRatio.ORIGINAL) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⤢", color = if (selected) Color.White else TextSecondary, fontSize = 22.sp)
                            Text("أصلي", color = if (selected) Color.White else TextSecondary, fontSize = 8.sp)
                        }
                    } else {
                        val ratio = a.width.toFloat() / a.height.coerceAtLeast(1)
                        Box(
                            Modifier
                                .height(if (ratio >= 1f) 24.dp else 38.dp)
                                .aspectRatio(ratio)
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.5.dp, if (selected) Color.White else TextSecondary, RoundedCornerShape(4.dp)),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    a.label,
                    color = if (selected) Color.White else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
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
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("التصدير المحلي إلى MP4 (H.264/AAC)", style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(360, 720, 1080)) { res ->
                FilterChip(selected = exportSettings.resolution == res, onClick = { onUpdate(exportSettings.copy(resolution = res)) }, label = { Text("$res p") })
            }
        }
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
            PrimaryAction("تصدير وحفظ في التنزيلات", onExport, Modifier.fillMaxWidth())
        }
        exportState.error?.let { Text(it, color = Rose400, style = MaterialTheme.typography.bodySmall) }
        Text("يتم التصدير على جهازك بالكامل عبر Media3 Transformer دون رفع الملفات.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

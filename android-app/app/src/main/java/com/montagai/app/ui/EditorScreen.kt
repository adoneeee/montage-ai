package com.montagai.app.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.montagai.app.ui.theme.GlassIconButton
import com.montagai.app.ui.theme.GlassSurface
import com.montagai.app.ui.theme.Ios
import com.montagai.app.ui.theme.liquidGlass
import java.io.File
import kotlin.math.roundToLong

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

    val out = remember(project.aspect, exportSettings.resolution, project.media) {
        vm.preview.outputSize(project, exportSettings)
    }
    val totalMs = remember(project.clips) { TimelineEngine.durationMs(project).coerceAtLeast(1000L) }

    LaunchedEffect(project.clips, project.aspect, project.bgColor, project.media, exportSettings.resolution, exportSettings.fps) {
        vm.preview.setComposition(project, exportSettings)
    }

    Box(Modifier.fillMaxSize().background(Ios.Bg)) {
        Column(Modifier.fillMaxSize()) {
            // ---------- Floating glass navigation bar ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassIconButton(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع للمشاريع", onClick = onBack)
                Text(
                    project.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    color = Ios.Label,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { renameText = project.name; showRename = true }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                )
                GlassIconButton(Icons.AutoMirrored.Outlined.Undo, contentDescription = "تراجع", onClick = { vm.undo() }, enabled = canUndo)
                GlassIconButton(Icons.AutoMirrored.Outlined.Redo, contentDescription = "إعادة", onClick = { vm.redo() })
                GlassIconButton(Icons.Outlined.Settings, contentDescription = "الإعدادات", onClick = onOpenSettings)
            }

            // ---------- WYSIWYG native preview (no HTML, no WebView) ----------
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.46f)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.Black)
                    .border(1.dp, Ios.Hairline, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val ratio = out.width.toFloat() / out.height
                Box(
                    modifier = Modifier
                        .aspectRatio(ratio)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF050507)),
                ) {
                    // The player renders straight into the SurfaceView at the view's own size.
                    // Do NOT call holder.setFixedSize(): a fixed buffer that ends up smaller than
                    // the requested output size crops the picture to its top-left corner, and the
                    // buffer size can be stale when the view is recreated (reopening a project,
                    // returning from the background). Letting SurfaceView size its own buffer and
                    // reporting that exact size to the player keeps the preview whole at any size.
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        val frame = holder.surfaceFrame
                                        val w = frame.width().takeIf { it > 0 } ?: width
                                        val h = frame.height().takeIf { it > 0 } ?: height
                                        vm.preview.attachSurface(holder.surface, w, h)
                                    }

                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                        vm.preview.attachSurface(holder.surface, width, height)
                                    }

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        vm.preview.detachSurface(holder.surface)
                                    }
                                })
                            }
                        },
                    )
                }
                previewError?.let { err ->
                    GlassSurface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(8.dp),
                        shape = RoundedCornerShape(16.dp),
                        strong = true,
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                err,
                                color = Ios.Red,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "إعادة المحاولة",
                                color = Ios.AccentText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { vm.preview.retry(project, exportSettings) }
                                    .padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // ---------- Transport / time bar above the timeline ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .liquidGlass(CircleShape, elevated = false)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Ios.AccentFill)
                        .clickable { vm.preview.playPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (playing) "إيقاف مؤقت" else "تشغيل",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    formatTime(position),
                    color = Ios.Label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                Text(
                    " / ${formatTime(totalMs)}",
                    color = Ios.Label2,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.weight(1f))
                ZoomButton("−") { zoom = (zoom - 20f).coerceIn(30f, 300f) }
                Text(
                    "${zoom.toInt()}",
                    color = Ios.Label2,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                ZoomButton("+") { zoom = (zoom + 20f).coerceIn(30f, 300f) }
            }

            // ---------- Quick actions for the selected clip ----------
            if (selected != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${clipTypeLabel(selected!!.type)} · ${formatTime(selected!!.durationMs)}",
                        color = Ios.Label2,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                    IosChip("قص عند المؤشر", selected = false) { vm.splitAtPlayhead(selectedId, position) }
                    IosChip("تكرار", selected = false) { selectedId?.let { vm.duplicateClipUi(it) } }
                    IosChip("حذف", selected = false) { selectedId?.let { vm.deleteClipUi(it); showInspector = false } }
                    IosChip("تفاصيل", selected = true) { showInspector = true }
                }
            }

            // ---------- Time ruler + tracks share one horizontal scroll ----------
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

            // ---------- Bottom workspace sheet: tabs + all controls live INSIDE ----------
            Column(
                Modifier
                    .weight(0.54f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Ios.Bg2),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { IosGrabber() }
                val tabs = listOf("وسائط", "نصوص", "رسم", "تأثيرات", "قوالب", "AI", "تصدير")
                IosSegmentedControl(
                    options = tabs,
                    selectedIndex = tab,
                    onSelect = { tab = it; showInspector = false },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                )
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
                                .background(Color(0x99000000))
                                .clickable { showInspector = false },
                        )
                        Column(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .heightIn(max = 480.dp)
                                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                                .background(Ios.Bg2)
                                .border(1.dp, Ios.Hairline, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
                        ) {
                            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) { IosGrabber() }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 4.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("تفاصيل المقطع", style = MaterialTheme.typography.titleLarge, color = Ios.Label, modifier = Modifier.weight(1f))
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape).background(Ios.Fill2).clickable { showInspector = false },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = "إغلاق", tint = Ios.Label, modifier = Modifier.size(18.dp))
                                }
                            }
                            LazyColumn(Modifier.fillMaxWidth()) {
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
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = Ios.Bg3,
            shape = RoundedCornerShape(28.dp),
            title = { Text("اسم المشروع", style = MaterialTheme.typography.titleMedium, color = Ios.Label) },
            text = {
                IosTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "اكتب الاسم",
                    singleLine = true,
                )
            },
            confirmButton = {
                PrimaryAction("حفظ", { vm.renameProject(renameText); showRename = false })
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text("إلغاء", color = Ios.Accent) }
            },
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
            .size(34.dp)
            .clip(CircleShape)
            .background(Ios.Fill2)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Ios.Label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MediaTab(
    project: com.montagai.app.data.EditorProject,
    onPick: () -> Unit,
    onAddMedia: (String) -> Unit,
    onAddAll: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "مكتبة الوسائط (${project.media.size})",
                style = MaterialTheme.typography.titleMedium,
                color = Ios.Label,
                modifier = Modifier.weight(1f),
            )
            if (project.media.isNotEmpty()) {
                TextButton(onClick = onAddAll) { Text("الكل +", fontSize = 13.sp, color = Ios.Accent) }
            }
            SmallAddAction("+ استيراد", onPick)
        }
        Spacer(Modifier.height(4.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            items(project.media, key = { it.id }) { asset ->
                MediaTile(asset, onClick = { onAddMedia(asset.id) })
            }
        }
    }
}

@Composable
private fun MediaTile(asset: MediaAsset, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Ios.Bg3)
            .border(1.dp, Ios.Hairline, RoundedCornerShape(16.dp))
            .clickable { onClick() },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(76.dp)
                .background(Ios.Bg4),
            contentAlignment = Alignment.Center,
        ) {
            when (asset.type) {
                ClipType.IMAGE -> AsyncImage(
                    model = File(asset.filePath),
                    contentDescription = asset.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                ClipType.AUDIO -> Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = Ios.Green)
                else -> VideoThumb(asset.filePath, asset.name)
            }
        }
        Text(
            asset.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = Ios.Label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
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
        Image(bitmap = bmp.asImageBitmap(), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else {
        Icon(Icons.Outlined.VideoFile, contentDescription = name, tint = Ios.Accent)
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
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item {
            IosTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "اكتب النص أو الترجمة...",
                minLines = 1,
                maxLines = 2,
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TextPreset.entries) { p ->
                    IosChip(p.label, selected = false) { onAddText(text.ifBlank { p.label }, p) }
                }
            }
        }
        item { SectionTitle("أشكال هندسية (تُضاف فوق الفيديو)") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shapeColors) { (color, _) ->
                    val selectedColor = shapeColor == color
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (selectedColor) 2.dp else 1.dp,
                                color = if (selectedColor) Ios.Label else Ios.Hairline,
                                shape = CircleShape,
                            )
                            .padding(3.dp)
                            .clip(CircleShape)
                            .background(Color(color))
                            .clickable { shapeColor = color },
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ShapeKind.entries) { kind ->
                    Column(
                        Modifier
                            .width(64.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Ios.Bg3)
                            .clickable { onAddShape(kind, shapeColor) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(kind.glyph, color = Color(shapeColor), fontSize = 22.sp)
                        Text(kind.label, color = Ios.Label2, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
        item { SectionTitle("ملصقات سريعة") }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("✨", "🔥", "❤️", "🎬", "⭐", "🎉", "🚀", "💡", "👏", "💯")) { emoji ->
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Ios.Bg3)
                            .clickable { onAddSticker(emoji) },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 22.sp) }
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selected == null) {
            Text(
                "اختر مقطعاً من التايملاين لتعديل الفلاتر والسرعة والصوت، أو طبّق فلتراً على المشروع كاملاً.",
                style = MaterialTheme.typography.bodySmall,
                color = Ios.Label2,
            )
        } else {
            Text(
                "المقطع المحدد: ${clipTypeLabel(selected.type)} · ${formatTime(selected.durationMs)}",
                style = MaterialTheme.typography.titleSmall,
                color = Ios.Label,
            )
        }
        Text("فلاتر سريعة", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(FilterPreset.entries) { f ->
                IosChip(f.label, selected = selected?.filter == f) {
                    if (selected != null) onUpdate { it.copy(filter = f) } else onApplyAll(f)
                }
            }
        }
        if (selected != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostAction("تطبيق على الكل", { onApplyAll(selected.filter) }, Modifier.weight(1f))
                GhostAction(
                    if (selected.volume > 0.01f) "كتم الصوت" else "إرجاع الصوت",
                    { onUpdate { it.copy(volume = if (it.volume > 0.01f) 0f else 1f) } },
                    Modifier.weight(1f),
                )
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
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = Ios.Label2, modifier = Modifier.weight(1f))
            Text("%.2f".format(value), style = MaterialTheme.typography.bodySmall, color = Ios.Label)
        }
        Slider(
            value = value.coerceIn(from, to),
            onValueChange = onChange,
            valueRange = from..to,
            colors = iosSliderColors(),
        )
    }
}

@Composable
private fun TemplatesTab(currentAspect: AspectRatio, onAspect: (AspectRatio) -> Unit, onTemplate: (String) -> Unit) {
    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(templates) { (id, label) ->
                        SurfaceCard(
                            modifier = Modifier.clickable { onTemplate(id) },
                            color = Ios.Bg3,
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Add, contentDescription = null, tint = Ios.Accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(label, style = MaterialTheme.typography.bodyMedium, color = Ios.Label)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Ratio picker: ratio tiles with an accent selection ring and labels underneath. */
@Composable
private fun RatioPicker(current: AspectRatio, onPick: (AspectRatio) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
        items(AspectRatio.pickerOrder) { a ->
            val selected = current == a
            Column(
                Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onPick(a) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) Ios.Accent.copy(alpha = 0.22f) else Ios.Bg3)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) Ios.Accent else Ios.Hairline,
                            shape = RoundedCornerShape(16.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (a == AspectRatio.ORIGINAL) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("⤢", color = if (selected) Ios.Label else Ios.Label2, fontSize = 22.sp)
                            Text("أصلي", color = if (selected) Ios.Label else Ios.Label2, style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        val ratio = a.width.toFloat() / a.height.coerceAtLeast(1)
                        Box(
                            Modifier
                                .height(if (ratio >= 1f) 24.dp else 38.dp)
                                .aspectRatio(ratio)
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.5.dp, if (selected) Ios.Label else Ios.Label2, RoundedCornerShape(4.dp)),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    a.label,
                    color = if (selected) Ios.Label else Ios.Label2,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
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
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("التصدير المحلي إلى MP4 (H.264/AAC)", style = MaterialTheme.typography.titleMedium, color = Ios.Label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الدقة", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
            listOf(360, 720, 1080).forEach { res ->
                IosChip("$res p", selected = exportSettings.resolution == res) { onUpdate(exportSettings.copy(resolution = res)) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الإطارات", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
            listOf(24, 30, 60).forEach { fps ->
                IosChip("$fps fps", selected = exportSettings.fps == fps) { onUpdate(exportSettings.copy(fps = fps)) }
            }
        }
        IosTextField(
            value = exportSettings.fileName,
            onValueChange = { onUpdate(exportSettings.copy(fileName = it)) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "اسم الملف",
            singleLine = true,
        )
        if (exportState.running) {
            IosProgressBar(exportState.progress / 100f)
            Text(exportState.message, style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
            GhostAction("إلغاء التصدير", onCancel, Modifier.fillMaxWidth(), destructive = true)
        } else {
            PrimaryAction("تصدير وحفظ في التنزيلات", onExport, Modifier.fillMaxWidth())
        }
        exportState.error?.let { Text(it, color = Ios.Red, style = MaterialTheme.typography.bodySmall) }
        Text(
            "يتم التصدير على جهازك بالكامل عبر Media3 Transformer دون رفع الملفات.",
            style = MaterialTheme.typography.bodySmall,
            color = Ios.Label2,
        )
    }
}

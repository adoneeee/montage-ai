package com.montagai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.montagai.app.data.EditorProject
import com.montagai.app.editor.TimelineEngine
import com.montagai.app.ui.theme.Cyan400
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Ink800
import com.montagai.app.ui.theme.Violet500

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    projects: List<EditorProject>,
    busy: Boolean,
    apiKeyConfigured: Boolean,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onDemo: () -> Unit,
    onSettings: () -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.MovieCreation, contentDescription = null, tint = Violet500)
                        Spacer(Modifier.width(8.dp))
                        Text("Montage AI", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Settings, contentDescription = "الإعدادات")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Ink800),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF2A1B4E), Color(0xFF12263A))))
                        .padding(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = Cyan400)
                            Spacer(Modifier.width(8.dp))
                            Text("استوديو المونتاج الأصلي", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "محرّر فيديو محلي بالكامل مع مساعد ذكاء اصطناعي، حفظ تلقائي للمشاريع، وتصدير MP4 أصلي على جهازك.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!apiKeyConfigured) {
                            Text(
                                "ℹ️ أضف مفتاح API من الإعدادات لتفعيل المساعد الذكي (يُحفظ مشفّراً).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Cyan400,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryAction("مشروع جديد", onNew, modifier = Modifier.weight(1f))
                            SecondaryAction("مشروع تجريبي", onDemo, modifier = Modifier.weight(1f), enabled = !busy)
                        }
                    }
                }
            }
            item { SectionTitle("مشاريعي (${projects.size})") }
            if (projects.isEmpty()) {
                item {
                    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(48.dp), tint = Violet500)
                            Spacer(Modifier.height(8.dp))
                            Text("لا توجد مشاريع بعد", style = MaterialTheme.typography.titleMedium)
                            Text("أنشئ مشروعاً جديداً أو جرّب المشروع التجريبي", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            items(projects, key = { it.id }) { p ->
                SurfaceCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(p.id) },
                    color = Ink700,
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Violet500, Cyan400))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.MovieCreation, contentDescription = null, tint = Color.White)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${p.aspect.label} · ${p.clips.size} مقطع · ${formatTime(TimelineEngine.durationMs(p))} · ${p.media.size} وسائط",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDuplicate(p.id) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "نسخ المشروع")
                        }
                        IconButton(onClick = { onDelete(p.id) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Delete, contentDescription = "حذف المشروع", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

package com.montagai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.montagai.app.ui.theme.GlassIconButton
import com.montagai.app.ui.theme.GlassSurface
import com.montagai.app.ui.theme.Ios
import com.montagai.app.ui.theme.IosBackdrop
import com.montagai.app.ui.theme.ScrollEdgeFade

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
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize()) {
        IosBackdrop(Modifier.fillMaxSize())

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = statusTop + 68.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- Large title (iOS) ----
            item {
                Column(Modifier.padding(start = 4.dp, top = 2.dp)) {
                    Text("المشاريع", style = MaterialTheme.typography.headlineLarge, color = Ios.Label)
                    Text(
                        "استوديو المونتاج على جهازك",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ios.Label2,
                    )
                }
            }

            // ---- Brand hero card (content layer: solid gradient, no glass) ----
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF2B2E7A), Color(0xFF4A2B86), Color(0xFF12213B)),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
                        .padding(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(Color.White.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("استوديو المونتاج الأصلي", style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text("محرّر فيديو محلي بالكامل", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.78f))
                            }
                        }
                        Text(
                            "قصّ ومونتاج وتأثيرات ونصوص وكابشنز بالذكاء الاصطناعي، وتصدير MP4 أصلي على جهازك دون رفع الملفات.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                        if (!apiKeyConfigured) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("ℹ︎", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "أضف مفتاح API من الإعدادات لتفعيل المساعد الذكي (يُحفظ مشفّراً).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.82f),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrimaryAction(
                                "مشروع جديد",
                                onNew,
                                modifier = Modifier.weight(1f),
                                color = Color.White,
                                contentColor = Color(0xFF16162A),
                            )
                            SecondaryAction(
                                "مشروع تجريبي",
                                onDemo,
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                containerColor = Color.White.copy(alpha = 0.16f),
                                contentColor = Color.White,
                            )
                        }
                    }
                }
            }

            // ---- Projects ----
            item { SectionTitle("مشاريعي (${projects.size})") }

            if (projects.isEmpty()) {
                item {
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.size(64.dp).clip(CircleShape).background(Ios.Fill2),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(28.dp), tint = Ios.Label2)
                            }
                            Text("لا توجد مشاريع بعد", style = MaterialTheme.typography.titleMedium, color = Ios.Label)
                            Text(
                                "أنشئ مشروعاً جديداً أو جرّب المشروع التجريبي الجاهز",
                                style = MaterialTheme.typography.bodySmall,
                                color = Ios.Label2,
                            )
                        }
                    }
                }
            } else {
                item {
                    IosGroup {
                        projects.forEachIndexed { index, p ->
                            ProjectRow(
                                project = p,
                                onOpen = { onOpen(p.id) },
                                onDuplicate = { onDuplicate(p.id) },
                                onDelete = { onDelete(p.id) },
                            )
                            if (index != projects.lastIndex) IosDivider(startIndent = 86)
                        }
                    }
                }
            }
        }

        // ---- Scroll edge effect: content fades where it meets the floating bar ----
        ScrollEdgeFade(Modifier.align(Alignment.TopCenter), height = statusTop + 62.dp)

        // ---- Floating glass navigation bar ----
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = statusTop + 6.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassSurface(shape = CircleShape) {
                Row(
                    Modifier.padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(Ios.AccentFill),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.MovieCreation, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Text("Montage AI", style = MaterialTheme.typography.titleSmall, color = Ios.Label, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.weight(1f))
            GlassIconButton(Icons.Outlined.Settings, contentDescription = "الإعدادات", onClick = onSettings)
        }
    }
}

@Composable
private fun ProjectRow(
    project: EditorProject,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF5A5AE0), Color(0xFF3B82F6)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.MovieCreation, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                project.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                color = Ios.Label,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${project.aspect.label} · ${project.clips.size} مقطع · ${formatTime(TimelineEngine.durationMs(project))} · ${project.media.size} وسائط",
                style = MaterialTheme.typography.bodySmall,
                color = Ios.Label2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Ios.Fill2)
                    .clickable { onDuplicate() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "نسخ المشروع", tint = Ios.Label, modifier = Modifier.size(19.dp))
            }
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Ios.Red.copy(alpha = 0.18f))
                    .clickable { onDelete() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "حذف المشروع", tint = Ios.Red, modifier = Modifier.size(19.dp))
            }
        }
    }
}

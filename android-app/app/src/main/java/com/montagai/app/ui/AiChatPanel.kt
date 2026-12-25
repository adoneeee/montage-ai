package com.montagai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.montagai.app.data.ChatMessage
import com.montagai.app.ui.theme.Ink700
import com.montagai.app.ui.theme.Violet500

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiChatPanel(
    messages: List<ChatMessage>,
    busy: Boolean,
    status: String,
    apiKeyConfigured: Boolean,
    onSend: (String) -> Unit,
    onClear: () -> Unit,
    onSettings: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("المساعد الذكي", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (!apiKeyConfigured) {
                Text("مفتاح API غير محفوظ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Settings, contentDescription = "إعدادات المساعد")
            }
            IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = "مسح المحادثة")
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    SurfaceCard(Modifier.fillMaxWidth(), color = Ink700) {
                        Column(Modifier.padding(16.dp)) {
                            Text("مرحباً! أنا مخرجك الذكي 🎬", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "أنا أشوف الفيديو وأسمع الكلام: أسوي كابشنز متزامنة، أقص اللقطات الصامتة أو الثابتة المملة، أحلل الحركة والصوت، وأنفّذ أي تعديل على التايملاين مباشرة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                listOf(
                                    "سويلي كابشنز من الكلام",
                                    "قصقص اللقطات المملة",
                                    "شوف الفيديو وحلّله",
                                    "لخّص لي الفيديو",
                                ).forEach { prompt ->
                                    AssistChip(
                                        onClick = { if (!busy) onSend(prompt) },
                                        label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                SurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (isUser) Violet500.copy(alpha = 0.22f) else Ink700,
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (isUser) "أنت" else "Montage AI", style = MaterialTheme.typography.labelSmall, color = if (isUser) Violet500 else Color(0xFF4CD4E8))
                        Spacer(Modifier.height(4.dp))
                        Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                        if (msg.toolSummary.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(msg.toolSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (busy) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Violet500)
                        Spacer(Modifier.width(8.dp))
                        Text(status.ifBlank { "جارٍ التنفيذ..." }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("مثلاً: سويلي كابشنز، قصقص اللقطات المملة...") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { if (input.isNotBlank() && !busy) { onSend(input); input = "" } },
                enabled = input.isNotBlank() && !busy,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "إرسال", tint = Violet500)
            }
        }
    }
}

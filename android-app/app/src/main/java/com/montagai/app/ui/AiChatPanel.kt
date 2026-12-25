package com.montagai.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.montagai.app.data.ChatMessage
import com.montagai.app.ui.theme.Ios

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
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("المساعد الذكي", style = MaterialTheme.typography.titleLarge, color = Ios.Label)
                if (!apiKeyConfigured) {
                    Text("مفتاح API غير محفوظ", style = MaterialTheme.typography.bodySmall, color = Ios.Red)
                }
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Ios.Fill2).clickable { onSettings() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = "إعدادات المساعد", tint = Ios.Label, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Ios.Fill2).clickable { onClear() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = "مسح المحادثة", tint = Ios.Label, modifier = Modifier.size(20.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    SurfaceCard(Modifier.fillMaxWidth(), color = Ios.Bg3) {
                        Column(Modifier.padding(16.dp)) {
                            Text("مرحباً! أنا مخرجك الذكي 🎬", style = MaterialTheme.typography.titleMedium, color = Ios.Label)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "أنا أشوف الفيديو وأسمع الكلام: أسوي كابشنز متزامنة، أقص اللقطات الصامتة أو الثابتة المملة، أحلل الحركة والصوت، وأنفّذ أي تعديل على التايملاين مباشرة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Ios.Label2,
                            )
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    "سويلي كابشنز من الكلام",
                                    "قصقص اللقطات المملة",
                                    "شوف الفيديو وحلّله",
                                    "لخّص لي الفيديو",
                                ).forEach { prompt ->
                                    IosChip(prompt, selected = false) { if (!busy) onSend(prompt) }
                                }
                            }
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.88f)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 20.dp,
                                    topEnd = 20.dp,
                                    bottomStart = if (isUser) 20.dp else 6.dp,
                                    bottomEnd = if (isUser) 6.dp else 20.dp,
                                ),
                            )
                            .background(if (isUser) Ios.AccentFill else Ios.Bg3)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            msg.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isUser) Color.White else Ios.Label,
                        )
                    }
                    if (msg.toolSummary.isNotBlank()) {
                        Text(
                            msg.toolSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = Ios.Label2,
                            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp),
                        )
                    }
                }
            }
            if (busy) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Ios.Accent)
                        Spacer(Modifier.width(8.dp))
                        Text(status.ifBlank { "جارٍ التنفيذ..." }, style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IosTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = "مثلاً: سويلي كابشنز، قصقص اللقطات المملة...",
                minLines = 1,
                maxLines = 3,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(if (input.isNotBlank() && !busy) Ios.AccentFill else Ios.Fill2)
                    .clickable(enabled = input.isNotBlank() && !busy) { onSend(input); input = "" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "إرسال",
                    tint = if (input.isNotBlank() && !busy) Color.White else Ios.Label3,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

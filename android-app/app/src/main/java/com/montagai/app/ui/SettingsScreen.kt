package com.montagai.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import com.montagai.app.data.ExportSettings
import com.montagai.app.ui.theme.Ink800
import com.montagai.app.ui.theme.Violet500
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    aiSettings: AiSettings,
    exportSettings: ExportSettings,
    onSaveAi: (AiSettings) -> Unit,
    onTestAi: suspend () -> Result<String>,
    onClearKey: () -> Unit,
    onUpdateExport: (ExportSettings) -> Unit,
    onBack: () -> Unit,
    onToast: (String) -> Unit,
) {
    var provider by remember(aiSettings.provider) { mutableStateOf(aiSettings.provider) }
    var apiKey by remember(aiSettings.apiKey) { mutableStateOf(aiSettings.apiKey) }
    var baseUrl by remember(aiSettings.baseUrl) { mutableStateOf(aiSettings.baseUrl) }
    var model by remember(aiSettings.model) { mutableStateOf(aiSettings.model) }
    var transcribeModel by remember(aiSettings.transcribeModel) { mutableStateOf(aiSettings.transcribeModel) }
    var visionAuto by remember(aiSettings.visionAuto) { mutableStateOf(aiSettings.visionAuto) }
    var showKey by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("الإعدادات") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.width(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع")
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
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Violet500)
                            Spacer(Modifier.width(8.dp))
                            Text("المساعد الذكي · حفظ مشفّر", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            "يُحفظ مفتاح API في تخزين أندرويد المشفّر (Android Keystore) ولا يُرسل إلا إلى المزوّد الذي تختاره. لا حاجة لإعادة إدخاله عند فتح التطبيق لاحقاً.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                            OutlinedTextField(
                                value = provider.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("المزوّد") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth(),
                                singleLine = true,
                            )
                            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                AiProvider.entries.forEach { p ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(p.label) },
                                        onClick = {
                                            provider = p
                                            baseUrl = p.defaultBaseUrl
                                            model = p.defaultModel
                                            expanded = false
                                        },
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("مفتاح API") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }, modifier = Modifier.width(48.dp)) {
                                    Icon(
                                        if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showKey) "إخفاء المفتاح" else "إظهار المفتاح",
                                    )
                                }
                            },
                        )
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("رابط الـ API") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("اسم النموذج") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = transcribeModel,
                            onValueChange = { transcribeModel = it },
                            label = { Text("نموذج تفريغ الصوت (اختياري)") },
                            placeholder = { Text(com.montagai.app.ai.MediaTranscriber.defaultModelLabel(provider)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Text(
                            "يُستخدم لتحويل الكلام إلى نص (الكابشنز). اتركه فارغاً للافتراضي: whisper-1 لـ OpenAI و whisper-large-v3-turbo لـ Groq. المزوّدات الأخرى تستخدم النموذج الحالي مباشرة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("المساعد يرى الفيديو", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "إرفاق لقطات من التايملاين مع كل رسالة (يتطلب نموذجاً يدعم الصور: GPT-4o / Gemini / …). إذا رفض المزوّد الصور سيرسل التطبيق النص فقط تلقائياً.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = visionAuto, onCheckedChange = { visionAuto = it })
                        }
                        if (baseUrl.contains("nvidia", ignoreCase = true)) {
                            Text(
                                "⚠️ مزوّد NVIDIA يعاني حالياً من عطل في فحص الصور: أي طلب فيه صورة يرجع HTTP 503 «content safety screening is temporarily unavailable». التطبيق يتجاوز هذا تلقائياً ويرسل النص فقط، لكن إن استمر الخطأ جرّب مزوّداً آخر (OpenAI / Gemini / OpenRouter / Groq / DeepSeek).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryAction(
                                "حفظ",
                                {
                                    onSaveAi(
                                        aiSettings.copy(
                                            provider = provider,
                                            apiKey = apiKey,
                                            baseUrl = baseUrl,
                                            model = model,
                                            transcribeModel = transcribeModel.trim(),
                                            visionAuto = visionAuto,
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                            SecondaryAction(
                                if (testing) "جارٍ الاختبار..." else "اختبار الاتصال",
                                {
                                    testing = true
                                    scope.launch {
                                        val result = onTestAi()
                                        testing = false
                                        result.onSuccess { onToast("الاتصال ناجح ✓") }
                                            .onFailure { onToast("فشل الاتصال: ${it.message}") }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                enabled = !testing,
                            )
                        }
                        if (apiKey.isNotBlank()) {
                            GhostAction("مسح المفتاح المحفوظ", { apiKey = ""; onClearKey() }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Cloud, contentDescription = null, tint = Violet500)
                            Spacer(Modifier.width(8.dp))
                            Text("إعدادات التصدير", style = MaterialTheme.typography.titleMedium)
                        }
                        Text("دقة الإخراج", style = MaterialTheme.typography.bodySmall)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(360, 720, 1080).forEachIndexed { idx, res ->
                                SegmentedButton(
                                    selected = exportSettings.resolution == res,
                                    onClick = { onUpdateExport(exportSettings.copy(resolution = res)) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 3),
                                ) { Text("$res") }
                            }
                        }
                        Text("معدل الإطارات", style = MaterialTheme.typography.bodySmall)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(24, 30, 60).forEachIndexed { idx, fps ->
                                SegmentedButton(
                                    selected = exportSettings.fps == fps,
                                    onClick = { onUpdateExport(exportSettings.copy(fps = fps)) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 3),
                                ) { Text("$fps") }
                            }
                        }
                    }
                }
            }
            item {
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("عن التطبيق", style = MaterialTheme.typography.titleMedium)
                        Text("Montage AI 2.5.0 · مشروع أندرويد أصلي (Kotlin + Compose + Media3 + Room)")
                        Text("المعرّف: com.montagai.app · يعمل محلياً بالكامل بدون إنترنت")
                        Text("المشاريع تُحفظ تلقائياً في قاعدة بيانات Room، والوسائط تُنسخ إلى تخزين التطبيق الخاص.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

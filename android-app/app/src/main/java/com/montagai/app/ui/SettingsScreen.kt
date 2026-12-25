package com.montagai.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.montagai.app.BuildConfig
import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import com.montagai.app.data.ExportSettings
import com.montagai.app.ui.theme.GlassIconButton
import com.montagai.app.ui.theme.Ios
import com.montagai.app.ui.theme.IosBackdrop
import com.montagai.app.ui.theme.ScrollEdgeFade
import kotlinx.coroutines.launch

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
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize()) {
        IosBackdrop(Modifier.fillMaxSize(), showGlow = false)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = statusTop + 68.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ======================= AI assistant =======================
            item { SectionTitle("المساعد الذكي · حفظ مشفّر") }
            item {
                IosGroup {
                    // Provider picker
                    Box {
                        Row(
                            Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = Ios.Accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("المزوّد", style = MaterialTheme.typography.bodyLarge, color = Ios.Label, modifier = Modifier.weight(1f))
                            Text(provider.label, style = MaterialTheme.typography.bodyLarge, color = Ios.Accent)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Outlined.ExpandMore, contentDescription = null, tint = Ios.Label2, modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            AiProvider.entries.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.label, color = Ios.Label) },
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
                    IosDivider()

                    // API key
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("مفتاح API", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
                        IosTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "أدخل المفتاح هنا",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showKey) "إخفاء المفتاح" else "إظهار المفتاح",
                                        tint = Ios.Label2,
                                    )
                                }
                            },
                        )
                    }
                    IosDivider()

                    // Base URL
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("رابط الـ API", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
                        IosTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "https://api.example.com/v1",
                            singleLine = true,
                        )
                    }
                    IosDivider()

                    // Model
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("اسم النموذج", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
                        IosTextField(
                            value = model,
                            onValueChange = { model = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "gpt-4o-mini",
                            singleLine = true,
                        )
                    }
                    IosDivider()

                    // Transcribe model
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("نموذج تفريغ الصوت (اختياري)", style = MaterialTheme.typography.bodySmall, color = Ios.Label2)
                        IosTextField(
                            value = transcribeModel,
                            onValueChange = { transcribeModel = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = com.montagai.app.ai.MediaTranscriber.defaultModelLabel(provider),
                            singleLine = true,
                        )
                        Text(
                            "يُستخدم لتحويل الكلام إلى نص (الكابشنز). اتركه فارغاً للافتراضي: whisper-1 لـ OpenAI و whisper-large-v3-turbo لـ Groq.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ios.Label2,
                        )
                    }
                    IosDivider()

                    // Vision toggle
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("المساعد يرى الفيديو", style = MaterialTheme.typography.bodyLarge, color = Ios.Label)
                            Text(
                                "إرفاق لقطات من التايملاين مع كل رسالة (يتطلب نموذجاً يدعم الصور). إذا رفض المزوّد الصور سيرسل التطبيق النص فقط تلقائياً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Ios.Label2,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        IosSwitch(checked = visionAuto, onCheckedChange = { visionAuto = it })
                    }
                    if (baseUrl.contains("nvidia", ignoreCase = true)) {
                        IosDivider()
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("⚠︎", color = Ios.Red, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "مزوّد NVIDIA يعاني حالياً من عطل في فحص الصور: أي طلب فيه صورة يرجع HTTP 503 «content safety screening». التطبيق يتجاوز هذا تلقائياً ويرسل النص فقط، لكن إن استمر الخطأ جرّب مزوّداً آخر (OpenAI / Gemini / OpenRouter / Groq / DeepSeek).",
                                style = MaterialTheme.typography.bodySmall,
                                color = Ios.Red,
                            )
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "يُحفظ مفتاح API في تخزين أندرويد المشفّر (Android Keystore) ولا يُرسل إلا إلى المزوّد الذي تختاره.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Ios.Label2,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        GhostAction("مسح المفتاح المحفوظ", { apiKey = ""; onClearKey() }, Modifier.fillMaxWidth(), destructive = true)
                    }
                }
            }

            // ======================= Export =======================
            item { SectionTitle("إعدادات التصدير") }
            item {
                IosGroup {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Cloud, contentDescription = null, tint = Ios.Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("دقة الإخراج", style = MaterialTheme.typography.bodyLarge, color = Ios.Label)
                        }
                        IosSegmentedControl(
                            options = listOf("360p", "720p", "1080p"),
                            selectedIndex = listOf(360, 720, 1080).indexOf(exportSettings.resolution).coerceAtLeast(0),
                            onSelect = { idx -> onUpdateExport(exportSettings.copy(resolution = listOf(360, 720, 1080)[idx])) },
                            modifier = Modifier.fillMaxWidth(),
                            equalWidth = true,
                        )
                    }
                    IosDivider()
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("معدل الإطارات", style = MaterialTheme.typography.bodyLarge, color = Ios.Label)
                        IosSegmentedControl(
                            options = listOf("24", "30", "60"),
                            selectedIndex = listOf(24, 30, 60).indexOf(exportSettings.fps).coerceAtLeast(0),
                            onSelect = { idx -> onUpdateExport(exportSettings.copy(fps = listOf(24, 30, 60)[idx])) },
                            modifier = Modifier.fillMaxWidth(),
                            equalWidth = true,
                        )
                    }
                }
            }

            // ======================= About =======================
            item { SectionTitle("عن التطبيق") }
            item {
                IosGroup {
                    AboutRow("الإصدار", "Montage AI ${BuildConfig.VERSION_NAME}")
                    IosDivider()
                    AboutRow("المعرّف", "com.montagai.app")
                    IosDivider()
                    AboutRow("التقنيات", "Kotlin · Compose · Media3 · Room")
                    IosDivider()
                    AboutRow("الخصوصية", "يعمل محلياً بالكامل")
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
            GlassIconButton(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "رجوع", onClick = onBack)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text("الإعدادات", style = MaterialTheme.typography.titleMedium, color = Ios.Label, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(44.dp))
        }
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Ios.Label, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Ios.Label2)
    }
}

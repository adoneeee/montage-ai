package com.montagai.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.montagai.app.ui.EditorScreen
import com.montagai.app.ui.HomeScreen
import com.montagai.app.ui.SettingsScreen
import com.montagai.app.ui.theme.Ios
import com.montagai.app.ui.theme.MontageTheme
import com.montagai.app.ui.theme.liquidGlass
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var picker: androidx.activity.result.ActivityResultLauncher<Array<String>>
    private var pendingImport: ((List<Uri>) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) pendingImport?.invoke(uris)
            pendingImport = null
        }
        setContent {
            MontageTheme {
                MontageApp(
                    onPickMedia = { callback ->
                        pendingImport = callback
                        picker.launch(arrayOf("video/*", "image/*", "audio/*"))
                    },
                )
            }
        }
    }

}

@Composable
private fun MontageApp(onPickMedia: (callback: (List<Uri>) -> Unit) -> Unit) {
    val vm: EditorViewModel = viewModel(factory = EditorViewModel.Factory(LocalContextCompat()))
    val projects by vm.projects.collectAsState()
    val aiSettings by vm.aiSettings.collectAsState()
    val exportSettings by vm.exportSettings.collectAsState()
    val toast by vm.toast.collectAsState()
    val busy by vm.busy.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var screen by remember { androidx.compose.runtime.mutableStateOf("home") }
    var editorOpen by remember { androidx.compose.runtime.mutableStateOf(false) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) vm.preview.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentToast = toast
    androidx.compose.runtime.LaunchedEffect(currentToast) {
        if (currentToast != null) {
            snackbar.showSnackbar(currentToast)
            vm.consumeToast()
        }
    }

    BackHandler(enabled = screen == "settings") { screen = "home" }
    BackHandler(enabled = editorOpen && screen == "home") { editorOpen = false; vm.preview.pause() }

    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
    when (screen) {
        "settings" -> SettingsScreen(
            aiSettings = aiSettings,
            exportSettings = exportSettings,
            onSaveAi = { vm.saveAiSettings(it) },
            onTestAi = { vm.testAiConnection() },
            onClearKey = { vm.clearApiKey() },
            onUpdateExport = { vm.updateExportSettings { s -> s.copy(resolution = it.resolution, fps = it.fps) } },
            onBack = { screen = "home" },
            onToast = { scope.launch { snackbar.showSnackbar(it) } },
        )
        else -> if (editorOpen) {
            EditorScreen(
                vm = vm,
                onPickMedia = { onPickMedia { uris -> vm.importMedia(uris) } },
                onOpenSettings = { screen = "settings" },
                onBack = { editorOpen = false; vm.preview.pause() },
            )
        } else {
            HomeScreen(
                projects = projects,
                busy = busy,
                apiKeyConfigured = aiSettings.apiKey.isNotBlank() || aiSettings.provider == com.montagai.app.data.AiProvider.OLLAMA,
                onOpen = { vm.openProject(it); editorOpen = true },
                onNew = { vm.createProject(); editorOpen = true },
                onDemo = { vm.createDemoProject(); editorOpen = true },
                onSettings = { screen = "settings" },
                onDuplicate = { vm.duplicateProject(it) },
                onDelete = { vm.deleteProject(it) },
            )
        }
    }
    SnackbarHost(
        hostState = snackbar,
        modifier = androidx.compose.ui.Modifier
            .align(androidx.compose.ui.Alignment.BottomCenter)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) { data ->
        Box(
            Modifier
                .liquidGlass(RoundedCornerShape(22.dp), strong = true)
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            Text(data.visuals.message, color = Ios.Label, style = MaterialTheme.typography.bodyMedium)
        }
    }
    }
}

@Composable
private fun LocalContextCompat(): android.content.Context = androidx.compose.ui.platform.LocalContext.current

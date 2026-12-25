package com.montagai.app.editor

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.montagai.app.data.EditorProject
import com.montagai.app.data.ExportSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportState(
    val running: Boolean = false,
    val progress: Int = 0,
    val message: String = "",
    val outputPath: String? = null,
    val error: String? = null,
)

/** Native Media3 Transformer export with progress and MediaStore download saving. */
class NativeExporter(
    private val context: Context,
    private val composer: NativeComposer,
) {
    private val _state = MutableStateFlow(ExportState())
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private var transformer: Transformer? = null
    private val progressHolder = ProgressHolder()

    fun export(project: EditorProject, settings: ExportSettings, onFinished: (ExportState) -> Unit = {}) {
        if (_state.value.running) return
        val outDir = File(context.cacheDir, "montage_exports").apply { mkdirs() }
        val output = File(outDir, "export_${System.currentTimeMillis()}.mp4")
        if (output.exists()) output.delete()

        _state.value = ExportState(running = true, progress = 0, message = "جارٍ تجهيز المشروع...")

        val composition: Composition = try {
            composer.build(project, settings)
        } catch (e: Exception) {
            _state.value = ExportState(error = "تعذّر تجهيز التصدير: ${e.message}")
            onFinished(_state.value)
            return
        }

        val listener = object : Transformer.Listener {
            override fun onCompleted(exportComposition: Composition, result: ExportResult) {
                val saved = saveToDownloads(output, settings.fileName)
                val done = ExportState(running = false, progress = 100, message = saved.second, outputPath = saved.first)
                _state.value = done
                transformer = null
                onFinished(done)
            }

            override fun onError(exportComposition: Composition, result: ExportResult, exception: ExportException) {
                val root = generateSequence<Throwable>(exception) { it.cause }.last()
                val detail = root.message ?: exception.message ?: "خطأ غير معروف"
                val done = ExportState(
                    running = false,
                    error = "فشل التصدير: ${exception.errorCodeName} — $detail",
                )
                _state.value = done
                transformer = null
                android.util.Log.e("MontageExport", "Export failed: ${exception.errorCodeName} / $detail", exception)
                onFinished(done)
            }
        }

        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(listener)
            .build()
        transformer = t
        _state.value = ExportState(running = true, progress = 1, message = "جارٍ التصدير بصيغة MP4...")
        t.start(composition, output.absolutePath)
    }

    fun pollProgress() {
        val t = transformer ?: return
        val state = t.getProgress(progressHolder)
        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
            val pct = progressHolder.progress.coerceIn(0, 99)
            if (pct != _state.value.progress) {
                _state.value = _state.value.copy(progress = pct, message = "جارٍ التصدير... $pct%")
            }
        }
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
        _state.value = ExportState()
    }

    private fun saveToDownloads(file: File, baseName: String): Pair<String, String> {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = baseName.ifBlank { "MontageAI" }.replace(Regex("[^\\w\\- ]"), "_")
        val displayName = "${safeName}_$stamp.mp4"
        val relative = Environment.DIRECTORY_DOWNLOADS + "/Montage AI"
        return if (android.os.Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, MimeTypes.VIDEO_MP4)
                put(MediaStore.Downloads.RELATIVE_PATH, relative)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذّر إنشاء الملف في التنزيلات")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("تعذّر فتح الملف للكتابة")
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            displayName to "تم الحفظ في التنزيلات/Montage AI/$displayName ✓"
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Montage AI")
            dir.mkdirs()
            val dest = File(dir, displayName)
            file.copyTo(dest, overwrite = true)
            android.media.MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
            displayName to "تم الحفظ في التنزيلات/Montage AI/$displayName ✓"
        }
    }
}

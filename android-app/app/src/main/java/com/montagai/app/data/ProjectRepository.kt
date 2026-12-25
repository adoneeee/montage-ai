package com.montagai.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.montagai.app.editor.DrawRenderer
import com.montagai.app.editor.TimelineEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

class ProjectRepository(
    private val context: Context,
    private val dao: MontageDao,
) {
    val mediaRoot: File get() = File(context.filesDir, "media").apply { mkdirs() }

    fun observeProjects(): Flow<List<ProjectEntity>> = dao.observeProjects()

    suspend fun listProjects(): List<EditorProject> = withContext(Dispatchers.IO) {
        dao.getAllProjects().map { entity ->
            entity.toDomain(dao.getClips(entity.id), dao.getMedia(entity.id))
        }
    }

    suspend fun loadProject(id: String): EditorProject? = withContext(Dispatchers.IO) {
        val entity = dao.getProject(id) ?: return@withContext null
        entity.toDomain(dao.getClips(id), dao.getMedia(id))
    }

    suspend fun saveProject(project: EditorProject): Unit = withContext(Dispatchers.IO) {
        dao.saveProjectState(
            ProjectEntity.from(project),
            project.clips.map { it.copy(projectId = project.id).toEntity() },
            project.media.map { it.copy(projectId = project.id).toEntity() },
        )
    }

    suspend fun createProject(name: String = "مشروع جديد", aspect: AspectRatio = AspectRatio.NINE_SIXTEEN): EditorProject =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            EditorProject(id = UUID.randomUUID().toString(), name = name, aspect = aspect, createdAt = now, updatedAt = now)
                .also { saveProject(it) }
        }

    suspend fun deleteProject(id: String): Unit = withContext(Dispatchers.IO) {
        dao.deleteProject(id)
        File(mediaRoot, id).deleteRecursively()
    }

    suspend fun duplicateProject(id: String): EditorProject? = withContext(Dispatchers.IO) {
        val source = loadProject(id) ?: return@withContext null
        val now = System.currentTimeMillis()
        val newId = UUID.randomUUID().toString()
        val clipIdMap = source.clips.associate { it.id to UUID.randomUUID().toString() }
        val copied = EditorProject(
            id = newId,
            name = source.name + " (نسخة)",
            aspect = source.aspect,
            fps = source.fps,
            bgColor = source.bgColor,
            playheadMs = 0L,
            createdAt = now,
            updatedAt = now,
            media = source.media.map { m ->
                val destDir = File(mediaRoot, newId).apply { mkdirs() }
                val dest = File(destDir, File(m.filePath).name)
                File(m.filePath).copyTo(dest, overwrite = true)
                m.copy(id = UUID.randomUUID().toString(), projectId = newId, filePath = dest.absolutePath)
            },
            clips = source.clips.map { c ->
                c.copy(id = clipIdMap[c.id] ?: UUID.randomUUID().toString(), projectId = newId)
            },
        )
        copied.also { saveProject(it) }
    }

    /** Copies picked content URIs into app-private storage so edits keep working fully offline. */
    suspend fun importMedia(projectId: String, uris: List<Uri>): List<MediaAsset> = withContext(Dispatchers.IO) {
        val dir = File(mediaRoot, projectId).apply { mkdirs() }
        val result = mutableListOf<MediaAsset>()
        for (uri in uris) {
            val name = queryDisplayName(uri) ?: "media_${System.currentTimeMillis()}"
            val ext = name.substringAfterLast('.', "").lowercase().ifBlank { "bin" }
            val outFile = File(dir, "${UUID.randomUUID()}.$ext")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                } ?: continue
                val probe = probeMedia(outFile, name)
                if (probe.type == ClipType.VIDEO || probe.type == ClipType.IMAGE || probe.type == ClipType.AUDIO) {
                    result += MediaAsset(
                        id = UUID.randomUUID().toString(),
                        projectId = projectId,
                        name = name,
                        filePath = outFile.absolutePath,
                        type = probe.type,
                        durationMs = probe.durationMs,
                        width = probe.width,
                        height = probe.height,
                        sizeBytes = outFile.length(),
                        hasAudio = probe.hasAudio,
                    )
                } else {
                    outFile.delete()
                }
            } catch (e: Exception) {
                outFile.delete()
                android.util.Log.w(TAG, "Import failed for $name: ${e.message}")
            }
        }
        val existing = dao.getMedia(projectId)
        if (result.isNotEmpty()) dao.upsertMedia(result.map { it.toEntity() })
        existing.map { it.toDomain() } + result
    }

    /** Generates a ready-to-edit local demo project with real generated media files. */
    suspend fun createDemoProject(): EditorProject = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val projectId = UUID.randomUUID().toString()
        val dir = File(mediaRoot, projectId).apply { mkdirs() }
        val scenes = listOf(
            Triple("#0F2027", "#203A43", "مونتاج ذكي"),
            Triple("#3A1C71", "#D76D77", "بضغطة زر"),
            Triple("#141E30", "#243B55", "ابدأ الآن"),
        )
        val media = mutableListOf<MediaAsset>()
        val clips = mutableListOf<TimelineClip>()
        var cursor = 0L
        scenes.forEachIndexed { index, (c1, c2, title) ->
            val file = File(dir, "demo_scene_$index.png")
            renderSceneBitmap(c1, c2, title, 720, 1280).let { bmp ->
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                bmp.recycle()
            }
            val asset = MediaAsset(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                name = "مشهد $index",
                filePath = file.absolutePath,
                type = ClipType.IMAGE,
                durationMs = 4000L,
                width = 720,
                height = 1280,
                sizeBytes = file.length(),
            )
            media += asset
            clips += TimelineClip(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                type = ClipType.IMAGE,
                mediaId = asset.id,
                trackIndex = 0,
                startMs = cursor,
                durationMs = 4000L,
                filter = FilterPreset.CINEMATIC,
                fadeInMs = 300L,
                fadeOutMs = 300L,
            )
            clips += TimelineClip(
                id = UUID.randomUUID().toString(),
                projectId = projectId,
                type = ClipType.TEXT,
                trackIndex = 1,
                startMs = cursor + 200L,
                durationMs = 3600L,
                text = title,
                fontSize = 88,
                bold = true,
                y = 0.50f,
                animIn = "pop",
                animOut = "fade",
                animMs = 700L,
            )
            cursor += 4000L
        }
        clips += TimelineClip(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            type = ClipType.SHAPE,
            trackIndex = TimelineEngine.TRACK_TEXT,
            startMs = 500L,
            durationMs = 2600L,
            shape = ShapeKind.ARROW.key,
            textColor = 0xFF4CD4E8,
            x = 0.24f,
            y = 0.76f,
            scale = 0.55f,
            rotation = -18f,
            animIn = "slide_right",
            animOut = "fade",
            animMs = 600L,
        )
        // A freehand neon underline drawn over the first scene, so the Draw tool is visible in the demo.
        clips += TimelineClip(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            type = ClipType.DRAW,
            trackIndex = TimelineEngine.TRACK_TEXT,
            startMs = 900L,
            durationMs = 3000L,
            text = "رسم",
            drawJson = DrawRenderer.encode(
                listOf(
                    DrawStroke(
                        points = listOf(0.20f, 0.615f, 0.32f, 0.655f, 0.44f, 0.615f, 0.56f, 0.655f, 0.68f, 0.615f, 0.80f, 0.645f),
                        color = 0xFFFFCC00L,
                        width = 0.014f,
                        style = "neon",
                    ),
                ),
            ),
            animIn = "fade",
            animOut = "fade",
            animMs = 300L,
        )
        EditorProject(
            id = projectId,
            name = "مشروع تجريبي",
            aspect = AspectRatio.NINE_SIXTEEN,
            createdAt = now,
            updatedAt = now,
            clips = clips,
            media = media,
        ).also { saveProject(it) }
    }

    suspend fun clearChat(projectId: String): Unit = withContext(Dispatchers.IO) { dao.clearMessages(projectId) }

    suspend fun loadChat(projectId: String): List<ChatMessage> = withContext(Dispatchers.IO) {
        dao.getMessages(projectId).map {
            ChatMessage(it.id, it.projectId, it.role, it.content, it.toolSummary, it.createdAt)
        }
    }

    suspend fun appendChat(message: ChatMessage): Unit = withContext(Dispatchers.IO) {
        dao.upsertMessage(
            ChatEntity(message.id, message.projectId, message.role, message.content, message.toolSummary, message.createdAt)
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        val colon = uri.toString().lastIndexOf(':')
        val decoded = if (colon >= 0) Uri.decode(uri.toString().substring(colon + 1)) else uri.lastPathSegment
        return decoded?.substringAfterLast('/')?.ifBlank { null }
    }

    private fun probeMedia(file: File, name: String): ProbeResult {
        val lower = name.lowercase()
        val isImage = lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".webp") || lower.endsWith(".heic")
        val isAudio = lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".m4a") ||
            lower.endsWith(".aac") || lower.endsWith(".ogg")
        val isVideo = lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv") ||
            lower.endsWith(".webm") || lower.endsWith(".3gp")
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val hasAudioTrack = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val hasVideo = width > 0 && height > 0
            val type = when {
                isImage -> ClipType.IMAGE
                isAudio || (!hasVideo && duration > 0L && !isVideo) -> ClipType.AUDIO
                isVideo || hasVideo -> ClipType.VIDEO
                hasAudioTrack -> ClipType.AUDIO
                else -> ClipType.VIDEO
            }
            ProbeResult(type, duration, width, height, hasAudioTrack)
        } catch (e: Exception) {
            val fallback = when {
                isImage -> ClipType.IMAGE
                isAudio -> ClipType.AUDIO
                else -> ClipType.VIDEO
            }
            ProbeResult(fallback, 0L, 0, 0, isAudio)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun renderSceneBitmap(c1: String, c2: String, title: String, width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.parseColor(c1), Color.parseColor(c2), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.color = Color.parseColor("#22FFFFFF")
        repeat(5) { i ->
            canvas.drawCircle(width * (0.2f + i * 0.16f), height * (0.22f + (i % 2) * 0.55f), 70f + i * 22f, paint)
        }
        return bmp
    }

    private data class ProbeResult(
        val type: ClipType,
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val hasAudio: Boolean,
    )

    companion object {
        private const val TAG = "MontageRepository"
    }
}

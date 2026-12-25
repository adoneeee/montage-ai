package com.montagai.app

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.montagai.app.ai.AiAssistant
import com.montagai.app.ai.EditorActions
import com.montagai.app.ai.FrameImage
import com.montagai.app.ai.MediaInspector
import com.montagai.app.ai.MediaTranscriber
import com.montagai.app.ai.ToolResult
import com.montagai.app.ai.Transcript
import com.montagai.app.ai.TranscriptSegment
import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import com.montagai.app.data.AspectRatio
import com.montagai.app.data.ClipType
import com.montagai.app.data.ChatMessage
import com.montagai.app.data.EditorProject
import com.montagai.app.data.ExportSettings
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.ProjectRepository
import com.montagai.app.data.SecureSettings
import com.montagai.app.data.ShapeKind
import com.montagai.app.data.TextAnimation
import com.montagai.app.data.TextPreset
import com.montagai.app.data.TimelineClip
import com.montagai.app.editor.ExportState
import com.montagai.app.editor.NativeComposer
import com.montagai.app.editor.NativeExporter
import com.montagai.app.editor.PreviewController
import com.montagai.app.editor.TimelineEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

class EditorViewModel(
    private val appContext: Context,
    private val repository: ProjectRepository,
    private val secure: SecureSettings,
) : ViewModel(), EditorActions {

    val preview = PreviewController(appContext)
    private val exporter = NativeExporter(appContext, NativeComposer(appContext))
    private val ai = AiAssistant(this)
    private val json = Json { ignoreUnknownKeys = true }

    private val _project = MutableStateFlow(EditorProject())
    val project: StateFlow<EditorProject> = _project.asStateFlow()

    private val _projects = MutableStateFlow<List<EditorProject>>(emptyList())
    val projects: StateFlow<List<EditorProject>> = _projects.asStateFlow()

    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

    val selectedClip: StateFlow<TimelineClip?> = combine(_project, _selectedClipId) { p, id ->
        p.clips.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _aiSettings = MutableStateFlow(secure.loadAiSettings())
    val aiSettings: StateFlow<AiSettings> = _aiSettings.asStateFlow()

    private val _chat = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chat: StateFlow<List<ChatMessage>> = _chat.asStateFlow()

    private val _aiBusy = MutableStateFlow(false)
    val aiBusy: StateFlow<Boolean> = _aiBusy.asStateFlow()

    private val _aiStatus = MutableStateFlow("")
    val aiStatus: StateFlow<String> = _aiStatus.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _exportState: StateFlow<ExportState> = exporter.state
    val exportState: StateFlow<ExportState> = _exportState

    private val _exportSettings = MutableStateFlow(
        ExportSettings(resolution = secure.exportResolution, fps = secure.exportFps, bitrateMbps = secure.exportBitrateMbps)
    )
    val exportSettings: StateFlow<ExportSettings> = _exportSettings.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val past = ArrayDeque<EditorProject>()
    private val future = ArrayDeque<EditorProject>()
    private var saveJob: Job? = null
    private var progressJob: Job? = null

    init {
        viewModelScope.launch {
            refreshProjects()
            val last = secure.lastProjectId
            val target = _projects.value.firstOrNull { it.id == last } ?: _projects.value.firstOrNull()
            if (target != null) openProject(target.id) else createProject()
        }
        progressJob = viewModelScope.launch {
            while (true) {
                // 60ms keeps the playhead and time readout smooth while playing.
                delay(60L)
                exporter.pollProgress()
                preview.tick()
            }
        }
    }

    fun notify(message: String) {
        _toast.value = message
        viewModelScope.launch {
            delay(3200L)
            if (_toast.value == message) _toast.value = null
        }
    }

    fun consumeToast() { _toast.value = null }

    suspend fun refreshProjects() {
        _projects.value = repository.listProjects()
    }

    fun createProject(name: String = "مشروع جديد") = viewModelScope.launch {
        val p = repository.createProject(name)
        _projects.value = repository.listProjects()
        openProject(p.id)
        notify("تم إنشاء مشروع جديد")
    }

    fun createDemoProject() = viewModelScope.launch {
        _busy.value = true
        val p = repository.createDemoProject()
        _projects.value = repository.listProjects()
        openProject(p.id)
        _busy.value = false
        notify("تم تجهيز المشروع التجريبي")
    }

    fun openProject(id: String) = viewModelScope.launch {
        val loaded = repository.loadProject(id) ?: return@launch
        _project.value = loaded
        secure.lastProjectId = id
        past.clear(); future.clear()
        updateUndoFlags()
        _selectedClipId.value = null
        _chat.value = repository.loadChat(id)
        preview.setComposition(loaded, _exportSettings.value)
        preview.pause()
    }

    fun duplicateProject(id: String) = viewModelScope.launch {
        val copy = repository.duplicateProject(id)
        _projects.value = repository.listProjects()
        if (copy != null) { openProject(copy.id); notify("تم نسخ المشروع") }
    }

    fun deleteProject(id: String) = viewModelScope.launch {
        repository.deleteProject(id)
        _projects.value = repository.listProjects()
        if (_project.value.id == id) {
            val next = _projects.value.firstOrNull()
            if (next != null) openProject(next.id) else createProject()
        }
        notify("تم حذف المشروع")
    }

    fun importMedia(uris: List<Uri>) = viewModelScope.launch {
        if (uris.isEmpty()) return@launch
        _busy.value = true
        val projectId = _project.value.id
        val imported = repository.importMedia(projectId, uris)
        mutate { it.copy(media = imported) }
        _busy.value = false
        notify("تم استيراد ${uris.size} ملف")
    }

    fun addMediaToTimeline(mediaId: String) {
        val asset = _project.value.media.firstOrNull { it.id == mediaId } ?: return
        val clip = TimelineEngine.clipFromMedia(_project.value, asset) ?: return
        mutate { p -> p.copy(clips = p.clips + TimelineEngine.addClip(p, clip)) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun selectClip(id: String?) { _selectedClipId.value = id }

    fun addText(text: String, preset: TextPreset, startMs: Long? = null, durationMs: Long = 3000L) {
        val clip = TimelineEngine.textClip(_project.value, text, preset, startMs, durationMs)
        mutate { p -> p.copy(clips = p.clips + clip) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun addStickerUi(emoji: String, startMs: Long? = null, durationMs: Long = 2500L) {
        val clip = TimelineClip(
            projectId = _project.value.id,
            type = ClipType.STICKER,
            trackIndex = TimelineEngine.TRACK_TEXT,
            startMs = startMs ?: _project.value.playheadMs,
            durationMs = durationMs,
            text = emoji,
            fontSize = 110,
            y = 0.32f,
        )
        mutate { p -> p.copy(clips = p.clips + clip) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun addShapeUi(kind: ShapeKind, color: Long, startMs: Long? = null, durationMs: Long = 3000L) {
        val clip = TimelineEngine.shapeClip(_project.value, kind, color, startMs, durationMs)
        mutate { p -> p.copy(clips = p.clips + clip) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تمت إضافة ${kind.label}")
    }

    /** Commits a freehand drawing (list of strokes as JSON) as an overlay clip at the playhead. */
    fun addDrawUi(drawJson: String, startMs: Long? = null, durationMs: Long = 3000L) {
        if (com.montagai.app.editor.DrawRenderer.parse(drawJson).isEmpty()) {
            notify("ارسم شيئاً أولاً")
            return
        }
        val clip = TimelineEngine.drawClip(_project.value, drawJson, startMs, durationMs)
        mutate { p -> p.copy(clips = p.clips + clip) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تمت إضافة الرسم على الفيديو")
    }

    fun trimClipUi(clipId: String, edge: String, newTimeMs: Long) {
        val trimmed = TimelineEngine.trimClip(_project.value, clipId, edge, newTimeMs) ?: return
        mutate { p -> p.copy(clips = p.clips.map { if (it.id == clipId) trimmed else it }) }
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun moveClipUi(clipId: String, newStartMs: Long) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        val start = TimelineEngine.freeStartFor(_project.value, clip, newStartMs)
        mutate { p ->
            p.copy(clips = p.clips.map { if (it.id == clipId) it.copy(startMs = start) else it })
        }
        preview.setComposition(_project.value, _exportSettings.value)
    }

    /** CapCut-style cut: keep only [fromMs, toMs] or remove that range and close the gap. */
    fun cutRangeUi(clipId: String, fromMs: Long, toMs: Long, remove: Boolean) {
        val next = TimelineEngine.cutRange(_project.value, clipId, fromMs, toMs, remove)
        if (next == null) {
            notify("النطاق قصير جداً — اختر جزءاً أطول")
            return
        }
        mutate { p -> p.copy(clips = next) }
        if (_selectedClipId.value == clipId && next.none { it.id == clipId }) {
            _selectedClipId.value = next.lastOrNull()?.id
        }
        preview.setComposition(_project.value, _exportSettings.value)
        notify(if (remove) "تم حذف الجزء المحدد" else "تم قص المقطع للنطاق المحدد")
    }

    fun previewClip(clipId: String) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        setPlayheadUi(clip.startMs)
        preview.seekTo(clip.startMs)
        preview.play()
    }

    fun updateClip(clipId: String, patch: (TimelineClip) -> TimelineClip) {
        mutate { p ->
            p.copy(clips = p.clips.map { if (it.id == clipId) patch(it) else it })
        }
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun deleteClipUi(clipId: String) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        mutate { p -> p.copy(clips = p.clips.filter { it.id != clipId }) }
        if (_selectedClipId.value == clipId) _selectedClipId.value = null
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun duplicateClipUi(clipId: String) {
        val clip = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        val copy = clip.copy(id = TimelineEngine.uid(), startMs = clip.startMs + clip.durationMs)
        mutate { p -> p.copy(clips = p.clips + copy) }
        _selectedClipId.value = copy.id
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun splitAtPlayhead(clipId: String? = null, atMs: Long = preview.positionMs.value) {
        val id = clipId ?: _selectedClipId.value ?: return
        val parts = TimelineEngine.splitClip(_project.value, id, atMs)
        if (parts.isEmpty()) { notify("المؤشر خارج نطاق المقطع"); return }
        mutate { p -> p.copy(clips = p.clips.filter { it.id != id } + parts) }
        _selectedClipId.value = parts.last().id
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تم تقسيم المقطع")
    }

    fun setPlayheadUi(ms: Long) {
        // Scrubbing the timeline pauses playback, like CapCut, so the playhead follows the finger.
        if (preview.playing.value) preview.pause()
        _project.update { it.copy(playheadMs = ms.coerceAtLeast(0L)) }
        preview.seekTo(ms)
    }

    fun updateProjectSettings(patch: (EditorProject) -> EditorProject) {
        mutate(patch)
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun renameProject(name: String) {
        val clean = name.trim().takeIf { it.isNotBlank() } ?: return
        updateProjectSettings { it.copy(name = clean) }
        notify("تم تغيير اسم المشروع")
    }

    fun applyFilterToAll(filter: FilterPreset) {
        mutate { p -> p.copy(clips = p.clips.map { it.copy(filter = filter) }) }
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تم تطبيق الفلتر على كل المقاطع")
    }

    fun addAllMediaToTimeline() {
        val assets = _project.value.media
        if (assets.isEmpty()) return
        mutate { p ->
            var cur = p
            assets.forEach { asset ->
                TimelineEngine.clipFromMedia(cur, asset)?.let { c ->
                    cur = cur.copy(clips = cur.clips + TimelineEngine.addClip(cur, c))
                }
            }
            cur
        }
        preview.setComposition(_project.value, _exportSettings.value)
        notify("أُضيفت ${assets.size} وسائط إلى التايملاين")
    }

    fun updateExportSettings(patch: (ExportSettings) -> ExportSettings) {
        _exportSettings.update(patch)
        val s = _exportSettings.value
        secure.exportResolution = s.resolution
        secure.exportFps = s.fps
        secure.exportBitrateMbps = s.bitrateMbps
        preview.setComposition(_project.value, s)
    }

    fun applyTemplateUi(templateId: String) {
        val (clips, aspect) = TimelineEngine.applyTemplate(_project.value, templateId)
        mutate { p -> p.copy(clips = clips, aspect = aspect) }
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تم تطبيق القالب")
    }

    fun beatCutUi(clipId: String, bpm: Int) {
        val base = _project.value.clips.firstOrNull { it.id == clipId } ?: return
        val parts = TimelineEngine.beatCut(_project.value, clipId, bpm)
        if (parts.isEmpty()) { notify("المقطع قصير جداً لالتقطيع الإيقاعي"); return }
        mutate { p -> p.copy(clips = p.clips.filter { it.id != base.id } + parts) }
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تم التقطيع على إيقاع $bpm BPM (${parts.size} مقاطع)")
    }

    fun addKeyframeUi(clipId: String, tMs: Long, props: Map<String, Float>) {
        mutate { p ->
            p.copy(clips = p.clips.map { if (it.id == clipId) TimelineEngine.addKeyframe(it, tMs, props) else it })
        }
        preview.setComposition(_project.value, _exportSettings.value)
    }

    fun undo() {
        val prev = past.removeLastOrNull() ?: return
        future.addLast(_project.value)
        _project.value = prev
        updateUndoFlags()
        scheduleSave()
        preview.setComposition(prev, _exportSettings.value)
    }

    fun redo() {
        val next = future.removeLastOrNull() ?: return
        past.addLast(_project.value)
        _project.value = next
        updateUndoFlags()
        scheduleSave()
        preview.setComposition(next, _exportSettings.value)
    }

    private fun mutate(fn: (EditorProject) -> EditorProject) {
        val before = _project.value
        val after = fn(before)
        if (after == before) return
        past.addLast(before)
        if (past.size > 60) past.removeFirst()
        future.clear()
        _project.value = after
        updateUndoFlags()
        scheduleSave()
    }

    private fun updateUndoFlags() {
        _canUndo.value = past.isNotEmpty()
        _canRedo.value = future.isNotEmpty()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        val snapshot = _project.value
        saveJob = viewModelScope.launch {
            delay(450L)
            repository.saveProject(snapshot)
            refreshProjects()
        }
    }

    fun saveAiSettings(settings: AiSettings) {
        secure.saveAiSettings(settings)
        _aiSettings.value = settings
        ai.resetVisionSuspension()
        notify("تم حفظ إعدادات الذكاء الاصطناعي بشكل مشفّر ✓")
    }

    fun clearApiKey() {
        secure.clearApiKey()
        _aiSettings.value = _aiSettings.value.copy(apiKey = "")
        ai.resetVisionSuspension()
        notify("تم مسح مفتاح API")
    }

    suspend fun testAiConnection(): Result<String> = ai.testConnection(_aiSettings.value)

    fun sendAiMessage(text: String) = viewModelScope.launch {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _aiBusy.value) return@launch
        if (_aiSettings.value.apiKey.isBlank() && _aiSettings.value.provider != com.montagai.app.data.AiProvider.OLLAMA) {
            notify("أدخل مفتاح API أولاً في الإعدادات")
            return@launch
        }
        val projectId = _project.value.id
        val user = ChatMessage(id = TimelineEngine.uid(), projectId = projectId, role = "user", content = trimmed)
        _chat.value = _chat.value + user
        repository.appendChat(user)
        _aiBusy.value = true
        _aiStatus.value = "جارٍ التفكير..."
        val history = _chat.value.dropLast(1).map { it.role to it.content }
        val settings = _aiSettings.value
        // Let the model actually SEE the video: attach a storyboard of the timeline to the message.
        // If the provider's image screening is down (NVIDIA 503) we skip the storyboard entirely.
        val attachments = if (ai.shouldAttachImages(settings)) {
            withContext(Dispatchers.IO) {
                runCatching {
                    _aiStatus.value = "جارٍ استخراج لقطات من الفيديو..."
                    MediaInspector.storyboard(_project.value, maxFrames = 6).map { f ->
                        FrameImage(
                            label = "${MediaInspector.clock(f.timelineMs)} · clip=${f.clipId} · media=${f.mediaId}",
                            base64Jpeg = f.base64Jpeg,
                        )
                    }
                }.getOrDefault(emptyList())
            }
        } else emptyList()
        val result = ai.chat(settings, history, trimmed, attachments) { _aiStatus.value = it }
        _aiBusy.value = false
        _aiStatus.value = ""
        result.onSuccess { (reply, summary) ->
            val bot = ChatMessage(id = TimelineEngine.uid(), projectId = projectId, role = "assistant", content = reply, toolSummary = summary)
            _chat.value = _chat.value + bot
            repository.appendChat(bot)
        }.onFailure { error ->
            val err = ChatMessage(id = TimelineEngine.uid(), projectId = projectId, role = "assistant", content = "⚠️ ${error.message}")
            _chat.value = _chat.value + err
            repository.appendChat(err)
        }
    }

    fun clearChat() = viewModelScope.launch {
        repository.clearChat(_project.value.id)
        _chat.value = emptyList()
    }

    fun startExport() {
        if (_exportState.value.running) return
        saveNow()
        exporter.export(_project.value, _exportSettings.value) { state ->
            if (state.error != null) notify(state.error)
            else if (state.outputPath != null) notify(state.message)
        }
    }

    fun cancelExport() = exporter.cancel()

    private fun saveNow() = viewModelScope.launch { repository.saveProject(_project.value) }

    override fun onCleared() {
        progressJob?.cancel()
        saveJob?.cancel()
        preview.release()
        super.onCleared()
    }

    /* -------------------- EditorActions (AI tool bridge) -------------------- */

    override fun currentStateJson(): String {
        val p = _project.value
        return buildJsonObject {
            put("id", p.id)
            put("name", p.name)
            put("aspect", p.aspect.name)
            put("fps", p.fps)
            put("duration_ms", TimelineEngine.durationMs(p))
            put("playhead_ms", preview.positionMs.value)
            putJsonArray("media") {
                p.media.forEach { add(buildJsonObject {
                    put("id", it.id); put("name", it.name); put("type", it.type.serialized)
                    put("duration_ms", it.durationMs)
                }) }
            }
            putJsonArray("clips") {
                p.clips.forEach { c -> add(buildJsonObject {
                    put("id", c.id); put("type", c.type.serialized); put("media_id", c.mediaId)
                    put("track", c.trackIndex); put("start_ms", c.startMs); put("duration_ms", c.durationMs)
                    put("source_start_ms", c.sourceStartMs); put("text", c.text); put("filter", c.filter.name)
                    put("x", c.x); put("y", c.y); put("speed", c.speed); put("volume", c.volume)
                    put("anim_in", c.animIn); put("anim_out", c.animOut); put("anim_ms", c.animMs)
                    put("shape", c.shape); put("opacity", c.opacity)
                    put("draw_strokes", com.montagai.app.editor.DrawRenderer.parse(c.drawJson).size)
                    put("color", String.format("#%06X", (c.textColor and 0xFFFFFF).toInt()))
                }) }
            }
        }.toString()
    }

    override fun addClip(mediaId: String, trackIndex: Int?, startMs: Long?, durationMs: Long?): ToolResult {
        val asset = _project.value.media.firstOrNull { it.id == mediaId }
            ?: return ToolResult(false, "media_id غير موجود: $mediaId")
        val base = TimelineEngine.clipFromMedia(_project.value, asset, startMs, durationMs)
            ?: return ToolResult(false, "تعذّر إنشاء المقطع")
        val clip = TimelineEngine.addClip(_project.value, base.copy(trackIndex = trackIndex ?: base.trackIndex))
        mutate { p -> p.copy(clips = p.clips + clip) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تمت إضافة المقطع", buildJsonObject { put("clip_id", clip.id) })
    }

    override fun createMontage(mediaIds: List<String>, shotDurationMs: Long): ToolResult {
        val clips = TimelineEngine.createMontage(_project.value, mediaIds, shotDurationMs)
        if (clips.isEmpty()) return ToolResult(false, "لا توجد وسائط صالحة")
        mutate { p -> p.copy(clips = p.clips + clips) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم إنشاء مونتاج من ${clips.size} لقطات", buildJsonObject {
            putJsonArray("clip_ids") { clips.forEach { add(it.id) } }
            put("duration_ms", TimelineEngine.durationMs(_project.value))
        })
    }

    override fun addText(text: String, preset: String, startMs: Long?, durationMs: Long, x: Float?, y: Float?, fontSize: Int?, color: String?): ToolResult {
        val p = runCatching { TextPreset.valueOf(preset.uppercase()) }.getOrDefault(TextPreset.TITLE)
        var clip = TimelineEngine.textClip(_project.value, text, p, startMs, durationMs)
        if (x != null) clip = clip.copy(x = x.coerceIn(0f, 1f))
        if (y != null) clip = clip.copy(y = y.coerceIn(0f, 1f))
        if (fontSize != null) clip = clip.copy(fontSize = fontSize.coerceIn(12, 300))
        if (color != null) runCatching { clip = clip.copy(textColor = android.graphics.Color.parseColor(color).toLong()) }
        mutate { state -> state.copy(clips = state.clips + clip) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تمت إضافة النص", buildJsonObject { put("clip_id", clip.id) })
    }

    override fun addSticker(emoji: String, startMs: Long?, durationMs: Long): ToolResult {
        val clip = TimelineClip(
            projectId = _project.value.id, type = ClipType.STICKER, trackIndex = TimelineEngine.TRACK_TEXT,
            startMs = startMs ?: preview.positionMs.value, durationMs = durationMs, text = emoji, fontSize = 110, y = 0.32f,
        )
        mutate { p -> p.copy(clips = p.clips + clip) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تمت إضافة الملصق", buildJsonObject { put("clip_id", clip.id) })
    }

    override fun updateClip(clipId: String, patch: JsonObject): ToolResult {
        val target = _project.value.clips.firstOrNull { it.id == clipId }
            ?: return ToolResult(false, "clip_id غير موجود")
        val updated = target.copy(
            text = patch["text"]?.toString()?.trim('"') ?: target.text,
            x = patch["x"]?.toString()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: target.x,
            y = patch["y"]?.toString()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: target.y,
            scale = patch["scale"]?.toString()?.toFloatOrNull()?.coerceIn(0.1f, 5f) ?: target.scale,
            rotation = patch["rotation"]?.toString()?.toFloatOrNull() ?: target.rotation,
            speed = patch["speed"]?.toString()?.toFloatOrNull()?.coerceIn(0.25f, 4f) ?: target.speed,
            volume = patch["volume"]?.toString()?.toFloatOrNull()?.coerceIn(0f, 2f) ?: target.volume,
            fontSize = patch["font_size"]?.toString()?.toIntOrNull() ?: target.fontSize,
            filter = patch["filter"]?.toString()?.trim('"')?.let { runCatching { FilterPreset.valueOf(it.uppercase()) }.getOrNull() } ?: target.filter,
            startMs = patch["start_ms"]?.toString()?.toLongOrNull()?.coerceAtLeast(0L) ?: target.startMs,
            durationMs = patch["duration_ms"]?.toString()?.toLongOrNull()?.coerceAtLeast(250L) ?: target.durationMs,
            fadeInMs = patch["fade_in_ms"]?.toString()?.toLongOrNull()?.coerceAtLeast(0L) ?: target.fadeInMs,
            fadeOutMs = patch["fade_out_ms"]?.toString()?.toLongOrNull()?.coerceAtLeast(0L) ?: target.fadeOutMs,
            bgEnabled = patch["bg_enabled"]?.toString()?.toBooleanStrictOrNull() ?: target.bgEnabled,
            textColor = runCatching { patch["color"]?.toString()?.trim('"')?.let { android.graphics.Color.parseColor(it).toLong() } }.getOrNull() ?: target.textColor,
            animIn = patch["anim_in"]?.toString()?.trim('"')?.let { TextAnimation.from(it).key } ?: target.animIn,
            animOut = patch["anim_out"]?.toString()?.trim('"')?.let { TextAnimation.from(it).key } ?: target.animOut,
            animMs = patch["anim_ms"]?.toString()?.toLongOrNull()?.coerceIn(100L, 5000L) ?: target.animMs,
            opacity = patch["opacity"]?.toString()?.toFloatOrNull()?.coerceIn(0f, 1f) ?: target.opacity,
            shape = patch["shape"]?.toString()?.trim('"')?.let { ShapeKind.from(it).key } ?: target.shape,
        )
        mutate { p -> p.copy(clips = p.clips.map { if (it.id == clipId) updated else it }) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم تحديث المقطع")
    }

    override fun trimClip(clipId: String, edge: String, newTimeMs: Long): ToolResult {
        val trimmed = TimelineEngine.trimClip(_project.value, clipId, edge, newTimeMs)
            ?: return ToolResult(false, "clip_id غير موجود")
        mutate { p -> p.copy(clips = p.clips.map { if (it.id == clipId) trimmed else it }) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم قص المقطع")
    }

    override fun splitClip(clipId: String, atMs: Long): ToolResult {
        val parts = TimelineEngine.splitClip(_project.value, clipId, atMs)
        if (parts.isEmpty()) return ToolResult(false, "الزمن غير صالح للتقسيم")
        mutate { p -> p.copy(clips = p.clips.filter { it.id != clipId } + parts) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم تقسيم المقطع", buildJsonObject { putJsonArray("clip_ids") { parts.forEach { add(it.id) } } })
    }

    override fun deleteClip(clipId: String): ToolResult {
        if (_project.value.clips.none { it.id == clipId }) return ToolResult(false, "clip_id غير موجود")
        deleteClipInternal(clipId)
        return ToolResult(true, "تم حذف المقطع")
    }

    private fun deleteClipInternal(clipId: String) {
        mutate { p -> p.copy(clips = p.clips.filter { it.id != clipId }) }
        if (_selectedClipId.value == clipId) _selectedClipId.value = null
        preview.setComposition(_project.value, _exportSettings.value)
    }

    override fun duplicateClip(clipId: String): ToolResult {
        val clip = _project.value.clips.firstOrNull { it.id == clipId }
            ?: return ToolResult(false, "clip_id غير موجود")
        val copy = clip.copy(id = TimelineEngine.uid(), startMs = clip.startMs + clip.durationMs)
        mutate { p -> p.copy(clips = p.clips + copy) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم تكرار المقطع", buildJsonObject { put("clip_id", copy.id) })
    }

    override fun clearTimeline(): ToolResult {
        mutate { p -> p.copy(clips = emptyList()) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم تفريغ التايملاين")
    }

    override fun setProject(name: String?, aspect: String?, bgColor: String?, fps: Int?): ToolResult {
        mutate { p ->
            p.copy(
                name = name ?: p.name,
                aspect = aspect?.let { runCatching { AspectRatio.valueOf(it.uppercase()) }.getOrNull() } ?: p.aspect,
                fps = fps?.coerceIn(24, 60) ?: p.fps,
                bgColor = runCatching { bgColor?.let { android.graphics.Color.parseColor(it).toLong() } }.getOrNull() ?: p.bgColor,
            )
        }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم تحديث إعدادات المشروع")
    }

    override fun setPlayhead(ms: Long): ToolResult {
        setPlayheadUi(ms)
        return ToolResult(true, "تم نقل المؤشر")
    }

    override fun applyTemplate(templateId: String): ToolResult {
        applyTemplateUi(templateId)
        return ToolResult(true, "تم تطبيق القالب $templateId")
    }

    override fun beatCut(clipId: String, bpm: Int): ToolResult {
        val base = _project.value.clips.firstOrNull { it.id == clipId }
            ?: return ToolResult(false, "clip_id غير موجود")
        val parts = TimelineEngine.beatCut(_project.value, clipId, bpm)
        if (parts.isEmpty()) return ToolResult(false, "المقطع قصير جداً")
        mutate { p -> p.copy(clips = p.clips.filter { it.id != base.id } + parts) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم التقطيع الإيقاعي إلى ${parts.size} مقاطع")
    }

    override fun addShape(
        shape: String,
        color: String?,
        startMs: Long?,
        durationMs: Long?,
        x: Float?,
        y: Float?,
        size: Float?,
        rotation: Float?,
    ): ToolResult {
        val kind = ShapeKind.from(shape)
        val colorLong = runCatching {
            color?.let { android.graphics.Color.parseColor(it).toLong() }
        }.getOrNull() ?: 0xFFFF3B30L
        val clip = TimelineEngine.shapeClip(
            project = _project.value,
            kind = kind,
            color = colorLong,
            startMs = startMs,
            durationMs = durationMs ?: 3000L,
            x = x ?: 0.5f,
            y = y ?: 0.5f,
            scale = size ?: 1f,
            rotation = rotation ?: 0f,
        )
        mutate { p -> p.copy(clips = p.clips + clip) }
        _selectedClipId.value = clip.id
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تمت إضافة شكل ${kind.label}", buildJsonObject { put("clip_id", clip.id) })
    }

    override fun animateClip(clipId: String, animIn: String?, animOut: String?, durationMs: Long?): ToolResult {
        val target = _project.value.clips.firstOrNull { it.id == clipId }
            ?: return ToolResult(false, "clip_id غير موجود")
        val updated = target.copy(
            animIn = animIn?.let { TextAnimation.from(it).key } ?: target.animIn,
            animOut = animOut?.let { TextAnimation.from(it).key } ?: target.animOut,
            animMs = durationMs?.coerceIn(100L, 5000L) ?: target.animMs,
        )
        mutate { p -> p.copy(clips = p.clips.map { if (it.id == clipId) updated else it }) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(true, "تم ضبط حركة الدخول/الخروج")
    }

    override fun cutClip(clipId: String, fromMs: Long, toMs: Long, mode: String): ToolResult {
        if (_project.value.clips.none { it.id == clipId }) return ToolResult(false, "clip_id غير موجود")
        val remove = mode.equals("remove", true) || mode.equals("delete", true)
        val next = TimelineEngine.cutRange(_project.value, clipId, fromMs, toMs, remove)
            ?: return ToolResult(false, "النطاق غير صالح (المدة أقل من 150ms)")
        mutate { p -> p.copy(clips = next) }
        preview.setComposition(_project.value, _exportSettings.value)
        return ToolResult(
            true,
            if (remove) "تم حذف الجزء من $fromMs إلى $toMs" else "تم قص المقطع إلى $fromMs..$toMs",
            buildJsonObject {
                putJsonArray("clip_ids") { next.forEach { add(it.id) } }
                put("duration_ms", TimelineEngine.durationMs(_project.value))
            },
        )
    }

    override fun addKeyframe(clipId: String, tMs: Long, props: Map<String, Float>): ToolResult {
        if (_project.value.clips.none { it.id == clipId }) return ToolResult(false, "clip_id غير موجود")
        addKeyframeUi(clipId, tMs, props)
        return ToolResult(true, "تمت إضافة إطار مفتاحي")
    }

    /* -------------------- seeing & hearing the video (AI tools) -------------------- */

    private val transcriber by lazy {
        MediaTranscriber(MediaTranscriber.buildClient(), json, File(appContext.cacheDir, "asr"))
    }
    private val transcriptJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Resolves a clip + its media asset, falling back to the first video (then audio) clip. */
    private fun resolveClip(clipId: String?, mediaId: String?): Pair<TimelineClip, MediaAsset>? {
        val p = _project.value
        val clip = when {
            clipId != null -> p.clips.firstOrNull { it.id == clipId } ?: return null
            mediaId != null -> p.clips.filter { it.mediaId == mediaId }.minByOrNull { it.startMs }
            else -> p.clips.filter { it.type == ClipType.VIDEO && it.trackIndex == TimelineEngine.TRACK_MAIN }.minByOrNull { it.startMs }
                ?: p.clips.filter { it.type == ClipType.VIDEO }.minByOrNull { it.startMs }
                ?: p.clips.filter { it.type == ClipType.IMAGE }.minByOrNull { it.startMs }
                ?: p.clips.filter { it.type == ClipType.AUDIO }.minByOrNull { it.startMs }
        }
        val asset = clip?.let { c -> p.media.firstOrNull { it.id == c.mediaId } }
            ?: mediaId?.let { id -> p.media.firstOrNull { it.id == id } }
            ?: p.media.firstOrNull { it.type == ClipType.VIDEO }
            ?: p.media.firstOrNull { it.type == ClipType.IMAGE }
            ?: p.media.firstOrNull { it.type == ClipType.AUDIO }
            ?: return null
        val resolved = clip ?: TimelineClip(
            id = "",
            projectId = p.id,
            type = asset.type,
            mediaId = asset.id,
            trackIndex = if (asset.type == ClipType.AUDIO) TimelineEngine.TRACK_AUDIO else TimelineEngine.TRACK_MAIN,
            startMs = 0L,
            durationMs = asset.durationMs.takeIf { it > 0L } ?: 4000L,
        )
        return resolved to asset
    }

    override fun seeVideo(mediaId: String?, startMs: Long?, endMs: Long?, count: Int?): ToolResult {
        val (clip, asset) = resolveClip(null, mediaId)
            ?: return ToolResult(false, "لا يوجد فيديو أو صورة في المشروع")
        val n = (count ?: 4).coerceIn(1, 8)
        val isImage = asset.type == ClipType.IMAGE
        val clipEnd = clip.startMs + clip.durationMs
        val tlStart = (startMs ?: clip.startMs).coerceIn(clip.startMs, (clipEnd - 100L).coerceAtLeast(clip.startMs))
        val tlEnd = (endMs ?: clipEnd).coerceIn(tlStart + 100L, clipEnd)
        _aiStatus.value = "جارٍ استخراج لقطات من الفيديو..."
        val images = mutableListOf<FrameImage>()
        val frames = mutableListOf<JsonObject>()
        for (i in 0 until n) {
            val tl = if (isImage) clip.startMs else tlStart + ((tlEnd - tlStart) * i + (tlEnd - tlStart) / 2L) / n
            val src = if (isImage) 0L else clip.sourceStartMs + ((tl - clip.startMs).coerceAtLeast(0L) * clip.speed).roundToLong()
            val b64 = MediaInspector.extractFrameBase64(asset.filePath, src, 512, 72) ?: continue
            images += FrameImage(
                label = "${MediaInspector.clock(tl)} · clip=${clip.id} · media=${asset.id}",
                base64Jpeg = b64,
            )
            frames += buildJsonObject {
                put("timeline_ms", tl)
                put("source_ms", src)
                put("clip_id", clip.id)
                put("media_id", asset.id)
            }
        }
        if (images.isEmpty()) return ToolResult(false, "تعذّر استخراج إطارات من ${asset.name}")
        return ToolResult(
            true,
            "أُرفقت ${images.size} لقطة من ${asset.name} في الرسالة التالية — افحصها ثم أكمل.",
            buildJsonObject {
                put("clip_id", clip.id)
                put("media_id", asset.id)
                putJsonArray("frames") { frames.forEach { add(it) } }
            },
            images = images,
        )
    }

    override fun analyzeMedia(clipId: String?, mediaId: String?): ToolResult {
        val (clip, asset) = resolveClip(clipId, mediaId)
            ?: return ToolResult(false, "لا يوجد مقطع فيديو أو صوت لتحليله")
        _aiStatus.value = "جارٍ تحليل الفيديو والصوت..."
        val analysis = MediaInspector.analyze(asset.filePath, asset.durationMs) { msg -> _aiStatus.value = msg }
        if (analysis.durationMs <= 0L) return ToolResult(false, "تعذّر قراءة ${asset.name}")

        fun toLocal(srcMs: Long): Long =
            ((srcMs - clip.sourceStartMs) / clip.speed).roundToLong().coerceIn(0L, clip.durationMs)

        fun mapRanges(ranges: List<LongRange>): List<List<Long>> = ranges.mapNotNull { r ->
            val s = toLocal(r.first)
            val e = toLocal(r.last + 1L)
            if (e - s >= 300L) listOf(s, e) else null
        }

        val silent = mapRanges(analysis.silent)
        val static = mapRanges(analysis.static)
        val cuts = analysis.cuts.map { toLocal(it) }.distinct()
        val speech = if (analysis.windows.isEmpty()) 0f else {
            analysis.windows.count { it.db > -40f }.toFloat() / analysis.windows.size
        }
        val metrics = buildString {
            var i = 0
            val stride = if (analysis.stepMs < 1000L) 2 else 1
            while (i < analysis.windows.size && length < 2600) {
                append(MediaInspector.metricLine(analysis.windows[i]))
                append('\n')
                i += stride
            }
        }
        return ToolResult(true, "تم تحليل ${asset.name}", buildJsonObject {
            put("clip_id", clip.id)
            put("media_id", asset.id)
            put("clip_duration_ms", clip.durationMs)
            put("has_video", analysis.hasVideo)
            put("speech_ratio", speech)
            putJsonArray("silent_local_ms") { silent.forEach { r -> add(buildJsonArray { r.forEach { add(it) } }) } }
            putJsonArray("static_local_ms") { static.forEach { r -> add(buildJsonArray { r.forEach { add(it) } }) } }
            putJsonArray("cuts_local_ms") { cuts.forEach { add(it) } }
            put("metrics", metrics)
        })
    }

    private fun ensureTranscript(asset: MediaAsset, language: String?): Transcript {
        val lang = language?.trim()?.lowercase(Locale.US).orEmpty()
        val cache = File(appContext.filesDir, "ai_cache/transcripts/${asset.id}_${lang.ifBlank { "auto" }}.json")
        if (cache.exists()) {
            val cached = runCatching { transcriptJson.decodeFromString<Transcript>(cache.readText()) }.getOrNull()
            if (cached != null && cached.segments.isNotEmpty()) return cached
        }
        val tr = transcriber.transcribe(
            _aiSettings.value,
            File(asset.filePath),
            asset.durationMs,
            language?.trim()?.ifBlank { null },
        ) { msg -> _aiStatus.value = msg }
        val stored = tr.copy(mediaId = asset.id, language = tr.language.ifBlank { lang })
        runCatching {
            cache.parentFile?.mkdirs()
            cache.writeText(transcriptJson.encodeToString(stored))
        }
        return stored
    }

    override fun transcribeMedia(clipId: String?, mediaId: String?, language: String?): ToolResult {
        val (clip, asset) = resolveClip(clipId, mediaId)
            ?: return ToolResult(false, "لا يوجد مقطع صوتي أو فيديو")
        val tr = runCatching { ensureTranscript(asset, language) }.getOrElse {
            return ToolResult(false, it.message ?: "تعذّر تفريغ الصوت")
        }
        if (tr.segments.isEmpty()) return ToolResult(false, "لم يُعثر على كلام في ${asset.name}")
        val local = tr.segments.mapNotNull { seg ->
            val s = ((seg.startMs - clip.sourceStartMs) / clip.speed).roundToLong()
            val e = ((seg.endMs - clip.sourceStartMs) / clip.speed).roundToLong()
            if (e <= 0L || s >= clip.durationMs) null
            else TranscriptSegment(s.coerceAtLeast(0L), e.coerceAtMost(clip.durationMs), seg.text)
        }
        return ToolResult(true, "تم تفريغ ${local.size} مقطع كلام من ${asset.name}", buildJsonObject {
            put("clip_id", clip.id)
            put("media_id", asset.id)
            put("language", tr.language)
            put("text", tr.text.take(4000))
            putJsonArray("segments") {
                local.take(120).forEach { seg ->
                    add(buildJsonObject {
                        put("start_ms", seg.startMs)
                        put("end_ms", seg.endMs)
                        put("text", seg.text)
                    })
                }
            }
        })
    }

    private fun splitCaptionText(text: String, maxLen: Int): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (w in words) {
            when {
                cur.isEmpty() -> cur.append(w)
                cur.length + 1 + w.length <= maxLen -> cur.append(' ').append(w)
                else -> {
                    out += cur.toString()
                    cur.setLength(0)
                    cur.append(w)
                }
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    override fun addCaptions(clipId: String?, mediaId: String?, language: String?, preset: String?, maxChars: Int?): ToolResult {
        val (clip, asset) = resolveClip(clipId, mediaId)
            ?: return ToolResult(false, "لا يوجد مقطع فيديو أو صوت")
        if (asset.type == ClipType.IMAGE) return ToolResult(false, "المقطع المحدد صورة بلا صوت")
        val tr = runCatching { ensureTranscript(asset, language) }.getOrElse {
            return ToolResult(false, it.message ?: "تعذّر تفريغ الصوت")
        }
        val segs = tr.segments.filter { it.text.isNotBlank() }
        if (segs.isEmpty()) return ToolResult(false, "لم يُعثر على كلام في ${asset.name}")

        val maxLen = (maxChars ?: 42).coerceIn(16, 120)
        val style = when (preset?.lowercase(Locale.US)) {
            "subtitle" -> TextPreset.SUBTITLE
            "lower_third" -> TextPreset.LOWER_THIRD
            else -> TextPreset.CAPTION
        }
        val p = _project.value
        val newClips = mutableListOf<TimelineClip>()
        for (seg in segs) {
            val sLocal = ((seg.startMs - clip.sourceStartMs) / clip.speed).roundToLong()
            val eLocal = ((seg.endMs - clip.sourceStartMs) / clip.speed).roundToLong()
            if (eLocal <= 0L || sLocal >= clip.durationMs) continue
            val s = sLocal.coerceIn(0L, clip.durationMs)
            val e = eLocal.coerceIn(0L, clip.durationMs)
            if (e - s < 150L) continue
            val chunks = splitCaptionText(seg.text, maxLen)
            if (chunks.isEmpty()) continue
            val totalChars = chunks.sumOf { it.length }.coerceAtLeast(1)
            var cursor = s
            for ((idx, chunk) in chunks.withIndex()) {
                val dur = ((e - s) * chunk.length / totalChars).coerceAtLeast(350L)
                val end = if (idx == chunks.lastIndex) e else minOf(cursor + dur, e)
                val finalEnd = maxOf(end, cursor + 250L)
                newClips += TimelineClip(
                    id = TimelineEngine.uid(),
                    projectId = p.id,
                    type = ClipType.TEXT,
                    trackIndex = TimelineEngine.TRACK_TEXT,
                    startMs = clip.startMs + cursor,
                    durationMs = (finalEnd - cursor).coerceAtLeast(250L),
                    text = chunk,
                    fontFamily = "caption",
                    fontSize = style.fontSize,
                    bold = style.bold,
                    y = if (style == TextPreset.LOWER_THIRD) 0.78f else 0.84f,
                    bgEnabled = false,
                    animIn = "fade",
                    animOut = "fade",
                    animMs = 150L,
                )
                cursor += dur
                if (cursor >= e) break
            }
        }
        if (newClips.isEmpty()) return ToolResult(false, "كل الكلام خارج نطاق المقطع المحدد")
        mutate { state ->
            val from = clip.startMs
            val to = clip.startMs + clip.durationMs
            val kept = state.clips.filterNot { c ->
                c.type == ClipType.TEXT && c.fontFamily == "caption" && c.startMs < to && c.startMs + c.durationMs > from
            }
            state.copy(clips = kept + newClips)
        }
        preview.setComposition(_project.value, _exportSettings.value)
        notify("تمت إضافة ${newClips.size} كابشن متزامن مع الكلام")
        return ToolResult(true, "تم إنشاء ${newClips.size} كابشن متزامن مع الكلام", buildJsonObject {
            put("caption_count", newClips.size)
            putJsonArray("caption_clip_ids") { newClips.forEach { add(it.id) } }
            putJsonArray("captions") {
                newClips.take(40).forEach { c ->
                    add(buildJsonObject {
                        put("start_ms", c.startMs)
                        put("duration_ms", c.durationMs)
                        put("text", c.text)
                    })
                }
            }
        })
    }

    override fun autoCutBoring(clipId: String?, mode: String?, sensitivity: Float?): ToolResult {
        val p = _project.value
        val (clip, asset) = resolveClip(clipId, null) ?: return ToolResult(false, "لا يوجد مقطع فيديو")
        if (clip.type != ClipType.VIDEO) return ToolResult(false, "هذا المقطع ليس فيديو — اختر مقطع فيديو")
        _aiStatus.value = "جارٍ البحث عن اللقطات المملة..."
        val analysis = MediaInspector.analyze(asset.filePath, asset.durationMs, sensitivity ?: 0.5f) { msg -> _aiStatus.value = msg }
        if (analysis.durationMs <= 0L) return ToolResult(false, "تعذّر قراءة ${asset.name}")
        val srcRanges = when (mode?.lowercase(Locale.US)) {
            "silence" -> analysis.silent
            "static" -> analysis.static
            else -> analysis.silent + analysis.static
        }
        val local = srcRanges.mapNotNull { r ->
            val s = ((r.first - clip.sourceStartMs) / clip.speed).roundToLong().coerceIn(0L, clip.durationMs)
            val e = ((r.last + 1L - clip.sourceStartMs) / clip.speed).roundToLong().coerceIn(0L, clip.durationMs)
            if (e - s >= 400L) s to e else null
        }.sortedBy { it.first }
        if (local.isEmpty()) {
            return ToolResult(true, "لم أجد أجزاءً صامتة أو ثابتة في هذا المقطع بهذه الحساسية", buildJsonObject {
                put("clip_id", clip.id)
                put("silent_count", analysis.silent.size)
                put("static_count", analysis.static.size)
            })
        }
        val merged = mutableListOf<Pair<Long, Long>>()
        for (r in local) {
            val last = merged.lastOrNull()
            if (last != null && r.first <= last.second + 100L) {
                merged[merged.size - 1] = last.first to maxOf(last.second, r.second)
            } else {
                merged += r
            }
        }
        val removed = merged.sumOf { it.second - it.first }
        if (clip.durationMs - removed < 1200L) {
            return ToolResult(
                false,
                "المقطع شبه كله صامت/ثابت (${String.format(Locale.US, "%.1f", removed / 1000.0)} ث من ${String.format(Locale.US, "%.1f", clip.durationMs / 1000.0)} ث) — لم أحذف شيئاً حتى لا يختفي المقطع",
            )
        }
        val next = TimelineEngine.removeRanges(p, clip.id, merged) ?: return ToolResult(false, "تعذّر حذف النطاقات")
        mutate { it.copy(clips = next) }
        preview.setComposition(_project.value, _exportSettings.value)
        val removedText = String.format(Locale.US, "%.1f", removed / 1000.0)
        notify("تم حذف $removedText ثانية من اللقطات المملة")
        return ToolResult(true, "تم حذف $removedText ثانية (${merged.size} نطاق) من ${asset.name}", buildJsonObject {
            put("clip_id", clip.id)
            put("removed_ms", removed)
            put("remaining_ms", clip.durationMs - removed)
            putJsonArray("removed_ranges_local_ms") {
                merged.forEach { r -> add(buildJsonArray { add(r.first); add(r.second) }) }
            }
            put("timeline_duration_ms", TimelineEngine.durationMs(_project.value))
        })
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = context.applicationContext as MontageApplication
            return EditorViewModel(app, app.repository, app.secure) as T
        }
    }
}

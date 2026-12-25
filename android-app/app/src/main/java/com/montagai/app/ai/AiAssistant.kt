package com.montagai.app.ai

import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Non-2xx response from an OpenAI-compatible endpoint (kept typed so callers can react to the code). */
class AiHttpException(val code: Int, val body: String) : Exception("HTTP $code: ${body.take(300)}")

data class ToolResult(
    val ok: Boolean,
    val message: String,
    val data: JsonElement? = null,
    /** Frames to attach to the next model turn (see_video). Never serialized into the tool message. */
    val images: List<FrameImage> = emptyList(),
) {
    fun toJson(): String = buildJsonObject {
        put("ok", ok)
        put("message", message)
        data?.let { put("data", it) }
    }.toString()
}

/** Native editor operations exposed to the AI assistant as function-calling tools. */
interface EditorActions {
    fun currentStateJson(): String
    fun addClip(mediaId: String, trackIndex: Int?, startMs: Long?, durationMs: Long?): ToolResult
    fun createMontage(mediaIds: List<String>, shotDurationMs: Long): ToolResult
    fun addText(text: String, preset: String, startMs: Long?, durationMs: Long, x: Float?, y: Float?, fontSize: Int?, color: String?): ToolResult
    fun addSticker(emoji: String, startMs: Long?, durationMs: Long): ToolResult
    fun addShape(shape: String, color: String?, startMs: Long?, durationMs: Long?, x: Float?, y: Float?, size: Float?, rotation: Float?): ToolResult
    fun animateClip(clipId: String, animIn: String?, animOut: String?, durationMs: Long?): ToolResult
    fun cutClip(clipId: String, fromMs: Long, toMs: Long, mode: String): ToolResult
    fun updateClip(clipId: String, patch: JsonObject): ToolResult
    fun trimClip(clipId: String, edge: String, newTimeMs: Long): ToolResult
    fun splitClip(clipId: String, atMs: Long): ToolResult
    fun deleteClip(clipId: String): ToolResult
    fun duplicateClip(clipId: String): ToolResult
    fun clearTimeline(): ToolResult
    fun setProject(name: String?, aspect: String?, bgColor: String?, fps: Int?): ToolResult
    fun setPlayhead(ms: Long): ToolResult
    fun applyTemplate(templateId: String): ToolResult
    fun beatCut(clipId: String, bpm: Int): ToolResult
    fun addKeyframe(clipId: String, tMs: Long, props: Map<String, Float>): ToolResult

    /* -------- seeing & hearing the video -------- */
    fun seeVideo(mediaId: String?, startMs: Long?, endMs: Long?, count: Int?): ToolResult
    fun analyzeMedia(clipId: String?, mediaId: String?): ToolResult
    fun transcribeMedia(clipId: String?, mediaId: String?, language: String?): ToolResult
    fun addCaptions(clipId: String?, mediaId: String?, language: String?, preset: String?, maxChars: Int?): ToolResult
    fun autoCutBoring(clipId: String?, mode: String?, sensitivity: Float?): ToolResult
}

class AiAssistant(private val actions: EditorActions) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * Provider+model key whose host rejects image inputs right now (e.g. NVIDIA's hosted API has been
     * returning 503 "content safety screening is temporarily unavailable" for every request carrying an
     * image). Once seen, later turns skip attaching frames instead of failing every time.
     */
    @Volatile private var visionSuspendedKey: String? = null

    fun resetVisionSuspension() { visionSuspendedKey = null }

    /** True when the current settings allow attaching timeline frames to the request. */
    fun shouldAttachImages(settings: AiSettings): Boolean =
        settings.visionAuto &&
            settings.provider != AiProvider.DEEPSEEK &&
            visionSuspendedKey != settingsKey(settings)

    private fun settingsKey(settings: AiSettings): String =
        settings.baseUrl.trim().trimEnd('/').lowercase() + "|" + settings.model.trim().lowercase()

    suspend fun testConnection(settings: AiSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("model", settings.model)
                put("max_tokens", 8)
                putJsonArray("messages") {
                    add(buildJsonObject { put("role", "user"); put("content", "ping") })
                }
            }.toString()
            val response = try {
                execute(settings, body)
            } catch (e: Exception) {
                throw IllegalStateException(describeError(e), e)
            }
            val content = response.jsonObject["choices"]?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            content ?: "ok"
        }
    }

    /**
     * Runs one assistant turn. [attachments] is the storyboard of the current timeline (frames the
     * model can literally see); tool calls may add more frames (see_video) mid-turn.
     */
    suspend fun chat(
        settings: AiSettings,
        history: List<Pair<String, String>>,
        userMessage: String,
        attachments: List<FrameImage> = emptyList(),
        onProgress: (String) -> Unit,
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            var messages = mutableListOf<JsonObject>()
            messages += systemMessage()
            for (h in history.takeLast(12)) {
                messages += buildJsonObject { put("role", h.first); put("content", h.second) }
            }
            var allowImages = visionSuspendedKey != settingsKey(settings)
            messages += userMessageNode(
                userMessage,
                if (allowImages) attachments else emptyList(),
                suppressed = !allowImages && attachments.isNotEmpty(),
            )

            val toolSummary = StringBuilder()
            var finalText = ""
            var rounds = 0
            while (rounds < MAX_ROUNDS) {
                rounds++
                val resp = try {
                    execute(settings, buildBody(settings, messages))
                } catch (e: Exception) {
                    val http = e as? AiHttpException
                    // NVIDIA's hosted API (and similar) return 503 "content safety screening is temporarily
                    // unavailable" for ANY request that carries an image; text-only requests still work.
                    val screeningDown = http?.code == 503 && isScreeningError(http.body)
                    // Text-only models reject image parts with HTTP 400/422: drop the frames and retry once.
                    val imagesRejected = hasImages(messages) && (http?.code == 400 || http?.code == 422)
                    if (hasImages(messages) && (screeningDown || imagesRejected)) {
                        if (screeningDown) {
                            visionSuspendedKey = settingsKey(settings)
                            toolSummary.append("⚠️ فحص الصور عند المزوّد معطّل (503) — أُرسل النص فقط. ")
                        }
                        allowImages = false
                        messages = stripImages(messages)
                        execute(settings, buildBody(settings, messages))
                    } else if (http != null && http.code in 502..504) {
                        // Transient gateway error: one short retry before giving up.
                        delay(1500)
                        execute(settings, buildBody(settings, messages))
                    } else {
                        throw e
                    }
                }
                val choices = resp.jsonObject["choices"]?.jsonArray ?: emptyList<JsonElement>()
                val message = choices.firstOrNull()?.jsonObject?.get("message")?.jsonObject ?: break
                val calls = message["tool_calls"]?.jsonArray ?: emptyList<JsonElement>()
                if (calls.isEmpty()) {
                    finalText = message["content"]?.jsonPrimitive?.contentOrNull ?: "تم ✓"
                    break
                }
                messages += message
                val pendingImages = mutableListOf<FrameImage>()
                for (call in calls) {
                    val callId = call.jsonObject["id"]?.jsonPrimitive?.contentOrNull ?: "call"
                    val fn = call.jsonObject["function"]?.jsonObject ?: continue
                    val name = fn["name"]?.jsonPrimitive?.contentOrNull ?: continue
                    val argsRaw = fn["arguments"]?.jsonPrimitive?.contentOrNull ?: "{}"
                    val args = runCatching { json.parseToJsonElement(argsRaw).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                    onProgress("تنفيذ: $name")
                    val result = runCatching { executeTool(name, args) }
                        .getOrElse { ToolResult(false, it.message ?: "خطأ في الأداة") }
                    toolSummary.append(if (result.ok) "✓ $name; " else "✗ $name: ${result.message}; ")
                    if (result.images.isNotEmpty()) pendingImages += result.images
                    messages += buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", callId)
                        put("content", result.toJson())
                    }
                }
                if (pendingImages.isNotEmpty()) {
                    if (allowImages) {
                        messages += framesNode(pendingImages)
                    } else {
                        messages += buildJsonObject {
                            put("role", "user")
                            put(
                                "content",
                                "تعذّر إرفاق ${pendingImages.size} لقطة لأن خدمة فحص الصور عند المزوّد معطّلة حالياً (HTTP 503). " +
                                    "لا تدّعي أنك رأيت هذه اللقطات؛ استخدم analyze_media أو transcribe_media ثم أكمل.",
                            )
                        }
                    }
                }
                // Refresh the state snapshot before the next round so the model sees the new timeline.
                messages[0] = systemMessage()
            }
            if (finalText.isBlank()) finalText = "تم تنفيذ الطلب. $toolSummary"
            finalText.trim() to toolSummary.toString().trim()
        }.recoverCatching { e ->
            throw IllegalStateException(describeError(e), e)
        }
    }

    private fun isScreeningError(body: String): Boolean {
        val b = body.lowercase()
        return b.contains("safety screening") || b.contains("content safety") || b.contains("screening is temporarily")
    }

    /** Turns raw HTTP/network failures into an Arabic message the user can act on. */
    private fun describeError(e: Throwable): String {
        val http = e as? AiHttpException
        if (http == null) {
            return when (e) {
                is SocketTimeoutException -> "انتهت مهلة الاتصال بالمزوّد. تحقق من الإنترنت أو أعد المحاولة."
                is UnknownHostException -> "تعذّر الوصول إلى الخادم (لا يوجد اتصال بالإنترنت أو الرابط غير صحيح)."
                is IOException -> "تعذّر الاتصال بالمزوّد: ${e.message ?: e.javaClass.simpleName}"
                else -> e.message ?: e.javaClass.simpleName
            }
        }
        return when {
            http.code == 401 || http.code == 403 ->
                "HTTP ${http.code} — مفتاح API غير صحيح أو غير مصرّح له. راجع المفتاح في الإعدادات."
            http.code == 404 ->
                "HTTP 404 — لم يُعثر على النموذج أو الرابط. تأكد من اسم النموذج ورابط الـ API."
            http.code == 429 ->
                "HTTP 429 — تجاوزت حدّ الطلبات المسموح. انتظر قليلاً ثم أعد المحاولة."
            http.code == 503 && isScreeningError(http.body) ->
                "HTTP 503 — خدمة الفحص الأمني (content safety screening) عند المزوّد معطّلة مؤقتاً، وهذا عطل من جهة المزوّد وليس من التطبيق. " +
                    "حاول التطبيق إرسال النص فقط لكن الخدمة ما زالت ترفض. جرّب مزوّداً آخر (OpenAI / Gemini / OpenRouter / Groq / DeepSeek) أو أعد المحاولة لاحقاً."
            http.code in 502..504 ->
                "HTTP ${http.code} — خدمة المزوّد غير متاحة مؤقتاً. أعد المحاولة بعد قليل."
            else -> "HTTP ${http.code}: ${http.body.take(300)}"
        }
    }

    private fun systemMessage(): JsonObject = buildJsonObject {
        put("role", "system")
        put("content", SYSTEM_PROMPT + "\n\nCURRENT_PROJECT_STATE:\n" + actions.currentStateJson())
    }

    private fun buildBody(settings: AiSettings, messages: List<JsonObject>): String = buildJsonObject {
        put("model", settings.model)
        put("temperature", settings.temperature)
        putJsonArray("messages") { messages.forEach { add(it) } }
        put("tools", toolDefinitions())
        put("tool_choice", "auto")
    }.toString()

    private fun userMessageNode(text: String, attachments: List<FrameImage>, suppressed: Boolean = false): JsonObject {
        if (attachments.isEmpty()) {
            val note = if (suppressed) {
                "\n\n(ملاحظة: خدمة فحص الصور عند المزوّد معطّلة حالياً (HTTP 503)، لذلك لم تُرفق لقطات الفيديو. " +
                    "لا تدّعي أنك شاهدت الفيديو؛ استخدم analyze_media و transcribe_media لتحليله.)"
            } else ""
            return buildJsonObject { put("role", "user"); put("content", text + note) }
        }
        val intro = buildString {
            append("لقطات من الفيديو الحالي (من التايملاين، كل لقطة مع توقيتها):\n")
            attachments.forEachIndexed { i, img -> append("${i + 1}. ${img.label}\n") }
            append("(استخدم see_video لمشاهدة لقطات إضافية من نطاق محدد.)")
        }
        return buildJsonObject {
            put("role", "user")
            putJsonArray("content") {
                add(buildJsonObject { put("type", "text"); put("text", "$text\n\n$intro") })
                attachments.forEach { add(imagePart(it)) }
            }
        }
    }

    private fun framesNode(images: List<FrameImage>): JsonObject {
        val intro = buildString {
            append("هذه اللقطات التي طلبتها عبر see_video (كل لقطة مع توقيتها على التايملاين):\n")
            images.forEachIndexed { i, img -> append("${i + 1}. ${img.label}\n") }
        }
        return buildJsonObject {
            put("role", "user")
            putJsonArray("content") {
                add(buildJsonObject { put("type", "text"); put("text", intro) })
                images.forEach { add(imagePart(it)) }
            }
        }
    }

    private fun imagePart(img: FrameImage): JsonObject = buildJsonObject {
        put("type", "image_url")
        putJsonObject("image_url") {
            put("url", "data:image/jpeg;base64,${img.base64Jpeg}")
            put("detail", "low")
        }
    }

    private fun hasImages(messages: List<JsonObject>): Boolean = messages.any { m ->
        val c = m["content"]
        c is JsonArray && c.any { part -> (part as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull == "image_url" }
    }

    /** Replaces image parts with a short note so text-only models can still answer. */
    private fun stripImages(messages: List<JsonObject>): MutableList<JsonObject> {
        val out = mutableListOf<JsonObject>()
        for (m in messages) {
            val c = m["content"]
            val isImageArray = c is JsonArray && c.any { part ->
                (part as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull == "image_url"
            }
            if (!isImageArray) {
                out += m
                continue
            }
            val text = (c as JsonArray).mapNotNull { part ->
                val o = part as? JsonObject ?: return@mapNotNull null
                if (o["type"]?.jsonPrimitive?.contentOrNull == "text") o["text"]?.jsonPrimitive?.contentOrNull else null
            }.joinToString("\n")
            out += buildJsonObject {
                for ((k, v) in m) if (k != "content") put(k, v)
                put(
                    "content",
                    "$text\n(ملاحظة: لم تُرفق اللقطات مع هذه الرسالة — إمّا لأن النموذج الحالي لا يدعم الصور أو لأن خدمة فحص الصور عند المزوّد معطّلة. " +
                        "لا تدّعي أنك شاهدت الفيديو؛ استخدم analyze_media و transcribe_media لتحليل المحتوى.)",
                )
            }
        }
        return out
    }

    private fun execute(settings: AiSettings, body: String): JsonElement {
        var url = settings.baseUrl.trim().trimEnd('/')
        if (!url.endsWith("/chat/completions")) {
            url = if (url.endsWith("/v1") || url.endsWith("/openai")) "$url/chat/completions" else "$url/v1/chat/completions"
        }
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
        if (settings.apiKey.isNotBlank()) builder.header("Authorization", "Bearer ${settings.apiKey.trim()}")
        if (settings.provider.name == "OPENROUTER") {
            builder.header("HTTP-Referer", "https://montagai.app")
            builder.header("X-Title", "Montage AI")
        }
        val request = builder.post(body.toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string() ?: ""
            if (!response.isSuccessful) {
                throw AiHttpException(response.code, text)
            }
            return json.parseToJsonElement(text)
        }
    }

    private fun executeTool(name: String, args: JsonObject): ToolResult = when (name) {
        "get_project_state" -> ToolResult(true, "state", json.parseToJsonElement(actions.currentStateJson()))
        "add_clip" -> actions.addClip(
            args.str("media_id"),
            args.int("track_index"),
            args.long("start_ms"),
            args.long("duration_ms"),
        )
        "create_montage" -> actions.createMontage(
            args["media_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull() } ?: emptyList(),
            args.long("shot_duration_ms") ?: 4000L,
        )
        "add_text" -> actions.addText(
            args.str("text"),
            args.str("preset") ?: "title",
            args.long("start_ms"),
            args.long("duration_ms") ?: 3000L,
            args.float("x"),
            args.float("y"),
            args.int("font_size"),
            args.str("color"),
        )
        "add_sticker" -> actions.addSticker(args.str("emoji") ?: "✨", args.long("start_ms"), args.long("duration_ms") ?: 2500L)
        "add_shape" -> actions.addShape(
            args.str("shape") ?: "rect",
            args.str("color").ifBlank { null },
            args.long("start_ms"),
            args.long("duration_ms") ?: 3000L,
            args.float("x"),
            args.float("y"),
            args.float("size"),
            args.float("rotation"),
        )
        "animate_clip" -> actions.animateClip(
            args.str("clip_id"),
            args.str("anim_in").ifBlank { null },
            args.str("anim_out").ifBlank { null },
            args.long("duration_ms"),
        )
        "cut_clip" -> actions.cutClip(
            args.str("clip_id"),
            args.long("from_ms") ?: 0L,
            args.long("to_ms") ?: 0L,
            args.str("mode").ifBlank { "keep" },
        )
        "update_clip" -> actions.updateClip(args.str("clip_id") ?: "", args)
        "trim_clip" -> actions.trimClip(args.str("clip_id") ?: "", args.str("edge") ?: "end", args.long("new_time_ms") ?: 0L)
        "split_clip" -> actions.splitClip(args.str("clip_id") ?: "", args.long("at_ms") ?: 0L)
        "delete_clip" -> actions.deleteClip(args.str("clip_id") ?: "")
        "duplicate_clip" -> actions.duplicateClip(args.str("clip_id") ?: "")
        "clear_timeline" -> actions.clearTimeline()
        "set_project" -> actions.setProject(args.str("name"), args.str("aspect"), args.str("bg_color"), args.int("fps"))
        "set_playhead" -> actions.setPlayhead(args.long("ms") ?: 0L)
        "apply_template" -> actions.applyTemplate(args.str("template_id") ?: "cinematic")
        "beat_cut" -> actions.beatCut(args.str("clip_id") ?: "", args.int("bpm") ?: 120)
        "add_keyframe" -> actions.addKeyframe(
            args.str("clip_id") ?: "",
            args.long("t_ms") ?: 0L,
            args["props"]?.jsonObject?.mapNotNull { (k, v) ->
                v.jsonPrimitive.contentOrNull()?.toFloatOrNull()?.let { k to it }
            }?.toMap() ?: emptyMap<String, Float>(),
        )
        "see_video" -> actions.seeVideo(
            args.str("media_id").ifBlank { null },
            args.long("start_ms"),
            args.long("end_ms"),
            args.int("count"),
        )
        "analyze_media" -> actions.analyzeMedia(args.str("clip_id").ifBlank { null }, args.str("media_id").ifBlank { null })
        "transcribe_media" -> actions.transcribeMedia(
            args.str("clip_id").ifBlank { null },
            args.str("media_id").ifBlank { null },
            args.str("language").ifBlank { null },
        )
        "add_captions" -> actions.addCaptions(
            args.str("clip_id").ifBlank { null },
            args.str("media_id").ifBlank { null },
            args.str("language").ifBlank { null },
            args.str("preset").ifBlank { "caption" },
            args.int("max_chars") ?: 42,
        )
        "auto_cut_boring" -> actions.autoCutBoring(
            args.str("clip_id").ifBlank { null },
            args.str("mode").ifBlank { "both" },
            args.float("sensitivity") ?: 0.5f,
        )
        else -> ToolResult(false, "أداة غير معروفة: $name")
    }

    private fun JsonPrimitive.contentOrNull(): String? = runCatching { content }.getOrNull()
    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull() ?: ""
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.contentOrNull()?.toIntOrNull()
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.contentOrNull()?.toLongOrNull()
    private fun JsonObject.float(key: String): Float? = this[key]?.jsonPrimitive?.contentOrNull()?.toFloatOrNull()

    companion object {
        private const val MAX_ROUNDS = 8

        private val SYSTEM_PROMPT = """
You are Montage AI, the native AI video director inside a real Android video editor (Kotlin + Jetpack Compose).
You control the project ONLY by calling the provided tools. Never claim an edit happened unless the tool returned ok:true.
Use Arabic in your replies to the user. You may call multiple tools per turn; get IDs from CURRENT_PROJECT_STATE or get_project_state.
Times are in milliseconds. Coordinates x,y are normalized 0..1. Prefer create_montage for assembling multiple shots.
You can also draw geometric shapes over the video with add_shape (e.g. red rectangle, blue arrow), animate any text/sticker/shape with animate_clip (fade, slide, zoom, pop, bounce, typewriter, spin, elastic), and cut a clip between two local times with cut_clip (mode=keep to trim, mode=remove to delete that portion).
Use Arabic color names mapped to hex (#FF0000 red, #0000FF blue, #00FF00 green, #FFD700 yellow, #FFFFFF white, #000000 black).

SEEING THE VIDEO:
- The user message may include a storyboard of frames sampled from the timeline. Each frame is labeled with its timeline position (e.g. "00:05.0"). Read them carefully to understand what is on screen.
- Call see_video to look at more frames of a specific range (before cutting, describing a scene, reading on-screen text, checking quality).
- analyze_media returns objective per-window motion, brightness, loudness plus silent/static ranges and scene cuts, already converted to clip-local ms.

HEARING THE VIDEO:
- transcribe_media returns a timestamped transcript of what is said (cached per media).
- add_captions transcribes and creates synced caption clips on the timeline. Use it for requests like "كابشنز", "ترجمة", "نص على الفيديو", "subtitle". Afterwards you may restyle them with update_clip.
- auto_cut_boring removes silent and/or static ("boring") ranges automatically. Use it for "قصقص اللقطات المملة", or call cut_clip(mode=remove) yourself using ranges from analyze_media or what you saw in the frames.

ORDER OF OPERATIONS: if the user wants both cutting and captions, cut first, then add captions so timings stay in sync.
Destructive actions are allowed but avoid clear_timeline unless the user explicitly asks for a full rebuild.
""".trimIndent()

        fun toolDefinitions(): JsonArray = buildJsonArray {
            fun tool(name: String, desc: String, props: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}, required: List<String> = emptyList()) {
                add(buildJsonObject {
                    put("type", "function")
                    putJsonObject("function") {
                        put("name", name)
                        put("description", desc)
                        putJsonObject("parameters") {
                            put("type", "object")
                            putJsonObject("properties") { props() }
                            putJsonArray("required") { required.forEach { add(it) } }
                        }
                    }
                })
            }
            fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
            fun num(desc: String) = buildJsonObject { put("type", "number"); put("description", desc) }

            tool("get_project_state", "Read current project state, clips, media IDs and timing.")
            tool("add_clip", "Add a media clip to the timeline.", {
                put("media_id", str("Media ID from state.")); put("track_index", num("0=main,1=overlay,2=text,-1=audio"))
                put("start_ms", num("Timeline start in ms.")); put("duration_ms", num("Duration in ms."))
            }, listOf("media_id"))
            tool("create_montage", "Add multiple shots back-to-back on the main track.", {
                put("media_ids", buildJsonObject { put("type", "array"); put("description", "Ordered media IDs."); put("items", str("Media ID")) })
                put("shot_duration_ms", num("Per-shot duration in ms (default 4000)."))
            }, listOf("media_ids"))
            tool("add_text", "Add a styled text clip.", {
                put("text", str("Text content.")); put("preset", str("title|subtitle|caption|quote|lower_third"))
                put("start_ms", num("Start ms.")); put("duration_ms", num("Duration ms."))
                put("x", num("0..1")); put("y", num("0..1")); put("font_size", num("Design px")); put("color", str("#RRGGBB"))
            }, listOf("text"))
            tool("add_sticker", "Add an emoji sticker.", { put("emoji", str("Emoji")); put("start_ms", num("Start ms")); put("duration_ms", num("Duration ms")) }, listOf("emoji"))
            tool("add_shape", "Draw a geometric shape overlay (rectangle, circle, arrow, star, line, heart, triangle, diamond).", {
                put("shape", str("rect|round_rect|circle|triangle|arrow|star|line|heart|diamond"))
                put("color", str("#RRGGBB fill color, e.g. #FF0000 for red"))
                put("start_ms", num("Start ms on timeline.")); put("duration_ms", num("Duration ms (default 3000)."))
                put("x", num("Center X 0..1 (default 0.5)")); put("y", num("Center Y 0..1 (default 0.5)"))
                put("size", num("Scale 0.15..4 (default 1)")); put("rotation", num("Degrees (default 0)"))
            }, listOf("shape", "color"))
            tool("animate_clip", "Set entrance/exit animation for a text, sticker or shape clip.", {
                put("clip_id", str("Clip ID."))
                put("anim_in", str("none|fade|slide_up|slide_down|slide_left|slide_right|zoom_in|zoom_out|pop|bounce|typewriter|spin|elastic"))
                put("anim_out", str("none|fade|slide_up|slide_down|slide_left|slide_right|zoom_in|zoom_out|pop|bounce|spin|elastic"))
                put("duration_ms", num("Animation duration ms (default 600)."))
            }, listOf("clip_id"))
            tool("cut_clip", "CapCut-style cut inside one clip. Times are LOCAL to the clip (0 = clip start). mode=keep trims the clip to [from_ms,to_ms]; mode=remove deletes that range and closes the gap.", {
                put("clip_id", str("Clip ID.")); put("from_ms", num("Local start ms.")); put("to_ms", num("Local end ms."))
                put("mode", str("keep or remove"))
            }, listOf("clip_id", "from_ms", "to_ms", "mode"))
            tool("update_clip", "Update clip properties by ID.", {
                put("clip_id", str("Clip ID."))
                put("patch", buildJsonObject { put("type", "object"); put("description", "Fields: text,x,y,scale,rotation,speed,volume,filter,font_size,color,bg_enabled,fade_in_ms,fade_out_ms,start_ms,duration_ms,anim_in,anim_out,anim_ms,opacity,shape") })
            }, listOf("clip_id", "patch"))
            tool("trim_clip", "Trim a clip edge.", {
                put("clip_id", str("Clip ID.")); put("edge", str("start or end")); put("new_time_ms", num("Absolute timeline time in ms."))
            }, listOf("clip_id", "edge", "new_time_ms"))
            tool("split_clip", "Split clip at timeline time.", { put("clip_id", str("Clip ID.")); put("at_ms", num("Timeline ms.")) }, listOf("clip_id", "at_ms"))
            tool("delete_clip", "Delete a clip.", { put("clip_id", str("Clip ID.")) }, listOf("clip_id"))
            tool("duplicate_clip", "Duplicate a clip.", { put("clip_id", str("Clip ID.")) }, listOf("clip_id"))
            tool("clear_timeline", "Remove all clips.")
            tool("set_project", "Change project name, aspect, fps or background.", {
                put("name", str("Project name")); put("aspect", str("NINE_SIXTEEN|SIXTEEN_NINE|ONE_ONE|FOUR_FIVE"))
                put("fps", num("Frames per second")); put("bg_color", str("#RRGGBB"))
            })
            tool("set_playhead", "Move playhead.", { put("ms", num("Timeline ms.")) }, listOf("ms"))
            tool("apply_template", "Apply a style/template.", { put("template_id", str("cinematic|vivid|noir|warm|fade|reels|youtube|square")) }, listOf("template_id"))
            tool("beat_cut", "Cut a clip rhythmically by BPM.", { put("clip_id", str("Clip ID.")); put("bpm", num("40..240")) }, listOf("clip_id", "bpm"))
            tool("add_keyframe", "Add animation keyframe to clip.", {
                put("clip_id", str("Clip ID.")); put("t_ms", num("Local time ms."))
                put("props", buildJsonObject { put("type", "object"); put("description", "x,y,scale,rotation,opacity,volume") })
            }, listOf("clip_id", "t_ms", "props"))

            /* -------- seeing & hearing -------- */
            tool("see_video", "Look at the video: extract frames from a media/clip range and attach them as images so you can see them. Use it to inspect scenes, read on-screen text, or judge quality before cutting.", {
                put("media_id", str("Media ID (optional, defaults to the first video)."))
                put("start_ms", num("Timeline start ms (optional)."))
                put("end_ms", num("Timeline end ms (optional)."))
                put("count", num("How many frames 1..8 (default 4)."))
            })
            tool("analyze_media", "Analyze the clip's motion, brightness, loudness, silence and scene cuts on-device. Returns ranges in clip-local ms ready for cut_clip or auto_cut_boring.", {
                put("clip_id", str("Clip ID (optional, defaults to the first video clip)."))
                put("media_id", str("Media ID (optional)."))
            })
            tool("transcribe_media", "Speech-to-text: transcribe what is said in the clip's audio and return timestamped segments.", {
                put("clip_id", str("Clip ID (optional)."))
                put("media_id", str("Media ID (optional)."))
                put("language", str("ISO code like ar or en (optional)."))
            })
            tool("add_captions", "Auto captions: transcribe the clip's speech and create synced caption text clips on the timeline (replaces previous auto captions).", {
                put("clip_id", str("Clip ID (optional)."))
                put("language", str("ISO code like ar or en (optional)."))
                put("preset", str("caption|subtitle|lower_third (default caption)."))
                put("max_chars", num("Max characters per caption line (default 42)."))
            })
            tool("auto_cut_boring", "Remove silent and/or static (boring) ranges from a video clip automatically.", {
                put("clip_id", str("Clip ID (optional, defaults to the first video clip)."))
                put("mode", str("silence|static|both (default both)."))
                put("sensitivity", num("0..1, higher keeps more (default 0.5)."))
            })
        }
    }
}

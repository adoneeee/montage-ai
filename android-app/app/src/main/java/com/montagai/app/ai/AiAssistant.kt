package com.montagai.app.ai

import com.montagai.app.data.AiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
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
import java.util.concurrent.TimeUnit

data class ToolResult(val ok: Boolean, val message: String, val data: JsonElement? = null) {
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
}

class AiAssistant(private val actions: EditorActions) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(settings: AiSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildJsonObject {
                put("model", settings.model)
                put("max_tokens", 8)
                putJsonArray("messages") {
                    add(buildJsonObject { put("role", "user"); put("content", "ping") })
                }
            }.toString()
            val response = execute(settings, body)
            val content = response.jsonObject["choices"]?.jsonArray
                ?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            content ?: "ok"
        }
    }

    suspend fun chat(
        settings: AiSettings,
        history: List<Pair<String, String>>,
        userMessage: String,
        onProgress: (String) -> Unit,
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val messages = mutableListOf<JsonObject>()
            messages += buildJsonObject {
                put("role", "system")
                put("content", SYSTEM_PROMPT + "\n\nCURRENT_PROJECT_STATE:\n" + actions.currentStateJson())
            }
            for (h in history.takeLast(12)) {
                messages += buildJsonObject { put("role", h.first); put("content", h.second) }
            }
            messages += buildJsonObject { put("role", "user"); put("content", userMessage) }

            val toolSummary = StringBuilder()
            var finalText = ""
            repeat(5) { round ->
                val body = buildJsonObject {
                    put("model", settings.model)
                    put("temperature", settings.temperature)
                    putJsonArray("messages") { messages.forEach { add(it) } }
                    put("tools", toolDefinitions())
                    put("tool_choice", "auto")
                }.toString()
                val resp = execute(settings, body)
                val choices = resp.jsonObject["choices"]?.jsonArray ?: emptyList<JsonElement>()
                val message = choices.firstOrNull()?.jsonObject?.get("message")?.jsonObject ?: return@repeat
                val calls = message["tool_calls"]?.jsonArray ?: emptyList<JsonElement>()
                if (calls.isEmpty()) {
                    finalText = message["content"]?.jsonPrimitive?.content ?: "تم ✓"
                    return@repeat
                }
                messages += message
                for (call in calls) {
                    val callId = call.jsonObject["id"]?.jsonPrimitive?.content ?: "call"
                    val fn = call.jsonObject["function"]?.jsonObject ?: continue
                    val name = fn["name"]?.jsonPrimitive?.content ?: continue
                    val argsRaw = fn["arguments"]?.jsonPrimitive?.content ?: "{}"
                    val args = runCatching { json.parseToJsonElement(argsRaw).jsonObject }.getOrDefault(JsonObject(emptyMap()))
                    onProgress("تنفيذ: $name")
                    val result = runCatching { executeTool(name, args) }
                        .getOrElse { ToolResult(false, it.message ?: "خطأ في الأداة") }
                    toolSummary.append(if (result.ok) "✓ $name; " else "✗ $name: ${result.message}; ")
                    messages += buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", callId)
                        put("content", result.toJson())
                    }
                }
                // Refresh state snapshot before the next tool round
                if (round < 4) {
                    messages[0] = buildJsonObject {
                        put("role", "system")
                        put("content", SYSTEM_PROMPT + "\n\nCURRENT_PROJECT_STATE:\n" + actions.currentStateJson())
                    }
                }
            }
            if (finalText.isBlank()) finalText = "تم تنفيذ الطلب. $toolSummary"
            finalText.trim() to toolSummary.toString().trim()
        }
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
                throw IllegalStateException("HTTP ${response.code}: ${text.take(300)}")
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
        else -> ToolResult(false, "أداة غير معروفة: $name")
    }

    private fun JsonPrimitive.contentOrNull(): String? = runCatching { content }.getOrNull()
    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull() ?: ""
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.contentOrNull()?.toIntOrNull()
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.contentOrNull()?.toLongOrNull()
    private fun JsonObject.float(key: String): Float? = this[key]?.jsonPrimitive?.contentOrNull()?.toFloatOrNull()

    companion object {
        private val SYSTEM_PROMPT = """
You are Montage AI, the native AI video director inside a real Android video editor.
You control the project ONLY by calling the provided tools. Never claim an edit happened unless the tool returned ok:true.
Use Arabic in your replies to the user. You may call multiple tools per turn; get IDs from CURRENT_PROJECT_STATE or get_project_state.
Times are in milliseconds. Coordinates x,y are normalized 0..1. Prefer create_montage for assembling multiple shots.
You can also draw geometric shapes over the video with add_shape (e.g. red rectangle, blue arrow), animate any text/sticker/shape with animate_clip (fade, slide, zoom, pop, bounce, typewriter, spin, elastic), and cut a clip between two local times with cut_clip (mode=keep to trim, mode=remove to delete that portion).
Use Arabic color names mapped to hex (#FF0000 red, #0000FF blue, #00FF00 green, #FFD700 yellow, #FFFFFF white, #000000 black).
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
            fun bool(desc: String) = buildJsonObject { put("type", "boolean"); put("description", desc) }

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
        }
    }
}

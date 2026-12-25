package com.montagai.app.ai

import android.util.Base64
import android.util.Log
import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
data class TranscriptSegment(val startMs: Long, val endMs: Long, val text: String)

@Serializable
data class Transcript(
    val mediaId: String = "",
    val language: String = "",
    val text: String = "",
    val segments: List<TranscriptSegment> = emptyList(),
)

/**
 * Speech-to-text for the AI assistant ("hearing" the video).
 *
 * Strategy:
 *  1. OpenAI-compatible `POST /audio/transcriptions` (OpenAI whisper-1, Groq whisper-large-v3-turbo, …)
 *     with a 16 kHz mono WAV produced on-device by [MediaInspector.writeWav].
 *  2. When the provider has no transcription endpoint (Gemini, OpenRouter, Ollama, custom), fall back
 *     to a chat completion carrying the audio as an `input_audio` content part and asking for JSON.
 */
class MediaTranscriber(
    private val client: OkHttpClient,
    private val json: Json,
    private val workDir: File,
) {
    private val jsonMedia = "application/json".toMediaType()

    fun transcribe(
        settings: AiSettings,
        source: File,
        durationMs: Long,
        language: String?,
        onProgress: (String) -> Unit,
    ): Transcript {
        onProgress("جارٍ تفريغ الصوت...")
        workDir.mkdirs()
        val wav = File(workDir, "asr_${System.nanoTime()}.wav")
        val decoded = try {
            MediaInspector.writeWav(source, wav, maxDurationMs = MAX_WAV_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "wav decode failed: ${t.message}")
            0L
        }
        if (decoded <= 0L || wav.length() < 1000L) {
            wav.delete()
            throw IllegalStateException("لا يوجد صوت في هذا الملف لتفريغه")
        }
        try {
            val model = settings.transcribeModel.trim().ifBlank { defaultModel(settings.provider) }
            val errors = mutableListOf<String>()
            if (model.isNotBlank() && settings.provider != AiProvider.GEMINI) {
                val attempt = runCatching { transcribeViaEndpoint(settings, wav, model, language, decoded) }
                attempt.getOrNull()?.let { return it }
                attempt.exceptionOrNull()?.message?.let { errors += "endpoint: $it" }
                Log.w(TAG, "endpoint transcription failed: ${errors.lastOrNull()}")
            }
            if (isGemini(settings)) {
                onProgress("جارٍ تفريغ الصوت عبر Gemini...")
                val attempt = runCatching { transcribeViaGemini(settings, wav, decoded, language) }
                attempt.getOrNull()?.let { return it }
                attempt.exceptionOrNull()?.message?.let { errors += "gemini: $it" }
                Log.w(TAG, "gemini transcription failed: ${errors.lastOrNull()}")
            }
            onProgress("جارٍ تفريغ الصوت عبر النموذج...")
            val fallback = runCatching { transcribeViaChat(settings, wav, decoded, language) }
            return fallback.getOrElse { e ->
                errors += "chat: ${e.message ?: "خطأ"}"
                throw IllegalStateException("تعذّر تفريغ الصوت — ${errors.joinToString(" · ")}")
            }
        } finally {
            runCatching { wav.delete() }
        }
    }

    private fun transcribeViaEndpoint(
        settings: AiSettings,
        wav: File,
        model: String,
        language: String?,
        durationMs: Long,
    ): Transcript {
        val url = endpointUrl(settings.baseUrl, "/audio/transcriptions")
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "audio.wav", wav.asRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "verbose_json")
            .apply {
                if (!language.isNullOrBlank()) addFormDataPart("language", language.trim().lowercase())
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey.trim()}")
            .post(multipart)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: ${text.take(180)}")
            val root = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalStateException("رد غير مفهوم من التفريغ")
            val segments = parseSegments(root["segments"], durationMs)
            val full = root["text"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val finalSegments = segments.ifEmpty {
                if (full.isBlank()) emptyList() else listOf(TranscriptSegment(0L, durationMs.coerceAtLeast(1000L), full))
            }
            if (finalSegments.isEmpty()) throw IllegalStateException("لم يُعثر على كلام")
            return Transcript(
                language = root["language"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                text = full.ifBlank { finalSegments.joinToString(" ") { it.text } },
                segments = finalSegments,
            )
        }
    }

    private fun transcribeViaChat(settings: AiSettings, wav: File, durationMs: Long, language: String?): Transcript {
        if (wav.length() > MAX_INLINE_WAV) {
            throw IllegalStateException(
                "المقطع الصوتي طويل على الإرسال المباشر (${wav.length() / 1_048_576}MB). " +
                    "استخدم مزوّداً يدعم /audio/transcriptions مثل OpenAI أو Groq، أو حدّد نموذج تفريغ في الإعدادات.",
            )
        }
        val b64 = Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)
        val prompt = buildString {
            append("فرّغ الكلام الموجود في هذا المقطع الصوتي حرفياً دون تلخيص أو تعليق. ")
            if (!language.isNullOrBlank()) append("اللغة: ${language.trim()}. ")
            append("أعد النتيجة بصيغة JSON فقط بالشكل: ")
            append("{\"segments\":[{\"start\":0.0,\"end\":1.5,\"text\":\"...\"}]} ")
            append("حيث start و end بالثواني من بداية المقطع.")
        }
        val body = buildJsonObject {
            put("model", settings.model)
            put("temperature", 0.0)
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", prompt) })
                        add(buildJsonObject {
                            put("type", "input_audio")
                            putJsonObject("input_audio") {
                                put("data", b64)
                                put("format", "wav")
                            }
                        })
                    }
                })
            }
        }.toString()
        val request = Request.Builder()
            .url(chatUrl(settings.baseUrl))
            .header("Content-Type", "application/json")
            .apply { if (settings.apiKey.isNotBlank()) header("Authorization", "Bearer ${settings.apiKey.trim()}") }
            .apply {
                if (settings.provider == AiProvider.OPENROUTER) {
                    header("HTTP-Referer", "https://montagai.app")
                    header("X-Title", "Montage AI")
                }
            }
            .post(body.toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: ${text.take(180)}")
            val root = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalStateException("رد غير مفهوم")
            val content = root["choices"] as? JsonArray
            val message = (content?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
            val raw = message?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            return parseChatTranscript(raw, durationMs)
        }
    }

    private fun isGemini(settings: AiSettings): Boolean =
        settings.provider == AiProvider.GEMINI || settings.baseUrl.contains("generativelanguage.googleapis.com")

    /** Gemini native REST: inline audio understanding, forced JSON output. */
    private fun transcribeViaGemini(settings: AiSettings, wav: File, durationMs: Long, language: String?): Transcript {
        if (wav.length() > MAX_INLINE_WAV) {
            throw IllegalStateException(
                "المقطع الصوتي أطول من حد الإرسال المباشر (${wav.length() / 1_048_576}MB) — استخدم OpenAI أو Groq للتفريغ الطويل",
            )
        }
        val base = settings.baseUrl.trim().trimEnd('/').removeSuffix("/openai").trimEnd('/')
        val root = if (base.endsWith("/v1beta") || base.endsWith("/v1")) base else "$base/v1beta"
        val model = settings.transcribeModel.trim().ifBlank { settings.model }
        val url = "$root/models/$model:generateContent"
        val b64 = Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)
        val prompt = buildString {
            append("فرّغ الكلام الموجود في هذا المقطع الصوتي حرفياً دون تلخيص أو تعليق. ")
            if (!language.isNullOrBlank()) append("اللغة: ${language.trim()}. ")
            append("أعد النتيجة بصيغة JSON فقط بالشكل: ")
            append("{\"segments\":[{\"start\":0.0,\"end\":1.5,\"text\":\"...\"}]} ")
            append("حيث start و end بالثواني من بداية المقطع.")
        }
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", prompt) })
                        add(buildJsonObject {
                            putJsonObject("inline_data") {
                                put("mime_type", "audio/wav")
                                put("data", b64)
                            }
                        })
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.0)
                put("responseMimeType", "application/json")
            }
        }.toString()
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", settings.apiKey.trim())
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}: ${text.take(180)}")
            val rootObj = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalStateException("رد غير مفهوم")
            val parts = ((rootObj["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.get("content")?.let { it as? JsonObject }
                ?.get("parts") as? JsonArray
            val raw = parts?.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }?.joinToString("").orEmpty()
            return parseChatTranscript(raw, durationMs)
        }
    }

    private fun parseChatTranscript(raw: String, durationMs: Long): Transcript {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching {
                val obj = json.parseToJsonElement(raw.substring(start, end + 1)) as? JsonObject
                val segments = parseSegments(obj?.get("segments"), durationMs)
                if (segments.isNotEmpty()) {
                    return Transcript(
                        text = segments.joinToString(" ") { it.text },
                        segments = segments,
                    )
                }
            }
        }
        val clean = raw.replace("```", "").trim()
        if (clean.isBlank()) throw IllegalStateException("لم يُعثر على كلام")
        return Transcript(text = clean, segments = listOf(TranscriptSegment(0L, durationMs.coerceAtLeast(1000L), clean)))
    }

    private fun parseSegments(el: JsonElement?, durationMs: Long): List<TranscriptSegment> {
        val arr = el as? JsonArray ?: return emptyList()
        val limit = durationMs.coerceAtLeast(1000L)
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val start = o["start"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
            val end = o["end"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: (start + 1.0)
            val txt = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (txt.isEmpty()) return@mapNotNull null
            TranscriptSegment(
                startMs = (start * 1000.0).toLong().coerceAtLeast(0L),
                endMs = (end * 1000.0).toLong().coerceIn(100L, limit),
                text = txt,
            )
        }.sortedBy { it.startMs }
    }

    private fun endpointUrl(baseUrl: String, path: String): String {
        var url = baseUrl.trim().trimEnd('/')
        if (url.endsWith("/chat/completions")) url = url.removeSuffix("/chat/completions")
        return if (url.endsWith("/v1") || url.endsWith("/openai")) "$url$path" else "$url/v1$path"
    }

    private fun chatUrl(baseUrl: String): String {
        var url = baseUrl.trim().trimEnd('/')
        if (url.endsWith("/chat/completions")) return url
        return if (url.endsWith("/v1") || url.endsWith("/openai")) "$url/chat/completions" else "$url/v1/chat/completions"
    }

    companion object {
        private const val TAG = "MediaTranscriber"
        private const val MAX_WAV_MS = 12 * 60_000L
        private const val MAX_INLINE_WAV = 9_000_000L

        fun defaultModel(provider: AiProvider): String = when (provider) {
            AiProvider.OPENAI -> "whisper-1"
            AiProvider.GROQ -> "whisper-large-v3-turbo"
            else -> ""
        }

        fun defaultModelLabel(provider: AiProvider): String = defaultModel(provider).ifBlank { "تلقائي" }

        fun buildClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}

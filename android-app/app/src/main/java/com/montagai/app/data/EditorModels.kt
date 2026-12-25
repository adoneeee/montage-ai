package com.montagai.app.data

import kotlinx.serialization.Serializable

/** Tracks are ordered back-to-front; index 0 is the lowest layer. */
enum class ClipType(val serialized: String) {
    VIDEO("video"),
    IMAGE("image"),
    AUDIO("audio"),
    TEXT("text"),
    STICKER("sticker"),
    SHAPE("shape"),
    DRAW("draw");

    companion object {
        fun from(value: String): ClipType = entries.firstOrNull { it.serialized == value } ?: VIDEO
    }
}

/** Geometric shapes that can be drawn over the video by the editor or the AI assistant. */
enum class ShapeKind(val label: String, val key: String, val glyph: String) {
    RECT("مستطيل", "rect", "▬"),
    ROUND_RECT("مستطيل بحواف", "round_rect", "▢"),
    CIRCLE("دائرة", "circle", "●"),
    TRIANGLE("مثلث", "triangle", "▲"),
    ARROW("سهم", "arrow", "➜"),
    STAR("نجمة", "star", "★"),
    LINE("خط", "line", "─"),
    HEART("قلب", "heart", "♥"),
    DIAMOND("معيّن", "diamond", "◆");

    companion object {
        fun from(value: String): ShapeKind =
            entries.firstOrNull { it.key == value.lowercase() || it.name.equals(value, true) } ?: RECT
    }
}

/** Entrance / exit animations for text, stickers and shapes (CapCut-style presets). */
enum class TextAnimation(val label: String, val key: String) {
    NONE("بدون", "none"),
    FADE("تلاشي", "fade"),
    SLIDE_UP("من الأسفل", "slide_up"),
    SLIDE_DOWN("من الأعلى", "slide_down"),
    SLIDE_LEFT("من اليسار", "slide_left"),
    SLIDE_RIGHT("من اليمين", "slide_right"),
    ZOOM_IN("تكبير", "zoom_in"),
    ZOOM_OUT("تصغير", "zoom_out"),
    POP("نبضة", "pop"),
    BOUNCE("قفزة", "bounce"),
    TYPEWRITER("آلة كاتبة", "typewriter"),
    SPIN("دوران", "spin"),
    ELASTIC("مرن", "elastic");

    companion object {
        fun from(value: String): TextAnimation =
            entries.firstOrNull { it.key == value.lowercase() || it.name.equals(value, true) } ?: NONE

        /** Typewriter only makes sense while appearing. */
        val entranceOptions: List<TextAnimation> get() = entries
        val exitOptions: List<TextAnimation> get() = entries.filter { it != TYPEWRITER }
    }
}

/**
 * Output aspect ratios. [ORIGINAL] keeps the first video/image's own aspect ratio; its width/height
 * here are only a fallback when the project has no visual media yet.
 */
enum class AspectRatio(val label: String, val width: Int, val height: Int) {
    ORIGINAL("أصلي", 1080, 1920),
    NINE_SIXTEEN("9:16", 1080, 1920),
    SIXTEEN_NINE("16:9", 1920, 1080),
    ONE_ONE("1:1", 1080, 1080),
    FOUR_THREE("4:3", 1440, 1080),
    THREE_FOUR("3:4", 1080, 1440),
    IPHONE_58("5.8\"", 1080, 2340),
    FOUR_FIVE("4:5", 1080, 1350);

    companion object {
        /** Ratios shown in the picker (CapCut-style order). */
        val pickerOrder: List<AspectRatio> = listOf(ORIGINAL, NINE_SIXTEEN, SIXTEEN_NINE, ONE_ONE, FOUR_THREE, THREE_FOUR, IPHONE_58, FOUR_FIVE)

        fun from(value: String): AspectRatio = entries.firstOrNull { it.name == value } ?: NINE_SIXTEEN
    }
}

enum class FilterPreset(
    val label: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
) {
    NONE("أصلي", 0f, 1f, 1f, 0f),
    CINEMATIC("سينمائي", -0.06f, 1.18f, 0.85f, 0.10f),
    VIVID("حيوي", 0.05f, 1.15f, 1.35f, 0f),
    NOIR("أبيض وأسود", -0.04f, 1.30f, 0f, 0f),
    WARM("دافئ", 0.04f, 1.05f, 1.10f, 0.22f),
    COOL("بارد", 0.02f, 1.06f, 1.05f, -0.22f),
    FADE("باهت", 0.12f, 0.88f, 0.72f, 0.05f),
    VINTAGE("قديم", 0.03f, 1.08f, 0.78f, 0.18f);

    companion object {
        fun from(value: String): FilterPreset = entries.firstOrNull { it.name == value } ?: NONE
    }
}

enum class TextPreset(val label: String, val fontSize: Int, val bold: Boolean, val y: Float) {
    TITLE("عنوان", 96, true, 0.42f),
    SUBTITLE("عنوان فرعي", 54, false, 0.52f),
    CAPTION("ترجمة", 44, true, 0.84f),
    QUOTE("اقتباس", 60, false, 0.50f),
    LOWER_THIRD("شريط سفلي", 40, true, 0.78f),
}

data class MediaAsset(
    val id: String = "",
    val projectId: String = "",
    val name: String = "",
    val filePath: String = "",
    val type: ClipType = ClipType.VIDEO,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val hasAudio: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class Keyframe(
    val id: String = "",
    val tMs: Long = 0L,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val volume: Float = 1f,
)

data class TimelineClip(
    val id: String = "",
    val projectId: String = "",
    val type: ClipType = ClipType.VIDEO,
    val mediaId: String = "",
    val trackIndex: Int = 1,
    val startMs: Long = 0L,
    val durationMs: Long = 4000L,
    val sourceStartMs: Long = 0L,
    val text: String = "",
    val fontFamily: String = "cairo",
    val fontSize: Int = 64,
    val bold: Boolean = true,
    val textColor: Long = 0xFFFFFFFFL,
    val bgColor: Long = 0x99000000L,
    val bgEnabled: Boolean = false,
    val strokeColor: Long = 0xFF000000L,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val rotation: Float = 0f,
    val scale: Float = 1f,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val filter: FilterPreset = FilterPreset.NONE,
    val animIn: String = "none",
    val animOut: String = "none",
    val animMs: Long = 600L,
    val shape: String = "",
    val drawJson: String = "[]",
    val opacity: Float = 1f,
    val transitionMs: Long = 0L,
    val keyframesJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
)

data class EditorProject(
    val id: String = "",
    val name: String = "مشروع جديد",
    val aspect: AspectRatio = AspectRatio.NINE_SIXTEEN,
    val fps: Int = 30,
    val bgColor: Long = 0xFF050507L,
    val playheadMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val clips: List<TimelineClip> = emptyList(),
    val media: List<MediaAsset> = emptyList(),
)

enum class AiProvider(val label: String, val defaultBaseUrl: String, val defaultModel: String) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    GROQ("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    OLLAMA("Ollama (محلي)", "http://10.0.2.2:11434/v1", "llama3.2"),
    CUSTOM("مخصص", "https://api.openai.com/v1", "gpt-4o-mini");

    companion object {
        fun from(value: String): AiProvider = entries.firstOrNull { it.name == value } ?: OPENAI
    }
}

data class AiSettings(
    val provider: AiProvider = AiProvider.OPENAI,
    val apiKey: String = "",
    val baseUrl: String = AiProvider.OPENAI.defaultBaseUrl,
    val model: String = AiProvider.OPENAI.defaultModel,
    val temperature: Double = 0.3,
    /** Optional override for the speech-to-text model (empty = provider default, e.g. whisper-1). */
    val transcribeModel: String = "",
    /** Attach a storyboard of the timeline to every request so the model can actually see the video. */
    val visionAuto: Boolean = true,
)

data class ChatMessage(
    val id: String = "",
    val projectId: String = "",
    val role: String = "user",
    val content: String = "",
    val toolSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** One freehand stroke of a drawing overlay. Points are normalized x,y pairs (0..1 of canvas). */
@Serializable
data class DrawStroke(
    val points: List<Float> = emptyList(),
    val color: Long = 0xFFFF3B30L,
    val width: Float = 0.018f,
    val alpha: Float = 1f,
    val style: String = "solid",
    val erase: Boolean = false,
)

data class ExportSettings(
    val resolution: Int = 720,
    val fps: Int = 30,
    val bitrateMbps: Int = 6,
    val includeAudio: Boolean = true,
    val fileName: String = "MontageAI",
)

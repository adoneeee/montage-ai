package com.montagai.app.ai

import com.montagai.app.data.AiProvider
import com.montagai.app.data.AiSettings
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections

/**
 * Reproduces NVIDIA's hosted-API outage: every request that carries an image returns
 * 503 "content safety screening is temporarily unavailable" while text-only requests succeed.
 * The assistant must transparently retry without images and stop attaching frames afterwards.
 */
class AiAssistantFallbackTest {

    private val screeningBody = """{"error":{"message":"content safety screening is temporarily unavailable"}}"""

    private class Recorder {
        val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())
    }

    private fun startServer(recorder: Recorder, alwaysScreening: Boolean = false): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { ex ->
            val body = ex.requestBody.readBytes().decodeToString()
            recorder.bodies += body
            val (code, resp) = if (alwaysScreening || body.contains("image_url")) {
                503 to """{"error":{"message":"content safety screening is temporarily unavailable"}}"""
            } else {
                200 to """{"choices":[{"message":{"role":"assistant","content":"تم ✓"}}]}"""
            }
            val bytes = resp.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        return server
    }

    private fun settings(port: Int) = AiSettings(
        provider = AiProvider.CUSTOM,
        apiKey = "test-key",
        baseUrl = "http://127.0.0.1:$port/v1",
        model = "nvidia/nemotron-3.5-super-vl-120b-a12b",
        visionAuto = true,
    )

    private val frame = FrameImage("00:00.0 · clip=c1 · media=m1", "AAAA")

    @Test
    fun `image 503 falls back to text-only and succeeds`() = runBlocking {
        val rec = Recorder()
        val server = startServer(rec)
        try {
            val ai = AiAssistant(FakeActions())
            val s = settings(server.address.port)
            assertTrue(ai.shouldAttachImages(s))

            val result = ai.chat(s, emptyList(), "سويلي كابشنز", listOf(frame)) { }

            assertTrue("chat should succeed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("تم ✓", result.getOrThrow().first)
            assertTrue(result.getOrThrow().second.contains("فحص الصور"))
            // First attempt carried the image and got 503; the retry was text-only.
            assertEquals(2, rec.bodies.size)
            assertTrue(rec.bodies[0].contains("image_url"))
            assertFalse(rec.bodies[1].contains("image_url"))
            assertFalse(rec.bodies[1].contains("data:image/jpeg"))

            // Vision stays suspended for this provider+model: next turn sends no image at all.
            assertFalse(ai.shouldAttachImages(s))
            val second = ai.chat(s, emptyList(), "كم طول الفيديو؟", listOf(frame)) { }
            assertTrue(second.isSuccess)
            assertEquals(3, rec.bodies.size)
            assertFalse(rec.bodies[2].contains("image_url"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `text-only 503 gives a clear arabic message, not raw json`() = runBlocking {
        val rec = Recorder()
        val server = startServer(rec, alwaysScreening = true)
        try {
            val ai = AiAssistant(FakeActions())
            val s = settings(server.address.port)

            val result = ai.chat(s, emptyList(), "مرحبا", emptyList()) { }

            assertTrue(result.isFailure)
            val msg = result.exceptionOrNull()!!.message ?: ""
            assertTrue(msg, msg.contains("فحص الأمني") || msg.contains("content safety screening"))
            assertFalse("raw JSON must not leak: $msg", msg.contains("{\"error\""))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `saving settings resets vision suspension`() = runBlocking {
        val rec = Recorder()
        val server = startServer(rec)
        try {
            val ai = AiAssistant(FakeActions())
            val s = settings(server.address.port)
            ai.chat(s, emptyList(), "مرحبا", listOf(frame)) { }
            assertFalse(ai.shouldAttachImages(s))
            ai.resetVisionSuspension()
            assertTrue(ai.shouldAttachImages(s))
        } finally {
            server.stop(0)
        }
    }

    private class FakeActions : EditorActions {
        override fun currentStateJson(): String = "{}"
        override fun addClip(mediaId: String, trackIndex: Int?, startMs: Long?, durationMs: Long?) = ToolResult(true, "ok")
        override fun createMontage(mediaIds: List<String>, shotDurationMs: Long) = ToolResult(true, "ok")
        override fun addText(text: String, preset: String, startMs: Long?, durationMs: Long, x: Float?, y: Float?, fontSize: Int?, color: String?) = ToolResult(true, "ok")
        override fun addSticker(emoji: String, startMs: Long?, durationMs: Long) = ToolResult(true, "ok")
        override fun addShape(shape: String, color: String?, startMs: Long?, durationMs: Long?, x: Float?, y: Float?, size: Float?, rotation: Float?) = ToolResult(true, "ok")
        override fun animateClip(clipId: String, animIn: String?, animOut: String?, durationMs: Long?) = ToolResult(true, "ok")
        override fun cutClip(clipId: String, fromMs: Long, toMs: Long, mode: String) = ToolResult(true, "ok")
        override fun updateClip(clipId: String, patch: JsonObject) = ToolResult(true, "ok")
        override fun trimClip(clipId: String, edge: String, newTimeMs: Long) = ToolResult(true, "ok")
        override fun splitClip(clipId: String, atMs: Long) = ToolResult(true, "ok")
        override fun deleteClip(clipId: String) = ToolResult(true, "ok")
        override fun duplicateClip(clipId: String) = ToolResult(true, "ok")
        override fun clearTimeline() = ToolResult(true, "ok")
        override fun setProject(name: String?, aspect: String?, bgColor: String?, fps: Int?) = ToolResult(true, "ok")
        override fun setPlayhead(ms: Long) = ToolResult(true, "ok")
        override fun applyTemplate(templateId: String) = ToolResult(true, "ok")
        override fun beatCut(clipId: String, bpm: Int) = ToolResult(true, "ok")
        override fun addKeyframe(clipId: String, tMs: Long, props: Map<String, Float>) = ToolResult(true, "ok")
        override fun seeVideo(mediaId: String?, startMs: Long?, endMs: Long?, count: Int?) = ToolResult(true, "ok")
        override fun analyzeMedia(clipId: String?, mediaId: String?) = ToolResult(true, "ok")
        override fun transcribeMedia(clipId: String?, mediaId: String?, language: String?) = ToolResult(true, "ok")
        override fun addCaptions(clipId: String?, mediaId: String?, language: String?, preset: String?, maxChars: Int?) = ToolResult(true, "ok")
        override fun autoCutBoring(clipId: String?, mode: String?, sensitivity: Float?) = ToolResult(true, "ok")
    }
}

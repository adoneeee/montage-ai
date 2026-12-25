package com.montagai.app.editor

import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.TimelineClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TimelineEngineTest {
    private fun project(vararg clips: TimelineClip) = EditorProject(id = "p", clips = clips.toList())

    @Test
    fun removeRangesSplitsClipAndShiftsFollowing() {
        val clip = TimelineClip(id = "a", projectId = "p", type = ClipType.VIDEO, trackIndex = 0, startMs = 0, durationMs = 10000)
        val next = TimelineClip(id = "b", projectId = "p", type = ClipType.VIDEO, trackIndex = 0, startMs = 10000, durationMs = 5000)
        val out = TimelineEngine.removeRanges(project(clip, next), "a", listOf(2000L to 4000L, 6000L to 7000L))
        assertNotNull(out)
        val pieces = out!!.filter { it.id != "b" }.sortedBy { it.startMs }
        assertEquals(3, pieces.size)
        assertEquals(2000L, pieces[0].durationMs)
        assertEquals(2000L, pieces[1].durationMs)
        assertEquals(4000L, pieces[1].sourceStartMs)
        assertEquals(3000L, pieces[2].durationMs)
        assertEquals(7000L, pieces[2].sourceStartMs)
        // pieces are compacted back-to-back: 0, 2000, 4000
        assertEquals(0L, pieces[0].startMs)
        assertEquals(2000L, pieces[1].startMs)
        assertEquals(4000L, pieces[2].startMs)
        assertEquals(7000L, out.first { it.id == "b" }.startMs)
    }

    @Test
    fun removeRangeAtStartKeepsIdAndSourceOffset() {
        val clip = TimelineClip(id = "a", projectId = "p", type = ClipType.VIDEO, trackIndex = 0, startMs = 0, durationMs = 10000)
        val out = TimelineEngine.removeRanges(project(clip), "a", listOf(0L to 3000L))
        assertNotNull(out)
        val piece = out!!.first { it.id == "a" }
        assertEquals(7000L, piece.durationMs)
        assertEquals(3000L, piece.sourceStartMs)
        assertEquals(0L, piece.startMs)
    }

    @Test
    fun removeRangesMergesOverlapsAndHandlesTail() {
        val clip = TimelineClip(id = "a", projectId = "p", type = ClipType.VIDEO, trackIndex = 0, startMs = 1000, durationMs = 8000)
        val out = TimelineEngine.removeRanges(project(clip), "a", listOf(1000L to 3000L, 2500L to 4000L, 7000L to 8000L))
        assertNotNull(out)
        val pieces = out!!.sortedBy { it.startMs }
        // kept: 0..1000 (1000ms) and 4000..7000 (3000ms)
        assertEquals(2, pieces.size)
        assertEquals(1000L, pieces[0].startMs)
        assertEquals(1000L, pieces[0].durationMs)
        assertEquals(2000L, pieces[1].startMs)
        assertEquals(3000L, pieces[1].durationMs)
        assertEquals(4000L, pieces[1].sourceStartMs)
    }
}

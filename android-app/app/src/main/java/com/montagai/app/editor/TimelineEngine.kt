package com.montagai.app.editor

import com.montagai.app.data.AspectRatio
import com.montagai.app.data.ClipType
import com.montagai.app.data.EditorProject
import com.montagai.app.data.FilterPreset
import com.montagai.app.data.Keyframe
import com.montagai.app.data.MediaAsset
import com.montagai.app.data.ShapeKind
import com.montagai.app.data.TextPreset
import com.montagai.app.data.TimelineClip
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Pure timeline editing logic, independent of Android UI and storage. */
object TimelineEngine {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    const val TRACK_TEXT = 2
    const val TRACK_OVERLAY = 1
    const val TRACK_MAIN = 0
    const val TRACK_AUDIO = -1

    fun durationMs(project: EditorProject): Long =
        project.clips.maxOfOrNull { it.startMs + it.durationMs } ?: 0L

    fun sortedClips(project: EditorProject): List<TimelineClip> =
        project.clips.sortedWith(compareBy<TimelineClip> { it.trackIndex }.thenBy { it.startMs })

    /** Places a clip, shifting to the next free slot on its track when needed. */
    fun addClip(project: EditorProject, clip: TimelineClip, allowOverlap: Boolean = false): TimelineClip {
        var start = max(0L, clip.startMs)
        val track = clip.trackIndex
        if (!allowOverlap && !isOverlayType(clip.type)) {
            val occupied = project.clips
                .filter { it.trackIndex == track && !isOverlayType(it.type) }
                .sortedBy { it.startMs }
            var guard = 0
            while (occupied.any { start < it.startMs + it.durationMs && start + clip.durationMs > it.startMs } && guard++ < 200) {
                start = occupied.filter { it.startMs + it.durationMs > start }.minOfOrNull { it.startMs + it.durationMs } ?: start
            }
        }
        return clip.copy(id = clip.id.ifBlank { uid() }, projectId = project.id, startMs = start)
    }

    fun clipFromMedia(project: EditorProject, asset: MediaAsset, startMs: Long? = null, durationMs: Long? = null): TimelineClip? {
        val track = when (asset.type) {
            ClipType.AUDIO -> TRACK_AUDIO
            ClipType.IMAGE -> TRACK_OVERLAY
            else -> TRACK_MAIN
        }
        val defaultDuration = when (asset.type) {
            ClipType.IMAGE -> 4000L
            ClipType.VIDEO, ClipType.AUDIO -> asset.durationMs.takeIf { it > 0 } ?: 5000L
            else -> 4000L
        }
        val dur = max(200L, min(durationMs ?: defaultDuration, asset.durationMs.takeIf { it > 0 && asset.type != ClipType.IMAGE } ?: Long.MAX_VALUE))
        return addClip(
            project,
            TimelineClip(
                projectId = project.id,
                type = asset.type,
                mediaId = asset.id,
                trackIndex = track,
                startMs = startMs ?: durationMs(project),
                durationMs = dur,
            ),
        )
    }

    fun textClip(project: EditorProject, text: String, preset: TextPreset, startMs: Long? = null, durationMs: Long = 3000L): TimelineClip =
        TimelineClip(
            projectId = project.id,
            type = ClipType.TEXT,
            trackIndex = TRACK_TEXT,
            startMs = startMs ?: project.playheadMs,
            durationMs = durationMs,
            text = text,
            fontSize = preset.fontSize,
            bold = preset.bold,
            y = preset.y,
        )

    /** Text, stickers, shapes and drawings float above the main track and may overlap each other. */
    fun isOverlayType(type: ClipType): Boolean =
        type == ClipType.TEXT || type == ClipType.STICKER || type == ClipType.SHAPE || type == ClipType.DRAW

    fun drawClip(
        project: EditorProject,
        drawJson: String,
        startMs: Long? = null,
        durationMs: Long = 3000L,
    ): TimelineClip = TimelineClip(
        id = uid(),
        projectId = project.id,
        type = ClipType.DRAW,
        trackIndex = TRACK_TEXT,
        startMs = (startMs ?: project.playheadMs).coerceAtLeast(0L),
        durationMs = durationMs.coerceAtLeast(250L),
        text = "رسم",
        drawJson = drawJson,
        animIn = "fade",
        animOut = "fade",
        animMs = 300L,
    )

    fun shapeClip(
        project: EditorProject,
        kind: ShapeKind,
        color: Long,
        startMs: Long? = null,
        durationMs: Long = 3000L,
        x: Float = 0.5f,
        y: Float = 0.5f,
        scale: Float = 1f,
        rotation: Float = 0f,
    ): TimelineClip = TimelineClip(
        id = uid(),
        projectId = project.id,
        type = ClipType.SHAPE,
        trackIndex = TRACK_TEXT,
        startMs = startMs ?: project.playheadMs,
        durationMs = durationMs.coerceAtLeast(250L),
        text = kind.label,
        shape = kind.key,
        textColor = color,
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f),
        scale = scale.coerceIn(0.15f, 4f),
        rotation = rotation,
        animIn = "pop",
        animOut = "fade",
        animMs = 500L,
    )

    /**
     * CapCut-style cut:
     * - [removeRange] = false → keep only the [fromLocalMs, toLocalMs] portion (trim both ends).
     * - [removeRange] = true  → delete the [fromLocalMs, toLocalMs] portion and close the gap.
     * Later clips on the same track are shifted so the timeline stays compact.
     * Returns the complete new clip list, or null when the range is invalid.
     */
    fun cutRange(project: EditorProject, clipId: String, fromLocalMs: Long, toLocalMs: Long, removeRange: Boolean): List<TimelineClip>? {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return null
        val from = fromLocalMs.coerceIn(0L, clip.durationMs)
        val to = toLocalMs.coerceIn(0L, clip.durationMs)
        val range = to - from
        if (range < 150L) return null
        val shift = if (removeRange) range else clip.durationMs - range
        val others = project.clips.filter { it.id != clipId }.map { c ->
            if (c.trackIndex == clip.trackIndex && c.startMs >= clip.startMs + clip.durationMs - 1L) {
                c.copy(startMs = (c.startMs - shift).coerceAtLeast(0L))
            } else c
        }
        val replacement: List<TimelineClip> = if (removeRange) {
            buildList {
                if (from >= 150L) {
                    add(clip.copy(
                        durationMs = from,
                        fadeOutMs = clip.fadeOutMs.coerceAtMost(from / 2),
                    ))
                }
                val tail = clip.durationMs - to
                if (tail >= 150L) {
                    add(clip.copy(
                        id = uid(),
                        startMs = clip.startMs + from,
                        durationMs = tail,
                        sourceStartMs = clip.sourceStartMs + (to * clip.speed).roundToLong(),
                        fadeInMs = clip.fadeInMs.coerceAtMost(tail / 2),
                    ))
                }
            }
        } else {
            listOf(
                clip.copy(
                    durationMs = range,
                    sourceStartMs = clip.sourceStartMs + (from * clip.speed).roundToLong(),
                    fadeInMs = clip.fadeInMs.coerceAtMost(range / 2),
                    fadeOutMs = clip.fadeOutMs.coerceAtMost(range / 2),
                ),
            )
        }
        if (replacement.isEmpty()) return null
        return others + replacement
    }

    /**
     * Removes several local ranges from one clip in a single pass (used by the AI "cut boring parts").
     * Ranges are local to the clip, may overlap, and are processed together so the surviving pieces
     * keep correct source offsets. Later clips on the same track shift left to close the gaps.
     */
    fun removeRanges(project: EditorProject, clipId: String, rangesLocal: List<Pair<Long, Long>>): List<TimelineClip>? {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return null
        val ranges = rangesLocal
            .map { it.first.coerceIn(0L, clip.durationMs) to it.second.coerceIn(0L, clip.durationMs) }
            .filter { it.second - it.first >= 100L }
            .sortedBy { it.first }
        if (ranges.isEmpty()) return null
        val kept = mutableListOf<Pair<Long, Long>>()
        var cursor = 0L
        for (r in ranges) {
            if (r.first > cursor) kept += cursor to r.first
            cursor = maxOf(cursor, r.second)
        }
        if (cursor < clip.durationMs) kept += cursor to clip.durationMs
        val surviving = kept.filter { it.second - it.first >= 150L }
        if (surviving.isEmpty()) return null
        val removedTotal = clip.durationMs - surviving.sumOf { it.second - it.first }
        // Surviving pieces are laid out back-to-back from the clip's original start, so the
        // removed ranges really disappear instead of leaving holes in the timeline.
        var cursorStart = clip.startMs
        val replacement = surviving.mapIndexed { i, (s, e) ->
            val piece = clip.copy(
                id = if (i == 0) clip.id else uid(),
                startMs = cursorStart,
                durationMs = e - s,
                sourceStartMs = clip.sourceStartMs + (s * clip.speed).roundToLong(),
                fadeInMs = if (i == 0) clip.fadeInMs.coerceAtMost((e - s) / 2) else 0L,
                fadeOutMs = if (i == surviving.lastIndex) clip.fadeOutMs.coerceAtMost((e - s) / 2) else 0L,
            )
            cursorStart += e - s
            piece
        }
        val others = project.clips.filter { it.id != clipId }.map { c ->
            if (c.trackIndex == clip.trackIndex && c.startMs >= clip.startMs + clip.durationMs - 1L) {
                c.copy(startMs = (c.startMs - removedTotal).coerceAtLeast(0L))
            } else c
        }
        return others + replacement
    }

    fun splitClip(project: EditorProject, clipId: String, atMs: Long): List<TimelineClip> {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return emptyList()
        val local = atMs - clip.startMs
        if (local <= 150L || local >= clip.durationMs - 150L) return emptyList()
        val first = clip.copy(durationMs = local)
        val second = clip.copy(
            id = uid(),
            startMs = clip.startMs + local,
            durationMs = clip.durationMs - local,
            sourceStartMs = clip.sourceStartMs + (local * clip.speed).roundToLong(),
            fadeInMs = 0L,
        )
        return listOf(first, second)
    }

    fun trimClip(project: EditorProject, clipId: String, edge: String, newTimeMs: Long): TimelineClip? {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return null
        val minDur = 250L
        return when (edge) {
            "start" -> {
                val end = clip.startMs + clip.durationMs
                val start = min(newTimeMs, end - minDur).coerceAtLeast(0L)
                val delta = start - clip.startMs
                clip.copy(
                    startMs = start,
                    durationMs = end - start,
                    sourceStartMs = max(0L, clip.sourceStartMs + (delta * clip.speed).roundToLong()),
                )
            }
            "end" -> {
                val newDur = max(minDur, newTimeMs - clip.startMs)
                clip.copy(durationMs = newDur)
            }
            else -> null
        }
    }

    fun moveClip(project: EditorProject, clipId: String, newStartMs: Long, newTrack: Int? = null): TimelineClip? {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return null
        return clip.copy(startMs = max(0L, newStartMs), trackIndex = newTrack ?: clip.trackIndex)
    }

    /**
     * Clamps a drag-move so visual/audio clips never overlap on the same track
     * (the composition builder plays one track sequentially, so overlaps would shift clips).
     * Text, sticker and shape overlays may overlap freely.
     */
    fun freeStartFor(project: EditorProject, clip: TimelineClip, desiredMs: Long): Long {
        var start = desiredMs.coerceAtLeast(0L)
        if (isOverlayType(clip.type)) return start
        val others = project.clips
            .filter { it.id != clip.id && it.trackIndex == clip.trackIndex && !isOverlayType(it.type) }
            .sortedBy { it.startMs }
        if (others.isEmpty()) return start
        val prev = others.lastOrNull { it.startMs <= start && it.startMs + it.durationMs > start }
        if (prev != null) start = prev.startMs + prev.durationMs
        val next = others.firstOrNull { it.startMs >= start && start + clip.durationMs > it.startMs }
        if (next != null) {
            val beforeEnd = others.filter { it.startMs + it.durationMs <= start }.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            val candidate = next.startMs - clip.durationMs
            start = if (candidate >= beforeEnd) candidate else next.startMs + next.durationMs
        }
        return start
    }

    fun beatCut(project: EditorProject, clipId: String, bpm: Int = 120): List<TimelineClip> {
        val clip = project.clips.firstOrNull { it.id == clipId } ?: return emptyList()
        val beatMs = (60_000.0 / bpm.coerceIn(40, 240)).roundToLong()
        if (beatMs < 300L || clip.durationMs < beatMs * 2) return emptyList()
        val result = mutableListOf<TimelineClip>()
        var cursor = clip.startMs
        var index = 0
        while (cursor < clip.startMs + clip.durationMs - 300L) {
            val len = min(beatMs, clip.startMs + clip.durationMs - cursor)
            result += clip.copy(
                id = uid(),
                startMs = cursor,
                durationMs = len,
                sourceStartMs = clip.sourceStartMs + (index * beatMs * clip.speed).roundToLong(),
                transitionMs = if (index > 0) 150L else 0L,
            )
            cursor += len
            index++
        }
        return result
    }

    fun addKeyframe(clip: TimelineClip, tMs: Long, props: Map<String, Float>): TimelineClip {
        val list = parseKeyframes(clip.keyframesJson).toMutableList()
        val local = tMs.coerceIn(0L, clip.durationMs)
        val idx = list.indexOfFirst { kotlin.math.abs(it.tMs - local) < 100L }
        val base = if (idx >= 0) list[idx] else Keyframe(id = uid(), tMs = local, x = clip.x, y = clip.y, scale = clip.scale, rotation = clip.rotation, opacity = 1f, volume = clip.volume)
        val updated = base.copy(
            x = props["x"] ?: base.x,
            y = props["y"] ?: base.y,
            scale = props["scale"] ?: base.scale,
            rotation = props["rotation"] ?: base.rotation,
            opacity = props["opacity"] ?: base.opacity,
            volume = props["volume"] ?: base.volume,
        )
        if (idx >= 0) list[idx] = updated else list.add(updated)
        return clip.copy(keyframesJson = json.encodeToString(list.sortedBy { it.tMs }))
    }

    fun parseKeyframes(raw: String): List<Keyframe> = runCatching { json.decodeFromString<List<Keyframe>>(raw) }.getOrDefault(emptyList())

    fun createMontage(project: EditorProject, assetIds: List<String>, shotDurationMs: Long = 4000L): List<TimelineClip> {
        val byId = project.media.associateBy { it.id }
        val result = mutableListOf<TimelineClip>()
        var cursor = 0L
        for (id in assetIds) {
            val asset = byId[id] ?: continue
            val clip = clipFromMedia(project, asset, cursor, shotDurationMs) ?: continue
            result += clip.copy(trackIndex = TRACK_MAIN)
            cursor += clip.durationMs
        }
        return result
    }

    fun applyTemplate(project: EditorProject, templateId: String): Pair<List<TimelineClip>, AspectRatio> {
        val aspect = when (templateId) {
            "reels" -> AspectRatio.NINE_SIXTEEN
            "youtube" -> AspectRatio.SIXTEEN_NINE
            "square" -> AspectRatio.ONE_ONE
            else -> project.aspect
        }
        val clips = project.clips.map { c ->
            when (templateId) {
                "cinematic" -> c.copy(filter = FilterPreset.CINEMATIC, fadeInMs = 350L, fadeOutMs = 350L)
                "vivid" -> c.copy(filter = FilterPreset.VIVID)
                "noir" -> c.copy(filter = FilterPreset.NOIR)
                "warm" -> c.copy(filter = FilterPreset.WARM)
                "fade" -> c.copy(filter = FilterPreset.FADE, fadeInMs = 500L, fadeOutMs = 500L)
                else -> c
            }
        }
        return clips to aspect
    }

    fun uid(): String = UUID.randomUUID().toString()
}

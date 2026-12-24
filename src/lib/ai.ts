import type { AiConfig, ChatMessage, Clip, ToolAction, Track } from '../types';
import { useEditorStore } from '../store';
import { engine } from './engine';
import {
  ANIMATIONS,
  ASPECTS,
  FILTERS,
  FONTS,
  LIMITS,
  TTS_VOICES,
} from './constants';
import { extractPeaks, getBlob, makeAsset } from './media';
import { defaultTrackIdFor, makeClip, maxClipDuration, projectDuration, trackCanHost, trackEnd } from './timeline';
import { clamp, formatTime, isAbortError, joinUrl, round, uid } from './utils';

/* ------------------------------------------------------------------ */
/* Tool schema (OpenAI function-calling format)                        */
/* ------------------------------------------------------------------ */

const num = (description: string) => ({ type: 'number', description });
const str = (description: string) => ({ type: 'string', description });
const bool = (description: string) => ({ type: 'boolean', description });

const tool = (
  name: string,
  description: string,
  properties: Record<string, unknown> = {},
  required: string[] = [],
) => ({
  type: 'function' as const,
  function: {
    name,
    description,
    parameters: { type: 'object', properties, required, additionalProperties: false },
  },
});

const ANIM_IDS = ANIMATIONS.map((a) => a.id);
const FILTER_IDS = FILTERS.map((f) => f.id);
const FONT_IDS = FONTS.map((f) => f.id);
const TRACK_TYPES = ['video', 'text', 'audio'];

export const TOOL_DEFS = [
  tool(
    'get_project_state',
    'Read the full current project state: tracks, clips (with IDs, timing, text and key styles), media library, duration and playhead. Call this first when you need current IDs or exact values.',
  ),
  tool(
    'list_media',
    'List the media library: imported videos, images and audio with IDs, names, durations, dimensions and whether they are already used on the timeline.',
  ),
  tool(
    'add_clip',
    'Add a media item (video, image or audio) from the library to the timeline. Without start, the clip is appended at the end of the target track. Without duration, images default to 4s and video/audio to 5s (or the remaining source). If the requested slot is occupied on that track, the clip is shifted to the next free slot. Use track_id to place it on an overlay/audio track.',
    {
      media_id: str('Media ID from list_media.'),
      track_id: str('Target track ID. Must match the media type (video/image → video track, audio → audio track). Defaults to the main video track or audio track.'),
      start: num('Desired timeline start in seconds (default: end of the target track).'),
      duration: num('Timeline duration in seconds (for video/audio limited by remaining source).'),
      source_start: num('In-point inside the source media in seconds (default 0).'),
    },
    ['media_id'],
  ),
  tool(
    'create_montage',
    'Build a sequence of video/image clips back-to-back on one video track in a single step. Optionally clears that track first. Ideal for assembling a highlight montage. Returns all created clip IDs and the total duration.',
    {
      items: {
        type: 'array',
        description: 'Ordered shots. Each item: {media_id, duration?, source_start?, anim_in?, anim_out?, animation_duration?}.',
        items: {
          type: 'object',
          properties: {
            media_id: str('Media ID (video or image).'),
            duration: num('Shot duration in seconds.'),
            source_start: num('Source in-point in seconds.'),
            anim_in: { type: 'string', enum: ANIM_IDS, description: 'Entrance animation.' },
            anim_out: { type: 'string', enum: ANIM_IDS, description: 'Exit animation.' },
            animation_duration: num('Animation duration in seconds (default 0.5).'),
          },
          required: ['media_id'],
          additionalProperties: false,
        },
      },
      track_id: str('Video track to build on. Defaults to track-main.'),
      start: num('Timeline start of the first shot (default 0).'),
      clear_track: bool('If true, delete existing clips on that track first. Default false.'),
    },
    ['items'],
  ),
  tool(
    'add_text',
    'Add a styled text clip (title, subtitle, caption, quote, neon, minimal or lower-third). Overlapping text is placed on an automatically created text track. Coordinates x,y are normalized (0,0 = top-left, 1,1 = bottom-right; default 0.5,0.5). Font size is in design pixels relative to a 1080px short side (title ≈ 90-110, subtitle ≈ 40-50, caption ≈ 38-44).',
    {
      text: str('The text content. May contain line breaks.'),
      start: num('Timeline start in seconds (default: playhead).'),
      duration: num('Duration in seconds (default 3).'),
      preset: {
        type: 'string',
        enum: ['title', 'subtitle', 'caption', 'neon', 'minimal', 'lower_third', 'quote'],
        description: 'Visual preset. Default title.',
      },
      x: num('Horizontal center, 0..1 (0.5 = centered).'),
      y: num('Vertical center, 0..1 (0.84 = lower caption area, 0.42 = upper title area).'),
      font_size: num('Font size (design px, 8..420).'),
      color: str('Text color as hex, e.g. #ffffff.'),
      bold: bool('Bold text.'),
      italic: bool('Italic text.'),
      align: { type: 'string', enum: ['left', 'center', 'right'] },
      font_family: { type: 'string', enum: FONT_IDS, description: 'Font family id.' },
      letter_spacing: num('Letter spacing in design px.'),
      line_height: num('Line height multiplier (default 1.25).'),
      max_width: num('Text box max width as fraction of canvas width, 0.1..1 (default 0.82).'),
      bg_enabled: bool('Show a rounded background box behind the text.'),
      bg_color: str('Background box color as hex.'),
      bg_opacity: num('Background opacity 0..1.'),
      pad_x: num('Horizontal padding of background box.'),
      pad_y: num('Vertical padding of background box.'),
      radius: num('Corner radius of background box.'),
      stroke_color: str('Text outline color (hex).'),
      stroke_width: num('Outline width 0..20 (0 = no outline).'),
      shadow: bool('Drop shadow behind the text.'),
      glow: bool('Neon glow around the text.'),
      scale: num('Overall scale multiplier.'),
      rotation: num('Rotation in degrees.'),
      animation_in: { type: 'string', enum: ANIM_IDS },
      animation_out: { type: 'string', enum: ANIM_IDS },
      animation_duration: num('Animation duration in seconds (default 0.5).'),
    },
    ['text'],
  ),
  tool(
    'add_sticker',
    'Add an emoji sticker overlay (e.g. ✨ 🔥 ❤️ 🎬). Stickers sit on a video/overlay track and can be animated. x,y normalized 0..1.',
    {
      emoji: str('A single emoji or short emoji string.'),
      start: num('Timeline start in seconds (default: playhead).'),
      duration: num('Duration in seconds (default 2.5).'),
      x: num('Horizontal center 0..1 (default 0.5).'),
      y: num('Vertical center 0..1 (default 0.5).'),
      size: num('Font size of the emoji in design px (default 180; 110-160 is a good accent).'),
      rotation: num('Rotation in degrees.'),
      animation_in: { type: 'string', enum: ANIM_IDS },
      animation_out: { type: 'string', enum: ANIM_IDS },
      animation_duration: num('Animation duration in seconds.'),
    },
    ['emoji'],
  ),
  tool(
    'update_clip',
    'Change any property of an existing clip: timing, position, scale, rotation, opacity, fit, filter, color adjustments, animations, text styling, volume, fades, mute, or name. Only pass the fields you want to change. Speed changes preserve the source range and adjust timeline duration automatically. Extending a clip into a neighbor is clamped automatically.',
    {
      clip_id: str('Target clip ID.'),
      start: num('New timeline start in seconds.'),
      duration: num('New timeline duration in seconds.'),
      source_start: num('New source in-point in seconds (video/audio).'),
      speed: num('Playback speed 0.1..8 (video/audio).'),
      volume: num('Audio volume 0..2 (1 = original).'),
      muted: bool('Mute this clip.'),
      fade_in: num('Audio fade-in seconds.'),
      fade_out: num('Audio fade-out seconds.'),
      x: num('Horizontal center 0..1.'),
      y: num('Vertical center 0..1.'),
      scale: num('Scale multiplier (0.05..8).'),
      rotation: num('Rotation in degrees (-180..180).'),
      opacity: num('Opacity 0..1.'),
      fit: { type: 'string', enum: ['cover', 'contain'] },
      filter: { type: 'string', enum: FILTER_IDS, description: 'Color filter preset.' },
      brightness: num('Brightness adjustment -100..100.'),
      contrast: num('Contrast adjustment -100..100.'),
      saturation: num('Saturation adjustment -100..100.'),
      temperature: num('Warm/cool temperature -100 (cool) .. 100 (warm).'),
      vignette: num('Vignette strength 0..100.'),
      blur: num('Extra blur 0..20.'),
      anim_in: { type: 'string', enum: ANIM_IDS, description: 'Entrance animation.' },
      anim_out: { type: 'string', enum: ANIM_IDS, description: 'Exit animation.' },
      anim_duration: num('Animation duration in seconds (0.05..5).'),
      text: str('New text/emoji content (text and sticker clips).'),
      font_family: { type: 'string', enum: FONT_IDS },
      font_size: num('Font size 8..420.'),
      color: str('Text color hex.'),
      bold: bool('Bold text.'),
      italic: bool('Italic text.'),
      align: { type: 'string', enum: ['left', 'center', 'right'] },
      line_height: num('Line height multiplier.'),
      letter_spacing: num('Letter spacing.'),
      max_width: num('Max text width fraction 0.1..1.'),
      bg_enabled: bool('Enable text background box.'),
      bg_color: str('Text background color hex.'),
      bg_opacity: num('Text background opacity 0..1.'),
      pad_x: num('Background box horizontal padding.'),
      pad_y: num('Background box vertical padding.'),
      radius: num('Background box corner radius.'),
      stroke_color: str('Text outline color hex.'),
      stroke_width: num('Text outline width 0..20.'),
      shadow: bool('Text drop shadow.'),
      glow: bool('Text neon glow.'),
      name: str('Display name of the clip.'),
    },
    ['clip_id'],
  ),
  tool(
    'trim_clip',
    'Trim a clip by moving its timeline edges. Use start and/or end (timeline seconds) to cut from the beginning/end; media clips adjust their source in-point automatically. Use source_start to jump to a specific in-point in the source file.',
    {
      clip_id: str('Target clip ID.'),
      start: num('New timeline start (trim from the left).'),
      end: num('New timeline end (trim from the right).'),
      source_start: num('Explicit new source in-point in seconds.'),
    },
    ['clip_id'],
  ),
  tool(
    'move_clip',
    'Move a clip to a new timeline start, optionally onto another compatible track (e.g. from the main track to an overlay track). If the target slot is occupied, the clip snaps to the next free slot.',
    {
      clip_id: str('Target clip ID.'),
      start: num('Desired timeline start in seconds.'),
      track_id: str('Optional destination track ID (same media kind only).'),
    },
    ['clip_id', 'start'],
  ),
  tool(
    'split_clip',
    'Split one clip into two at a timeline time (defaults to the playhead). Both halves keep all styling; the second half gets the correct source offset.',
    {
      clip_id: str('Clip to split.'),
      time: num('Timeline time in seconds to cut at (default: playhead).'),
    },
    ['clip_id'],
  ),
  tool('delete_clip', 'Delete a clip from the timeline (undoable).', { clip_id: str('Clip ID to delete.') }, ['clip_id']),
  tool(
    'duplicate_clip',
    'Duplicate a clip with all its properties. The copy is placed after the original (or at start if provided).',
    { clip_id: str('Clip ID to duplicate.'), start: num('Optional start time for the copy in seconds.') },
    ['clip_id'],
  ),
  tool(
    'add_track',
    'Create a new empty track. Text tracks are inserted at the top, video/overlay tracks above the main video track, audio tracks at the bottom.',
    {
      type: { type: 'string', enum: TRACK_TYPES },
      name: str('Optional track name.'),
    },
    ['type'],
  ),
  tool('remove_track', 'Remove an empty track. Fails if the track still contains clips.', { track_id: str('Track ID.') }, ['track_id']),
  tool(
    'update_track',
    'Rename, mute, hide or lock/unlock a track. Locked tracks cannot be edited until unlocked.',
    {
      track_id: str('Track ID.'),
      name: str('New track name.'),
      muted: bool('Mute all audio on the track.'),
      hidden: bool('Hide visuals on the track.'),
      locked: bool('Lock/unlock the track.'),
    },
    ['track_id'],
  ),
  tool(
    'set_project',
    'Change project-level settings: name, aspect ratio, background gradient colors, or frame rate.',
    {
      name: str('Project name.'),
      aspect: { type: 'string', enum: Object.keys(ASPECTS), description: 'Canvas aspect ratio.' },
      background: str('Background color (hex) at the top-left of the gradient.'),
      background2: str('Background color (hex) at the bottom-right of the gradient. Use the same value for a solid color.'),
      fps: { type: 'number', enum: [24, 25, 30, 50, 60] },
    },
  ),
  tool(
    'set_playhead',
    'Move the playhead / preview to a timeline time in seconds (also updates the preview frame).',
    { time: num('Timeline time in seconds.') },
    ['time'],
  ),
  tool(
    'select_clip',
    'Select a clip in the editor so the user can see and edit it in the inspector. Pass null to deselect.',
    { clip_id: { type: ['string', 'null'], description: 'Clip ID or null.' } },
  ),
  tool('clear_timeline', 'Remove ALL clips from the timeline (media library stays intact; undoable).'),
  tool(
    'add_captions',
    'Add a batch of timed caption/subtitle text clips, e.g. from transcription segments or manually written lines. Overlapping lines are placed on extra text tracks automatically. Prefer the "caption" style at y≈0.82.',
    {
      segments: {
        type: 'array',
        description: 'Caption segments: {start, end, text} in seconds.',
        items: {
          type: 'object',
          properties: {
            start: num('Start time in seconds.'),
            end: num('End time in seconds.'),
            text: str('Caption text.'),
          },
          required: ['start', 'end', 'text'],
          additionalProperties: false,
        },
      },
      style: { type: 'string', enum: ['caption', 'subtitle', 'minimal', 'title', 'quote'], description: 'Text preset for every caption (default caption).' },
    },
    ['segments'],
  ),
  tool(
    'transcribe_media',
    'Transcribe the speech of an audio or video media item using the configured AI provider (OpenAI-compatible /audio/transcriptions endpoint, e.g. whisper-1). Returns timed segments {start,end,text} that you can pass directly to add_captions. Requires a provider that supports transcription.',
    {
      media_id: str('Audio or video media ID to transcribe.'),
      language: str('Optional ISO-639-1 language hint like "ar" or "en". Omit for auto-detect.'),
    },
    ['media_id'],
  ),
  tool(
    'generate_voiceover',
    'Generate a spoken voiceover from text using the configured provider (OpenAI-compatible /audio/speech endpoint), add it to the media library and place it on the audio track. Use for narration or AI voiceovers.',
    {
      text: str('The narration script to speak.'),
      voice: { type: 'string', enum: TTS_VOICES, description: 'Voice name (default from settings, usually alloy).' },
      start: num('Timeline start in seconds (default: playhead).'),
    },
    ['text'],
  ),
];

/* ------------------------------------------------------------------ */
/* State serialization                                                 */
/* ------------------------------------------------------------------ */

export const summarizeClip = (clip: Clip) => {
  const out: Record<string, unknown> = {
    id: clip.id,
    type: clip.type,
    name: clip.name,
    start: round(clip.start, 2),
    duration: round(clip.duration, 2),
    end: round(clip.start + clip.duration, 2),
  };
  if (clip.mediaId) out.media_id = clip.mediaId;
  if (clip.text) out.text = clip.text.length > 120 ? clip.text.slice(0, 120) + '…' : clip.text;
  if (clip.sourceStart > 0.001) out.source_start = round(clip.sourceStart, 2);
  if (clip.speed !== 1) out.speed = clip.speed;
  if (clip.volume !== 1) out.volume = clip.volume;
  if (clip.muted) out.muted = true;
  if (Math.abs(clip.x - 0.5) > 0.001) out.x = round(clip.x, 3);
  if (Math.abs(clip.y - 0.5) > 0.001) out.y = round(clip.y, 3);
  if (clip.scale !== 1) out.scale = round(clip.scale, 3);
  if (clip.rotation !== 0) out.rotation = clip.rotation;
  if (clip.opacity !== 1) out.opacity = clip.opacity;
  if (clip.fit !== 'cover') out.fit = clip.fit;
  if (clip.filter !== 'none') out.filter = clip.filter;
  if (clip.brightness !== 0) out.brightness = clip.brightness;
  if (clip.contrast !== 0) out.contrast = clip.contrast;
  if (clip.saturation !== 0) out.saturation = clip.saturation;
  if (clip.temperature !== 0) out.temperature = clip.temperature;
  if (clip.vignette !== 0) out.vignette = clip.vignette;
  if (clip.blur !== 0) out.blur = clip.blur;
  if (clip.animIn !== 'none') out.anim_in = clip.animIn;
  if (clip.animOut !== 'none') out.anim_out = clip.animOut;
  if (clip.animDur !== 0.5) out.anim_duration = clip.animDur;
  if (clip.type === 'text' || clip.type === 'sticker') {
    out.font_size = clip.fontSize;
    out.font_family = clip.fontFamily;
    if (clip.color !== '#ffffff') out.color = clip.color;
    if (clip.bold) out.bold = true;
    if (clip.italic) out.italic = true;
    if (clip.align !== 'center') out.align = clip.align;
    if (clip.bgEnabled) {
      out.bg_enabled = true;
      out.bg_color = clip.bgColor;
      out.bg_opacity = clip.bgOpacity;
    }
    if (clip.shadow) out.shadow = true;
    if (clip.glow) out.glow = true;
    if (clip.strokeWidth > 0) {
      out.stroke_color = clip.strokeColor;
      out.stroke_width = clip.strokeWidth;
    }
    if (clip.maxWidth !== 0.82) out.max_width = clip.maxWidth;
    if (clip.letterSpacing !== 0) out.letter_spacing = clip.letterSpacing;
    if (clip.lineHeight !== 1.25) out.line_height = clip.lineHeight;
  }
  if (clip.fadeIn > 0) out.fade_in = clip.fadeIn;
  if (clip.fadeOut > 0) out.fade_out = clip.fadeOut;
  return out;
};

export const serializeState = (): Record<string, unknown> => {
  const s = useEditorStore.getState();
  const p = s.project;
  return {
    project: {
      name: p.name,
      aspect: p.aspect,
      fps: p.fps,
      duration: projectDuration(p),
      playhead: round(s.playhead, 2),
      background: p.background,
      background2: p.background2,
      selected_clip_id: s.selectedClipId,
    },
    tracks: p.tracks.map((t) => ({
      id: t.id,
      type: t.type,
      name: t.name,
      muted: t.muted,
      hidden: t.hidden,
      locked: t.locked,
      clips: p.clips
        .filter((c) => c.trackId === t.id)
        .sort((a, b) => a.start - b.start)
        .map(summarizeClip),
    })),
    media: s.media.map((m) => {
      const uses = p.clips.filter((c) => c.mediaId === m.id).length;
      return {
        id: m.id,
        name: m.name,
        type: m.type,
        duration: m.type === 'image' ? null : round(m.duration, 2),
        width: m.width || null,
        height: m.height || null,
        size_mb: round(m.size / (1024 * 1024), 2),
        used_on_timeline: uses > 0,
      };
    }),
  };
};

/* ------------------------------------------------------------------ */
/* Helpers                                                             */
/* ------------------------------------------------------------------ */

type ToolResult = Record<string, unknown> & { ok?: boolean; error?: string };

const fail = (error: string): ToolResult => ({ ok: false, error });

const asNumber = (v: unknown): number | undefined => {
  if (typeof v === 'number' && Number.isFinite(v)) return v;
  if (typeof v === 'string' && v.trim() !== '' && Number.isFinite(Number(v))) return Number(v);
  return undefined;
};
const asBool = (v: unknown): boolean | undefined => (typeof v === 'boolean' ? v : undefined);
const asString = (v: unknown): string | undefined => (typeof v === 'string' ? v : undefined);

const cleanText = (text: string): string => text.trim();

const getClipOrError = (clipId: string): Clip | ToolResult => {
  const state = useEditorStore.getState();
  const clip = state.project.clips.find((c) => c.id === clipId);
  if (!clip) return fail(`لم يتم العثور على مقطع بالمعرّف ${clipId}.`);
  return clip;
};

const getTrackOrError = (trackId: string): Track | ToolResult => {
  const state = useEditorStore.getState();
  const track = state.project.tracks.find((t) => t.id === trackId);
  if (!track) return fail(`لم يتم العثور على مسار بالمعرّف ${trackId}.`);
  return track;
};

const ensureNotLocked = (clip: Clip): ToolResult | null => {
  const state = useEditorStore.getState();
  const track = state.project.tracks.find((t) => t.id === clip.trackId);
  if (track?.locked) return fail(`المسار «${track.name}» مقفل. استخدم update_track لفتح القفل أولاً.`);
  return null;
};

/* ------------------------------------------------------------------ */
/* Tool execution                                                      */
/* ------------------------------------------------------------------ */

const execAddClip = (args: Record<string, unknown>): ToolResult => {
  const state = useEditorStore.getState();
  const mediaId = asString(args.media_id);
  if (!mediaId) return fail('media_id مطلوب.');
  const media = state.media.find((m) => m.id === mediaId);
  if (!media) return fail(`لا توجد وسائط بالمعرّف ${mediaId}. استخدم list_media لمعرفة المعرّفات المتاحة.`);
  const clipType = media.type;
  let trackId = asString(args.track_id);
  const project = state.project;
  if (trackId) {
    const track = project.tracks.find((t) => t.id === trackId);
    if (!track) return fail(`لا يوجد مسار بالمعرّف ${trackId}.`);
    if (!trackCanHost(track.type, clipType)) {
      return fail(`المسار «${track.name}» (${track.type}) لا يستقبل وسائط من نوع ${clipType}.`);
    }
    if (track.locked) return fail(`المسار «${track.name}» مقفل.`);
  } else {
    trackId = defaultTrackIdFor(project, clipType);
  }
  const sourceStart = clamp(asNumber(args.source_start) ?? 0, 0, Math.max(0, media.duration - 0.05));
  const maxDur =
    media.type === 'image'
      ? 3600
      : Math.max(0.1, (media.duration - sourceStart) / 1);
  const defaultDur = media.type === 'image' ? 4 : Math.min(5, maxDur);
  const duration = clamp(asNumber(args.duration) ?? defaultDur, 0.1, maxDur);
  const requestedStart =
    asNumber(args.start) !== undefined ? Math.max(0, asNumber(args.start) as number) : trackEnd(project, trackId);
  const clip = useEditorStore.getState().addMediaToTimeline(media.id, {
    trackId,
    start: requestedStart,
    duration,
    sourceStart,
    select: false,
  });
  if (!clip) return fail('تعذّرت إضافة المقطع.');
  return {
    ok: true,
    clip_id: clip.id,
    track_id: clip.trackId,
    start: round(clip.start, 2),
    duration: round(clip.duration, 2),
    end: round(clip.start + clip.duration, 2),
    ...(Math.abs(clip.start - requestedStart) > 0.02
      ? { note: 'الموضع المطلوب كان مشغولاً، فتم نقل المقطع إلى أول موضع فارغ.' }
      : {}),
  };
};

const execCreateMontage = (args: Record<string, unknown>): ToolResult => {
  const items = Array.isArray(args.items) ? (args.items as Record<string, unknown>[]) : [];
  if (!items.length) return fail('items مطلوبة ويجب أن تحتوي على لقطة واحدة على الأقل.');
  const store = useEditorStore.getState();
  const project = store.project;
  let trackId = asString(args.track_id) ?? defaultTrackIdFor(project, 'video');
  const track = project.tracks.find((t) => t.id === trackId);
  if (!track || track.type !== 'video') return fail('المسار المحدد ليس مسار فيديو صالحاً.');
  if (track.locked) return fail(`المسار «${track.name}» مقفل.`);
  if (args.clear_track === true) {
    const existing = useEditorStore
      .getState()
      .project.clips.filter((c) => c.trackId === trackId)
      .sort((a, b) => a.start - b.start);
    for (const c of existing) useEditorStore.getState().deleteClip(c.id);
  }
  let cursor = Math.max(0, asNumber(args.start) ?? 0);
  const created: { clip_id: string; start: number; duration: number; media_id: string }[] = [];
  for (let i = 0; i < items.length; i++) {
    const item = items[i];
    const mediaId = asString(item.media_id);
    const media = useEditorStore.getState().media.find((m) => m.id === mediaId);
    if (!media) return { ok: false, error: `اللقطة ${i + 1}: وسائط غير موجودة (${String(mediaId)}).`, created };
    if (media.type === 'audio') return { ok: false, error: `اللقطة ${i + 1}: «${media.name}» صوتية ولا تصلح ضمن مونتاج الفيديو.`, created };
    const sourceStart = clamp(asNumber(item.source_start) ?? 0, 0, Math.max(0, media.duration - 0.05));
    const maxDur = media.type === 'image' ? 3600 : Math.max(0.1, media.duration - sourceStart);
    const duration = clamp(
      asNumber(item.duration) ?? (media.type === 'image' ? 3.5 : Math.min(5, maxDur)),
      0.1,
      maxDur,
    );
    const clip = useEditorStore.getState().addMediaToTimeline(media.id, {
      trackId,
      start: cursor,
      duration,
      sourceStart,
      select: false,
    });
    if (!clip) return { ok: false, error: `تعذّرت إضافة اللقطة ${i + 1}.`, created };
    const patch: Partial<Clip> = {};
    const animIn = asString(item.anim_in);
    const animOut = asString(item.anim_out);
    if (animIn && (ANIM_IDS as string[]).includes(animIn)) patch.animIn = animIn as Clip['animIn'];
    if (animOut && (ANIM_IDS as string[]).includes(animOut)) patch.animOut = animOut as Clip['animOut'];
    const animDur = asNumber(item.animation_duration);
    if (animDur !== undefined) patch.animDur = clamp(animDur, 0.05, 5);
    if (Object.keys(patch).length) useEditorStore.getState().updateClip(clip.id, patch);
    created.push({
      clip_id: clip.id,
      start: round(clip.start, 2),
      duration: round(clip.duration, 2),
      media_id: media.id,
    });
    cursor = clip.start + clip.duration;
  }
  return {
    ok: true,
    track_id: trackId,
    clips: created,
    count: created.length,
    total_duration: round(cursor, 2),
  };
};

const mapTextArgs = (args: Record<string, unknown>): Partial<Clip> => {
  const patch: Partial<Clip> = {};
  const setNum = (key: string, field: keyof Clip, min?: number, max?: number) => {
    const v = asNumber(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = clamp(v, min ?? -Infinity, max ?? Infinity);
  };
  const setBool = (key: string, field: keyof Clip) => {
    const v = asBool(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = v;
  };
  const setStr = (key: string, field: keyof Clip) => {
    const v = asString(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = v;
  };
  setNum('x', 'x', -0.5, 1.5);
  setNum('y', 'y', -0.5, 1.5);
  setNum('font_size', 'fontSize', 8, 420);
  setNum('letter_spacing', 'letterSpacing', -20, 60);
  setNum('line_height', 'lineHeight', 0.7, 3);
  setNum('max_width', 'maxWidth', 0.1, 1);
  setNum('bg_opacity', 'bgOpacity', 0, 1);
  setNum('pad_x', 'padX', 0, 150);
  setNum('pad_y', 'padY', 0, 150);
  setNum('radius', 'radius', 0, 150);
  setNum('stroke_width', 'strokeWidth', 0, 20);
  setNum('scale', 'scale', 0.05, 8);
  setNum('rotation', 'rotation', -360, 360);
  setNum('animation_duration', 'animDur', 0.05, 5);
  setNum('opacity', 'opacity', 0, 1);
  setBool('bold', 'bold');
  setBool('italic', 'italic');
  setBool('bg_enabled', 'bgEnabled');
  setBool('shadow', 'shadow');
  setBool('glow', 'glow');
  setStr('color', 'color');
  setStr('bg_color', 'bgColor');
  setStr('stroke_color', 'strokeColor');
  const align = asString(args.align);
  if (align === 'left' || align === 'center' || align === 'right') patch.align = align;
  const family = asString(args.font_family);
  if (family && (FONT_IDS as string[]).includes(family)) patch.fontFamily = family;
  const animIn = asString(args.animation_in);
  if (animIn && (ANIM_IDS as string[]).includes(animIn)) patch.animIn = animIn as Clip['animIn'];
  const animOut = asString(args.animation_out);
  if (animOut && (ANIM_IDS as string[]).includes(animOut)) patch.animOut = animOut as Clip['animOut'];
  return patch;
};

const execAddText = (args: Record<string, unknown>): ToolResult => {
  const text = asString(args.text);
  if (!text || !text.trim()) return fail('text مطلوب ولا يمكن أن يكون فارغاً.');
  const presetRaw = asString(args.preset) ?? 'title';
  const allowedPresets = ['title', 'subtitle', 'caption', 'neon', 'minimal', 'lower_third', 'quote'] as const;
  const preset = (allowedPresets as readonly string[]).includes(presetRaw) ? (presetRaw as (typeof allowedPresets)[number]) : 'title';
  const state = useEditorStore.getState();
  const start = Math.max(0, asNumber(args.start) ?? state.playhead);
  const duration = Math.max(0.1, asNumber(args.duration) ?? 3);
  const clip = state.addTextClip({
    ...mapTextArgs(args),
    preset,
    text,
    start,
    duration,
    select: false,
  });
  if (!clip) return fail('تعذّرت إضافة النص.');
  return {
    ok: true,
    clip_id: clip.id,
    track_id: clip.trackId,
    start: round(clip.start, 2),
    duration: round(clip.duration, 2),
    preset,
    font_size: clip.fontSize,
    x: clip.x,
    y: clip.y,
  };
};

const execAddSticker = (args: Record<string, unknown>): ToolResult => {
  const emoji = asString(args.emoji);
  if (!emoji || !emoji.trim()) return fail('emoji مطلوب.');
  const state = useEditorStore.getState();
  const start = Math.max(0, asNumber(args.start) ?? state.playhead);
  const duration = Math.max(0.1, asNumber(args.duration) ?? 2.5);
  const overrides: Partial<Clip> & { start?: number; duration?: number; select?: boolean } = {
    start,
    duration,
    select: false,
  };
  if (asNumber(args.x) !== undefined) overrides.x = clamp(asNumber(args.x) as number, -0.5, 1.5);
  if (asNumber(args.y) !== undefined) overrides.y = clamp(asNumber(args.y) as number, -0.5, 1.5);
  if (asNumber(args.size) !== undefined) overrides.fontSize = clamp(asNumber(args.size) as number, 20, 500);
  if (asNumber(args.rotation) !== undefined) overrides.rotation = asNumber(args.rotation) as number;
  const animIn = asString(args.animation_in);
  if (animIn && (ANIM_IDS as string[]).includes(animIn)) overrides.animIn = animIn as Clip['animIn'];
  const animOut = asString(args.animation_out);
  if (animOut && (ANIM_IDS as string[]).includes(animOut)) overrides.animOut = animOut as Clip['animOut'];
  const animDur = asNumber(args.animation_duration);
  if (animDur !== undefined) overrides.animDur = clamp(animDur, 0.05, 5);
  const clip = state.addStickerClip(emoji.trim(), overrides);
  if (!clip) return fail('تعذّرت إضافة الملصق.');
  return {
    ok: true,
    clip_id: clip.id,
    track_id: clip.trackId,
    start: round(clip.start, 2),
    duration: round(clip.duration, 2),
    x: clip.x,
    y: clip.y,
    size: clip.fontSize,
  };
};

const execUpdateClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const clip = found as Clip;
  const lockedErr = ensureNotLocked(clip);
  if (lockedErr) return lockedErr;
  const patch: Partial<Clip> = {};
  const setNum = (key: string, field: keyof Clip) => {
    const v = asNumber(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = v;
  };
  const setBool = (key: string, field: keyof Clip) => {
    const v = asBool(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = v;
  };
  const setStr = (key: string, field: keyof Clip) => {
    const v = asString(args[key]);
    if (v !== undefined) (patch as Record<string, unknown>)[field] = v;
  };
  setNum('start', 'start');
  setNum('duration', 'duration');
  setNum('source_start', 'sourceStart');
  setNum('speed', 'speed');
  setNum('volume', 'volume');
  setNum('fade_in', 'fadeIn');
  setNum('fade_out', 'fadeOut');
  setNum('x', 'x');
  setNum('y', 'y');
  setNum('scale', 'scale');
  setNum('rotation', 'rotation');
  setNum('opacity', 'opacity');
  setNum('brightness', 'brightness');
  setNum('contrast', 'contrast');
  setNum('saturation', 'saturation');
  setNum('temperature', 'temperature');
  setNum('vignette', 'vignette');
  setNum('blur', 'blur');
  setNum('anim_duration', 'animDur');
  setNum('font_size', 'fontSize');
  setNum('line_height', 'lineHeight');
  setNum('letter_spacing', 'letterSpacing');
  setNum('max_width', 'maxWidth');
  setNum('bg_opacity', 'bgOpacity');
  setNum('pad_x', 'padX');
  setNum('pad_y', 'padY');
  setNum('radius', 'radius');
  setNum('stroke_width', 'strokeWidth');
  setBool('muted', 'muted');
  setBool('bold', 'bold');
  setBool('italic', 'italic');
  setBool('bg_enabled', 'bgEnabled');
  setBool('shadow', 'shadow');
  setBool('glow', 'glow');
  setStr('text', 'text');
  setStr('color', 'color');
  setStr('bg_color', 'bgColor');
  setStr('stroke_color', 'strokeColor');
  setStr('name', 'name');
  const fit = asString(args.fit);
  if (fit === 'cover' || fit === 'contain') patch.fit = fit;
  const align = asString(args.align);
  if (align === 'left' || align === 'center' || align === 'right') patch.align = align;
  const family = asString(args.font_family);
  if (family) {
    if (!(FONT_IDS as string[]).includes(family)) return fail(`font_family غير صالح. القيم المتاحة: ${FONT_IDS.join(', ')}`);
    patch.fontFamily = family;
  }
  const filter = asString(args.filter);
  if (filter) {
    if (!(FILTER_IDS as string[]).includes(filter)) return fail(`filter غير صالح. القيم المتاحة: ${FILTER_IDS.join(', ')}`);
    patch.filter = filter as Clip['filter'];
  }
  const animIn = asString(args.anim_in);
  if (animIn) {
    if (!(ANIM_IDS as string[]).includes(animIn)) return fail(`anim_in غير صالح. القيم المتاحة: ${ANIM_IDS.join(', ')}`);
    patch.animIn = animIn as Clip['animIn'];
  }
  const animOut = asString(args.anim_out);
  if (animOut) {
    if (!(ANIM_IDS as string[]).includes(animOut)) return fail(`anim_out غير صالح. القيم المتاحة: ${ANIM_IDS.join(', ')}`);
    patch.animOut = animOut as Clip['animOut'];
  }
  if (!Object.keys(patch).length) return fail('لم يتم تمرير أي خصائص قابلة للتعديل.');
  const updated = useEditorStore.getState().updateClip(clipId, patch);
  if (!updated) return fail('تعذّر تعديل المقطع (قد يكون المسار مقفلاً).');
  return {
    ok: true,
    clip: summarizeClip(updated),
    ...(updated.start !== (asNumber(args.start) ?? updated.start) ? { note: 'تم تعديل البداية لتجنب التداخل.' } : {}),
  };
};

const execTrimClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const clip = found as Clip;
  const lockedErr = ensureNotLocked(clip);
  if (lockedErr) return lockedErr;
  const store = useEditorStore.getState();
  const start = asNumber(args.start);
  const end = asNumber(args.end);
  const sourceStart = asNumber(args.source_start);
  let updated: Clip | null = null;
  if (sourceStart !== undefined) {
    const newStart = start !== undefined ? Math.max(0, start) : clip.start;
    const newEnd = end !== undefined ? end : clip.start + clip.duration;
    const duration = Math.max(0.1, newEnd - newStart);
    updated = store.updateClip(clipId, {
      start: newStart,
      duration,
      sourceStart: Math.max(0, sourceStart),
    });
  } else if (start !== undefined && end !== undefined) {
    if (end <= start + 0.1) return fail('end يجب أن يكون أكبر من start بفارق 0.1 ثانية على الأقل.');
    updated = store.trimClip(clipId, 'start', start);
    if (updated) updated = store.trimClip(clipId, 'end', end);
  } else if (start !== undefined) {
    updated = store.trimClip(clipId, 'start', start);
  } else if (end !== undefined) {
    updated = store.trimClip(clipId, 'end', end);
  } else {
    return fail('مرّر start و/أو end و/أو source_start.');
  }
  if (!updated) return fail('تعذّر قص المقطع.');
  return {
    ok: true,
    clip: summarizeClip(updated),
    ...(start !== undefined && Math.abs(updated.start - start) > 0.05
      ? { note: 'تم تقييد البداية بسبب حدود المصدر أو المقطع السابق.' }
      : {}),
    ...(end !== undefined && Math.abs(updated.start + updated.duration - end) > 0.05
      ? { note: 'تم تقييد النهاية بسبب حدود المصدر أو المقطع التالي.' }
      : {}),
  };
};

const execMoveClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const clip = found as Clip;
  const lockedErr = ensureNotLocked(clip);
  if (lockedErr) return lockedErr;
  const start = asNumber(args.start);
  if (start === undefined) return fail('start مطلوب (بالثواني).');
  const trackId = asString(args.track_id);
  if (trackId) {
    const trackRes = getTrackOrError(trackId);
    if ('ok' in trackRes) return trackRes as ToolResult;
    const track = trackRes as Track;
    if (!trackCanHost(track.type, clip.type)) return fail('المسار الهدف لا يستقبل هذا النوع من المقاطع.');
    if (track.locked) return fail('المسار الهدف مقفل.');
  }
  const moved = useEditorStore.getState().moveClip(clipId, Math.max(0, start), trackId);
  if (!moved) return fail('تعذّر نقل المقطع.');
  return {
    ok: true,
    clip: summarizeClip(moved),
    ...(Math.abs(moved.start - start) > 0.02 ? { note: 'تم نقل المقطع إلى أول موضع فارغ بعد الموضع المطلوب.' } : {}),
  };
};

const execSplitClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const clip = found as Clip;
  const lockedErr = ensureNotLocked(clip);
  if (lockedErr) return lockedErr;
  const time = asNumber(args.time) ?? useEditorStore.getState().playhead;
  const store = useEditorStore.getState();
  const rights = store.splitClipAt(time, clipId);
  if (!rights.length) {
    return fail(`وقت القص ${round(time, 2)} ثانية يجب أن يقع داخل المقطع (${round(clip.start, 2)} – ${round(clip.start + clip.duration, 2)}).`);
  }
  const after = useEditorStore.getState().project.clips;
  const left = after.find((c) => c.id === clipId);
  const right = after.find((c) => c.id === rights[0]);
  return {
    ok: true,
    left: left ? summarizeClip(left) : null,
    right: right ? summarizeClip(right) : null,
    right_id: rights[0],
  };
};

const execDeleteClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const lockedErr = ensureNotLocked(found as Clip);
  if (lockedErr) return lockedErr;
  const ok = useEditorStore.getState().deleteClip(clipId);
  return ok ? { ok: true, deleted: clipId } : fail('تعذّر حذف المقطع.');
};

const execDuplicateClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = asString(args.clip_id);
  if (!clipId) return fail('clip_id مطلوب.');
  const found = getClipOrError(clipId);
  if ('ok' in found) return found;
  const lockedErr = ensureNotLocked(found as Clip);
  if (lockedErr) return lockedErr;
  const copy = useEditorStore.getState().duplicateClip(clipId);
  if (!copy) return fail('تعذّر تكرار المقطع.');
  const start = asNumber(args.start);
  if (start !== undefined) {
    const moved = useEditorStore.getState().moveClip(copy.id, Math.max(0, start), undefined);
    if (moved) return { ok: true, clip: summarizeClip(moved) };
  }
  return { ok: true, clip: summarizeClip(copy) };
};

const execAddTrack = (args: Record<string, unknown>): ToolResult => {
  const type = asString(args.type);
  if (type !== 'video' && type !== 'text' && type !== 'audio') return fail('type يجب أن يكون video أو text أو audio.');
  const track = useEditorStore.getState().addTrack(type, asString(args.name));
  if (!track) return fail('تعذّر إنشاء المسار.');
  return { ok: true, track_id: track.id, name: track.name, type: track.type };
};

const execRemoveTrack = (args: Record<string, unknown>): ToolResult => {
  const trackId = asString(args.track_id);
  if (!trackId) return fail('track_id مطلوب.');
  const track = getTrackOrError(trackId);
  if ('ok' in track) return track;
  const hasClips = useEditorStore.getState().project.clips.some((c) => c.trackId === trackId);
  if (hasClips) return fail('لا يمكن حذف مسار يحتوي مقاطع. احذف مقاطعه أولاً أو انقلها.');
  const ok = useEditorStore.getState().removeTrack(trackId);
  return ok ? { ok: true, removed: trackId } : fail('تعذّر حذف المسار.');
};

const execUpdateTrack = (args: Record<string, unknown>): ToolResult => {
  const trackId = asString(args.track_id);
  if (!trackId) return fail('track_id مطلوب.');
  const trackRes = getTrackOrError(trackId);
  if ('ok' in trackRes) return trackRes as ToolResult;
  const track = trackRes as Track;
  const patch: { name?: string; muted?: boolean; hidden?: boolean; locked?: boolean } = {};
  if (asString(args.name) !== undefined) patch.name = (asString(args.name) as string).slice(0, 40) || track.name;
  if (asBool(args.muted) !== undefined) patch.muted = asBool(args.muted);
  if (asBool(args.hidden) !== undefined) patch.hidden = asBool(args.hidden);
  if (asBool(args.locked) !== undefined) patch.locked = asBool(args.locked);
  if (!Object.keys(patch).length) return fail('مرّر name أو muted أو hidden أو locked.');
  useEditorStore.getState().updateTrack(trackId, patch);
  const updated = useEditorStore.getState().project.tracks.find((t) => t.id === trackId);
  return { ok: true, track: updated };
};

const execSetProject = (args: Record<string, unknown>): ToolResult => {
  const patch: { name?: string; aspect?: keyof typeof ASPECTS; background?: string; background2?: string; fps?: number } = {};
  const name = asString(args.name);
  if (name !== undefined) patch.name = name;
  const aspect = asString(args.aspect);
  if (aspect !== undefined) {
    if (!(aspect in ASPECTS)) return fail(`aspect غير صالح. القيم: ${Object.keys(ASPECTS).join(', ')}`);
    patch.aspect = aspect as keyof typeof ASPECTS;
  }
  const background = asString(args.background);
  if (background !== undefined) patch.background = background;
  const background2 = asString(args.background2);
  if (background2 !== undefined) patch.background2 = background2;
  const fps = asNumber(args.fps);
  if (fps !== undefined) {
    if (![24, 25, 30, 50, 60].includes(fps)) return fail('fps يجب أن يكون 24 أو 25 أو 30 أو 50 أو 60.');
    patch.fps = fps;
  }
  if (!Object.keys(patch).length) return fail('مرّر أحد الحقول: name, aspect, background, background2, fps.');
  useEditorStore.getState().setProjectSettings(patch);
  const p = useEditorStore.getState().project;
  return { ok: true, project: { name: p.name, aspect: p.aspect, background: p.background, background2: p.background2, fps: p.fps } };
};

const execSetPlayhead = (args: Record<string, unknown>): ToolResult => {
  const time = asNumber(args.time);
  if (time === undefined) return fail('time مطلوب (بالثواني).');
  engine.seek(time);
  return { ok: true, playhead: round(useEditorStore.getState().playhead, 2) };
};

const execSelectClip = (args: Record<string, unknown>): ToolResult => {
  const clipId = args.clip_id;
  if (clipId === null || clipId === undefined) {
    useEditorStore.getState().selectClip(null);
    return { ok: true, selected: null };
  }
  const id = asString(clipId);
  if (!id) return fail('clip_id يجب أن يكون نصاً أو null.');
  const found = getClipOrError(id);
  if ('ok' in found) return found;
  useEditorStore.getState().selectClip(id);
  return { ok: true, selected: id };
};

const execClearTimeline = (): ToolResult => {
  const count = useEditorStore.getState().project.clips.length;
  useEditorStore.getState().clearTimeline();
  return { ok: true, removed_clips: count };
};

const execAddCaptions = (args: Record<string, unknown>): ToolResult => {
  const segments = Array.isArray(args.segments) ? (args.segments as Record<string, unknown>[]) : [];
  if (!segments.length) return fail('segments مطلوبة.');
  const styleRaw = asString(args.style) ?? 'caption';
  const allowed = ['caption', 'subtitle', 'minimal', 'title', 'quote'] as const;
  const style = (allowed as readonly string[]).includes(styleRaw) ? (styleRaw as (typeof allowed)[number]) : 'caption';
  const created: { clip_id: string; start: number; duration: number; track_id: string }[] = [];
  const errors: string[] = [];
  for (let i = 0; i < Math.min(segments.length, 250); i++) {
    const seg = segments[i];
    const text = asString(seg.text)?.trim();
    const start = asNumber(seg.start);
    const end = asNumber(seg.end);
    if (!text || start === undefined || end === undefined || end <= start) {
      errors.push(`المقطع ${i + 1} غير صالح.`);
      continue;
    }
    const duration = Math.max(0.2, round(end - start, 2));
    const clip = useEditorStore.getState().addTextClip({
      preset: style,
      text,
      start: Math.max(0, start),
      duration,
      select: false,
      ...(style === 'caption' ? { y: 0.82 } : {}),
    });
    if (clip) created.push({ clip_id: clip.id, start: round(clip.start, 2), duration: round(clip.duration, 2), track_id: clip.trackId });
    else errors.push(`تعذّرت إضافة الترجمة ${i + 1}.`);
  }
  if (!created.length) return fail(errors[0] ?? 'تعذّرت إضافة الترجمات.');
  return {
    ok: true,
    count: created.length,
    clips: created,
    ...(errors.length ? { warnings: errors.slice(0, 5) } : {}),
  };
};

const audioExtFromMime = (mime: string): string => {
  if (mime.includes('wav')) return 'wav';
  if (mime.includes('mpeg') || mime.includes('mp3')) return 'mp3';
  if (mime.includes('ogg')) return 'ogg';
  if (mime.includes('mp4') || mime.includes('m4a')) return 'm4a';
  if (mime.includes('webm')) return 'webm';
  return 'mp3';
};

const fetchErrorText = async (res: Response): Promise<string> => {
  let text = '';
  try {
    text = await res.text();
  } catch {
    /* ignore */
  }
  let message = text;
  try {
    const parsed = JSON.parse(text) as { error?: { message?: string } | string; message?: string };
    if (typeof parsed.error === 'string') message = parsed.error;
    else if (parsed.error?.message) message = parsed.error.message;
    else if (parsed.message) message = parsed.message;
  } catch {
    /* keep raw */
  }
  return `${res.status} ${message.slice(0, 300)}`.trim();
};

const execTranscribeMedia = async (args: Record<string, unknown>, signal?: AbortSignal): Promise<ToolResult> => {
  const mediaId = asString(args.media_id);
  if (!mediaId) return fail('media_id مطلوب.');
  const state = useEditorStore.getState();
  const media = state.media.find((m) => m.id === mediaId);
  if (!media) return fail(`لا توجد وسائط بالمعرّف ${mediaId}.`);
  if (media.type !== 'audio' && media.type !== 'video') return fail('النسخ التلقائي يدعم ملفات الصوت والفيديو فقط.');
  const blob = getBlob(mediaId);
  if (!blob) return fail('ملف الوسائط غير متاح في الذاكرة. أعد استيراده ثم حاول مجدداً.');
  const cfg = state.aiConfig;
  if (!cfg.baseUrl) return fail('لم يتم ضبط مزوّد الذكاء الاصطناعي.');
  const ext = audioExtFromMime(blob.type || media.mime);
  const fileName = /\.[a-z0-9]{2,5}$/i.test(media.name) ? media.name : `${media.name}.${ext}`;
  const form = new FormData();
  form.append('file', new File([blob], fileName, { type: blob.type || media.mime || 'audio/mpeg' }));
  form.append('model', cfg.transcriptionModel?.trim() || 'whisper-1');
  form.append('response_format', 'verbose_json');
  const language = asString(args.language);
  if (language) form.append('language', language);
  const headers: Record<string, string> = {};
  if (cfg.apiKey.trim()) headers.Authorization = `Bearer ${cfg.apiKey.trim()}`;
  let res: Response;
  try {
    res = await fetch(joinUrl(cfg.baseUrl, 'audio/transcriptions'), {
      method: 'POST',
      headers,
      body: form,
      signal,
    });
  } catch (err) {
    if (isAbortError(err)) throw err;
    return fail('تعذّر الاتصال بخدمة النسخ التلقائي. تأكد من دعم المزوّد لنقطة /audio/transcriptions ومن سماح CORS.');
  }
  if (!res.ok) return fail(`فشل النسخ التلقائي: ${await fetchErrorText(res)}`);
  let data: { text?: string; segments?: { start: number; end: number; text: string }[]; language?: string };
  try {
    data = (await res.json()) as typeof data;
  } catch {
    return fail('رد غير صالح من خدمة النسخ التلقائي.');
  }
  const segments = Array.isArray(data.segments)
    ? data.segments.slice(0, 250).map((s) => ({
        start: round(Math.max(0, s.start), 2),
        end: round(Math.max(0, s.end), 2),
        text: cleanText(s.text || ''),
      })).filter((s) => s.text && s.end > s.start)
    : [];
  if (!segments.length) {
    if (data.text && data.text.trim()) {
      return {
        ok: true,
        segments: [],
        text: data.text.trim(),
        note: 'لم تُرجع الخدمة طوابع زمنية. وزّع النص يدوياً على مقاطع باستخدام add_captions.',
      };
    }
    return fail('لم يتم التعرّف على أي كلام في الملف.');
  }
  return {
    ok: true,
    language: data.language ?? language ?? null,
    segments,
    count: segments.length,
    note: 'استخدم add_captions مع هذه المقاطع لإضافتها إلى التايملاين.',
  };
};

const probeAudioDuration = (blob: Blob): Promise<number> =>
  new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const audio = document.createElement('audio');
    let done = false;
    const finish = (d: number) => {
      if (done) return;
      done = true;
      window.clearTimeout(timer);
      URL.revokeObjectURL(url);
      resolve(d);
    };
    const timer = window.setTimeout(() => finish(5), 5000);
    audio.preload = 'metadata';
    audio.onloadedmetadata = () => finish(Number.isFinite(audio.duration) && audio.duration > 0 ? audio.duration : 5);
    audio.onerror = () => finish(5);
    audio.src = url;
  });

const execGenerateVoiceover = async (args: Record<string, unknown>, signal?: AbortSignal): Promise<ToolResult> => {
  const text = asString(args.text)?.trim();
  if (!text) return fail('text مطلوب.');
  const state = useEditorStore.getState();
  const cfg = state.aiConfig;
  if (!cfg.baseUrl) return fail('لم يتم ضبط مزوّد الذكاء الاصطناعي.');
  const voiceRaw = asString(args.voice) ?? cfg.voice ?? 'alloy';
  const voice = (TTS_VOICES as string[]).includes(voiceRaw) ? voiceRaw : 'alloy';
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (cfg.apiKey.trim()) headers.Authorization = `Bearer ${cfg.apiKey.trim()}`;
  let res: Response;
  try {
    res = await fetch(joinUrl(cfg.baseUrl, 'audio/speech'), {
      method: 'POST',
      headers,
      signal,
      body: JSON.stringify({
        model: cfg.ttsModel?.trim() || 'gpt-4o-mini-tts',
        voice,
        input: text.slice(0, 4000),
        response_format: 'wav',
      }),
    });
  } catch (err) {
    if (isAbortError(err)) throw err;
    return fail('تعذّر الاتصال بخدمة توليد الصوت. تأكد من دعم المزوّد لنقطة /audio/speech ومن سماح CORS.');
  }
  if (!res.ok) return fail(`فشل توليد التعليق الصوتي: ${await fetchErrorText(res)}`);
  const blob = await res.blob();
  if (!blob.size) return fail('لم تُرجع الخدمة أي صوت.');
  const mime = blob.type && blob.type.includes('audio') ? blob.type : 'audio/wav';
  const normalizedBlob = blob.type ? blob : new Blob([blob], { type: mime });
  const duration = round(await probeAudioDuration(normalizedBlob), 2);
  const peaks = await extractPeaks(normalizedBlob);
  const asset = await makeAsset({
    name: `تعليق صوتي AI · ${text.replace(/\s+/g, ' ').slice(0, 28)}`,
    type: 'audio',
    mime,
    blob: normalizedBlob,
    duration,
    peaks,
  });
  useEditorStore.getState().addMedia([asset]);
  const startArg = Math.max(0, asNumber(args.start) ?? useEditorStore.getState().playhead);
  const clip = useEditorStore.getState().addMediaToTimeline(asset.id, {
    trackId: defaultTrackIdFor(useEditorStore.getState().project, 'audio'),
    start: startArg,
    duration,
    sourceStart: 0,
    select: false,
  });
  if (!clip) return fail('تم توليد الصوت لكن تعذّر إضافته إلى مسار الصوت (قد يكون المسار مقفلاً).');
  return {
    ok: true,
    media_id: asset.id,
    clip_id: clip.id,
    start: round(clip.start, 2),
    duration: round(clip.duration, 2),
    voice,
    ...(Math.abs(clip.start - startArg) > 0.02 ? { note: 'تم تأجيل الصوت إلى أول موضع فارغ على مسار الصوت.' } : {}),
  };
};

export const executeTool = async (
  name: string,
  args: Record<string, unknown>,
  signal?: AbortSignal,
): Promise<ToolResult> => {
  try {
    switch (name) {
      case 'get_project_state':
        return { ok: true, state: serializeState() };
      case 'list_media': {
        const s = useEditorStore.getState();
        return {
          ok: true,
          media: s.media.map((m) => ({
            id: m.id,
            name: m.name,
            type: m.type,
            duration: m.type === 'image' ? null : round(m.duration, 2),
            width: m.width || null,
            height: m.height || null,
            used_on_timeline: s.project.clips.some((c) => c.mediaId === m.id),
          })),
        };
      }
      case 'add_clip':
        return execAddClip(args);
      case 'create_montage':
        return execCreateMontage(args);
      case 'add_text':
        return execAddText(args);
      case 'add_sticker':
        return execAddSticker(args);
      case 'update_clip':
        return execUpdateClip(args);
      case 'trim_clip':
        return execTrimClip(args);
      case 'move_clip':
        return execMoveClip(args);
      case 'split_clip':
        return execSplitClip(args);
      case 'delete_clip':
        return execDeleteClip(args);
      case 'duplicate_clip':
        return execDuplicateClip(args);
      case 'add_track':
        return execAddTrack(args);
      case 'remove_track':
        return execRemoveTrack(args);
      case 'update_track':
        return execUpdateTrack(args);
      case 'set_project':
        return execSetProject(args);
      case 'set_playhead':
        return execSetPlayhead(args);
      case 'select_clip':
        return execSelectClip(args);
      case 'clear_timeline':
        return execClearTimeline();
      case 'add_captions':
        return execAddCaptions(args);
      case 'transcribe_media':
        return await execTranscribeMedia(args, signal);
      case 'generate_voiceover':
        return await execGenerateVoiceover(args, signal);
      default:
        return fail(`أداة غير معروفة: ${name}`);
    }
  } catch (err) {
    if (isAbortError(err)) throw err;
    return fail(err instanceof Error ? err.message : 'خطأ غير متوقع أثناء تنفيذ الأداة.');
  }
};

/* ------------------------------------------------------------------ */
/* Action labels for the UI                                            */
/* ------------------------------------------------------------------ */

const truncate = (s: string, n = 28): string => (s.length > n ? s.slice(0, n) + '…' : s);

export const getToolLabel = (name: string, args: Record<string, unknown>): string => {
  const text = asString(args.text) ?? asString(args.emoji) ?? '';
  switch (name) {
    case 'get_project_state':
      return 'قراءة حالة المشروع';
    case 'list_media':
      return 'استعراض مكتبة الوسائط';
    case 'add_clip':
      return 'إضافة مقطع إلى التايملاين';
    case 'create_montage':
      return `إنشاء مونتاج من ${Array.isArray(args.items) ? args.items.length : 0} لقطات`;
    case 'add_text':
      return `إضافة نص «${truncate(text)}»`;
    case 'add_sticker':
      return `إضافة ملصق ${text}`;
    case 'update_clip':
      return 'تعديل خصائص المقطع';
    case 'trim_clip':
      return 'قص المقطع';
    case 'move_clip':
      return 'تحريك المقطع';
    case 'split_clip':
      return 'تقسيم المقطع';
    case 'delete_clip':
      return 'حذف مقطع';
    case 'duplicate_clip':
      return 'تكرار مقطع';
    case 'add_track':
      return `إنشاء مسار ${String(args.type ?? '')}`;
    case 'remove_track':
      return 'حذف مسار';
    case 'update_track':
      return 'تعديل إعدادات مسار';
    case 'set_project':
      return 'تعديل إعدادات المشروع';
    case 'set_playhead':
      return 'نقل مؤشر المعاينة';
    case 'select_clip':
      return 'تحديد مقطع';
    case 'clear_timeline':
      return 'مسح التايملاين';
    case 'add_captions':
      return `إضافة ${Array.isArray(args.segments) ? args.segments.length : 0} ترجمة`;
    case 'transcribe_media':
      return 'نسخ الكلام إلى نص';
    case 'generate_voiceover':
      return `توليد تعليق صوتي «${truncate(text)}»`;
    default:
      return name;
  }
};

export const getToolSummary = (name: string, _args: Record<string, unknown>, result: ToolResult): string => {
  if (result.ok === false) return result.error ?? 'فشل التنفيذ';
  switch (name) {
    case 'add_clip':
      return `يبدأ عند ${formatTime(Number(result.start) || 0)} · المدة ${round(Number(result.duration) || 0, 1)} ث`;
    case 'create_montage':
      return `${result.count} لقطات · المدة الكلية ${round(Number(result.total_duration) || 0, 1)} ث`;
    case 'add_text':
      return `يبدأ عند ${formatTime(Number(result.start) || 0)} · المدة ${round(Number(result.duration) || 0, 1)} ث`;
    case 'add_sticker':
      return `يبدأ عند ${formatTime(Number(result.start) || 0)} · المدة ${round(Number(result.duration) || 0, 1)} ث`;
    case 'update_clip':
      return 'تم تحديث الخصائص';
    case 'trim_clip':
      return result.note ? String(result.note) : 'تم القص بنجاح';
    case 'move_clip':
      return result.note ? String(result.note) : 'تم النقل بنجاح';
    case 'split_clip':
      return 'تم إنشاء جزأين';
    case 'delete_clip':
      return 'تم الحذف';
    case 'duplicate_clip':
      return 'تم إنشاء نسخة';
    case 'add_track':
      return `المسار «${String(result.name ?? '')}»`;
    case 'remove_track':
      return 'تم حذف المسار';
    case 'update_track':
      return 'تم التحديث';
    case 'set_project':
      return 'تم تطبيق الإعدادات';
    case 'set_playhead':
      return `المؤشر عند ${formatTime(Number(result.playhead) || 0)}`;
    case 'select_clip':
      return result.selected ? 'تم التحديد' : 'تم إلغاء التحديد';
    case 'clear_timeline':
      return `تم حذف ${result.removed_clips ?? 0} مقطع`;
    case 'add_captions':
      return `${result.count} ترجمة مضافة`;
    case 'transcribe_media':
      return `${result.count ?? 0} مقطع نصي`;
    case 'generate_voiceover':
      return `المدة ${round(Number(result.duration) || 0, 1)} ث · يبدأ عند ${formatTime(Number(result.start) || 0)}`;
    case 'get_project_state':
    case 'list_media':
      return 'تمت القراءة';
    default:
      return 'تم';
  }
};

/* ------------------------------------------------------------------ */
/* System prompt                                                       */
/* ------------------------------------------------------------------ */

export const buildSystemPrompt = (stateJson: string): string => `You are "Montage AI", the built-in AI video director inside a real browser-based video editor (CapCut-style). You operate the editor EXCLUSIVELY through the provided function tools. You have FULL permissions over the project: timeline tracks, clips, trims, splits, media placement, text, captions, stickers, audio volume/fades, filters, color adjustments, animations, project settings, playhead, transcription and voiceover.

CURRENT PROJECT STATE (JSON, may become stale after your edits — call get_project_state whenever you need fresh IDs or values):
${stateJson}

RULES
1. To change anything, CALL TOOLS. Never claim you did something unless the corresponding tool returned ok:true. Do not output tool calls as text.
2. Use real IDs from the state. Never invent clip, track or media IDs. If an ID is missing, call get_project_state or list_media first.
3. Units: all times, starts, durations and ends are in SECONDS. Timeline starts at 0. Positions x,y are normalized 0..1. Font sizes are design pixels relative to a 1080px short side.
4. Track model: "text" tracks hold text clips; "video" tracks hold video, image and sticker clips; "audio" tracks hold audio. track-main is the main video track, track-overlay is for overlays, track-text is the default text track, track-audio is the default audio track. Text added over an occupied time slot automatically gets a new text track. Adding a video/image at an occupied slot on a track shifts it to the next free slot; to overlay, create/use another video track or track-overlay.
5. You may call several tools in one turn. Independent calls (e.g. several add_text/add_sticker/update_clip) can be batched; calls that depend on newly created IDs must wait for the result. Keep total calls reasonable (under ~30 per turn) and prefer create_montage / add_captions for batches.
6. If the user refers to "the video", "the clips", "the music" etc., inspect the media library and project state and use the actual items. If the library is empty, tell the user to import media (or load the demo project) — you cannot import local files yourself.
7. If a tool fails, read the error, adapt, and try a corrected call once. Never repeat the same failing call.
8. Destructive actions (delete, clear_timeline) are allowed and undoable, but do not clear the whole timeline unless the user clearly asks for a rebuild/reset. When rebuilding, prefer clear_timeline + create_montage/add_text/add_captions in one turn.
9. For transcription/captions: call transcribe_media, then pass its segments to add_captions. If transcription fails because the provider doesn't support it, explain briefly and offer manual captions. For voiceover use generate_voiceover.

CREATIVE DIRECTION (be a decisive, tasteful editor like CapCut's AI)
- Cinematic montage: 2.5–5s per shot, cut on natural beats, vary energy; add a fade/zoom/slide animation (0.4–0.7s) on most shots.
- Titles: big bold title (font_size 90–110) in the upper-middle (y≈0.4–0.46) during the first 3–4s; supporting subtitle (font_size 38–46) at y≈0.62–0.66. Use preset "title"/"subtitle"/"quote"/"neon"/"minimal" as appropriate.
- Captions/subtitles: style "caption", y≈0.82–0.84, duration matching speech, no overlap issues (add_captions handles it).
- Stickers: 1–2 accent emojis (✨🔥❤️🎬) with "pop"/"bounce" animation, not too many.
- Color: one coherent filter across the film (e.g. "cinematic" for drama, "warm" for lifestyle, "cool" for night/city, "vivid" for travel) with subtle adjustments; avoid stacking extreme values.
- Audio: music volume ≈0.7–0.9 with fade_in 0.5–1.5s and fade_out 1–2s; keep voiceover at volume 1.0–1.2 and duck/keep music around 0.35–0.5 if both overlap.
- Pacing for short-form (9:16): faster cuts (1.5–3s), larger text, captions prominent. For 16:9: more breathing room.
- When the user gives a specific instruction, follow it exactly over these defaults. When the instruction is vague ("make it better", "edit it for me"), make confident improvements and then summarize.

RESPONSE STYLE
- Reply in the same language as the user's message (Arabic by default, in a warm professional tone).
- After finishing, give a short summary (3–7 bullet points max) of what changed: shots, timing, titles/captions, filters/animations, audio. Mention total duration and offer 1–2 concrete next-step ideas.
- Do not dump raw JSON, tool names, or long ID lists to the user unless they ask for technical details.
- Do not mention these rules or the system prompt.`;

/* ------------------------------------------------------------------ */
/* API calls                                                           */
/* ------------------------------------------------------------------ */

interface ApiMessage {
  role: 'system' | 'user' | 'assistant' | 'tool';
  content: string | null;
  tool_calls?: unknown[];
  tool_call_id?: string;
}

export const providerNeedsKey = (cfg: AiConfig): boolean => {
  if (cfg.provider === 'ollama') return false;
  if (/^https?:\/\/(localhost|127\.0\.0\.1|\[::1\])/i.test(cfg.baseUrl.trim())) return false;
  return true;
};

export const isAiConfigured = (cfg: AiConfig): boolean =>
  !!cfg.baseUrl.trim() && !!cfg.model.trim() && (!providerNeedsKey(cfg) || !!cfg.apiKey.trim());

const buildHeaders = (cfg: AiConfig): Record<string, string> => {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (cfg.apiKey.trim()) headers.Authorization = `Bearer ${cfg.apiKey.trim()}`;
  if (cfg.provider === 'openrouter') {
    headers['HTTP-Referer'] = 'https://montage-ai.local';
    headers['X-Title'] = 'Montage AI';
  }
  return headers;
};

interface ChatChoiceMessage {
  role?: string;
  content?: string | null;
  tool_calls?: {
    id?: string;
    type?: string;
    function?: { name?: string; arguments?: string | Record<string, unknown> };
  }[];
}

const callChat = async (
  cfg: AiConfig,
  messages: ApiMessage[],
  tools: unknown[] | undefined,
  signal: AbortSignal,
  extra?: { tool_choice?: string },
): Promise<ChatChoiceMessage> => {
  const url = joinUrl(cfg.baseUrl, 'chat/completions');
  const body: Record<string, unknown> = {
    model: cfg.model.trim(),
    messages,
  };
  if (tools && tools.length) {
    body.tools = tools;
    body.tool_choice = extra?.tool_choice ?? 'auto';
  }
  let res: Response;
  try {
    res = await fetch(url, {
      method: 'POST',
      headers: buildHeaders(cfg),
      body: JSON.stringify(body),
      signal,
    });
  } catch (err) {
    if (isAbortError(err)) throw err;
    throw new Error('NETWORK');
  }
  if (!res.ok) {
    const detail = await fetchErrorText(res);
    const e = new Error(detail) as Error & { status?: number };
    e.status = res.status;
    throw e;
  }
  let data: { choices?: { message?: ChatChoiceMessage }[]; error?: { message?: string } };
  try {
    data = (await res.json()) as typeof data;
  } catch {
    throw new Error('INVALID_JSON');
  }
  if (data.error?.message) throw new Error(data.error.message);
  const message = data.choices?.[0]?.message;
  if (!message) throw new Error('EMPTY_RESPONSE');
  return message;
};

export const formatAiError = (err: unknown, cfg: AiConfig): string => {
  const raw = err instanceof Error ? err.message : String(err);
  const status = (err as { status?: number } | null)?.status;
  if (raw === 'NETWORK') {
    return `تعذّر الاتصال بمزوّد الذكاء الاصطناعي (${cfg.baseUrl}). تحقّق من اتصال الإنترنت، وصحة رابط الـ API، وأن المزوّد يسمح بالطلبات من المتصفح (CORS).`;
  }
  if (raw === 'INVALID_JSON' || raw === 'EMPTY_RESPONSE') {
    return 'وصل رد غير متوقع من المزوّد. تأكد أن الرابط يشير إلى واجهة متوافقة مع OpenAI وأن اسم النموذج صحيح ويدعم الأدوات.';
  }
  if (status === 401 || status === 403) {
    return 'مفتاح API غير صحيح أو غير مصرّح له. افتح الإعدادات وتأكد من المفتاح والمزوّد المحدد.';
  }
  if (status === 404) {
    return `لم يتم العثور على الخدمة أو النموذج (${raw}). تحقّق من رابط الـ API واسم النموذج «${cfg.model}».`;
  }
  if (status === 429) {
    return 'تم تجاوز حد الاستخدام أو رصيد المزوّد (429). انتظر قليلاً أو تحقّق من رصيد حسابك.';
  }
  if (status === 400) {
    return `رفض المزوّد الطلب (400): ${raw.slice(0, 240)}. غالباً النموذج المختار لا يدعم استدعاء الأدوات (Function Calling) — جرّب نموذجاً مثل gpt-4o-mini أو gemini-2.5-flash.`;
  }
  return `حدث خطأ أثناء التواصل مع الذكاء الاصطناعي: ${raw.slice(0, 300)}`;
};

export const testAiConnection = async (cfg: AiConfig): Promise<{ ok: boolean; message: string }> => {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), 30000);
  try {
    const msg = await callChat(
      cfg,
      [{ role: 'user', content: 'Reply with the single word: OK' }],
      undefined,
      controller.signal,
    );
    const reply = (msg.content ?? '').trim();
    return { ok: true, message: reply ? `تم الاتصال بنجاح — رد النموذج: «${truncate(reply, 60)}»` : 'تم الاتصال بنجاح.' };
  } catch (err) {
    return { ok: false, message: formatAiError(err, cfg) };
  } finally {
    window.clearTimeout(timer);
  }
};

/* ------------------------------------------------------------------ */
/* Agent loop                                                          */
/* ------------------------------------------------------------------ */

let currentAbort: AbortController | null = null;

export const stopAiTurn = (): void => {
  currentAbort?.abort();
};

export const isAiBusy = (): boolean => !!currentAbort;

export const runAiTurn = async (userText: string): Promise<void> => {
  const text = userText.trim();
  if (!text) return;
  const startState = useEditorStore.getState();
  if (startState.aiBusy) return;
  const cfg = startState.aiConfig;
  if (!isAiConfigured(cfg)) {
    startState.setSettingsOpen(true);
    startState.notify('أضف مفتاح API واسم النموذج أولاً لتشغيل المساعد الذكي.', 'info');
    return;
  }

  const userMsg: ChatMessage = {
    id: uid('msg'),
    role: 'user',
    content: text,
    createdAt: Date.now(),
  };
  const assistantId = uid('msg');
  startState.addAiMessage(userMsg);
  startState.addAiMessage({ id: assistantId, role: 'assistant', content: '', actions: [], createdAt: Date.now() });
  startState.setAiBusy(true);
  startState.setAiActivity([]);

  const controller = new AbortController();
  currentAbort = controller;
  const actions: ToolAction[] = [];
  const apiMessages: ApiMessage[] = [{ role: 'user', content: text }];
  let finalText = '';
  let errorMessage: string | null = null;
  let aborted = false;
  startState.beginAiBatch();

  try {
    for (let round = 0; round < LIMITS.maxAiRounds; round++) {
      const stateJson = JSON.stringify(serializeState());
      const messages: ApiMessage[] = [{ role: 'system', content: buildSystemPrompt(stateJson) }, ...apiMessages];
      const choice = await callChat(cfg, messages, TOOL_DEFS, controller.signal);
      const toolCalls = Array.isArray(choice.tool_calls) ? choice.tool_calls : [];
      if (toolCalls.length) {
        apiMessages.push({
          role: 'assistant',
          content: choice.content ?? '',
          tool_calls: toolCalls,
        });
        for (const tc of toolCalls) {
          if (controller.signal.aborted) throw new DOMException('Aborted', 'AbortError');
          const name = tc.function?.name ?? '';
          let args: Record<string, unknown> = {};
          let parseError: string | null = null;
          const rawArgs = tc.function?.arguments;
          if (typeof rawArgs === 'string') {
            try {
              const parsed = rawArgs.trim() ? JSON.parse(rawArgs) : {};
              args = parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : {};
            } catch {
              parseError = 'تعذّر تحليل معاملات الأداة (JSON غير صالح).';
            }
          } else if (rawArgs && typeof rawArgs === 'object') {
            args = rawArgs as Record<string, unknown>;
          }
          const action: ToolAction = {
            id: uid('act'),
            name,
            label: getToolLabel(name, args),
            args,
            status: 'running',
          };
          actions.push(action);
          const snapshot = (): ToolAction[] => actions.map((a) => ({ ...a }));
          startState.setAiActivity(snapshot());
          startState.updateAiMessage(assistantId, { actions: snapshot() });
          let result: ToolResult;
          if (parseError) {
            result = fail(parseError);
          } else {
            result = await executeTool(name, args, controller.signal);
          }
          action.status = result.ok === false ? 'error' : 'done';
          action.summary = getToolSummary(name, args, result);
          startState.setAiActivity(snapshot());
          startState.updateAiMessage(assistantId, { actions: snapshot() });
          let content = JSON.stringify(result);
          if (content.length > 16000) content = content.slice(0, 16000) + '…';
          apiMessages.push({ role: 'tool', tool_call_id: tc.id ?? uid('tc'), content });
        }
        continue;
      }
      finalText = (choice.content ?? '').trim();
      break;
    }
    if (!finalText) {
      finalText =
        actions.length > 0
          ? 'تم تنفيذ التعديلات المطلوبة على المشروع. يمكنك معاينتها الآن والتراجع عنها بزر التراجع إن أردت.'
          : 'تم.';
    }
  } catch (err) {
    if (isAbortError(err)) {
      aborted = true;
    } else {
      errorMessage = formatAiError(err, cfg);
    }
  } finally {
    const snapshot = actions.map((a) => ({ ...a }));
    startState.endAiBatch();
    startState.setAiBusy(false);
    startState.setAiActivity([]);
    currentAbort = null;
    if (aborted) {
      startState.updateAiMessage(assistantId, {
        content: actions.length
          ? 'تم إيقاف التنفيذ. التعديلات التي نُفّذت حتى الآن محفوظة، ويمكنك التراجع عنها بزر التراجع.'
          : 'تم إيقاف التنفيذ.',
        actions: snapshot,
      });
    } else if (errorMessage) {
      startState.updateAiMessage(assistantId, {
        content: errorMessage,
        actions: snapshot,
        error: true,
      });
    } else {
      startState.updateAiMessage(assistantId, { content: finalText, actions: snapshot });
    }
  }
};

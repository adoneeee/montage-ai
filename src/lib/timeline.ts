import type { Clip, ClipType, Keyframe, MediaAsset, Project, Track, TrackType } from '../types';
import { LIMITS } from './constants';
import { clamp, round, uid } from './utils';

export const CLIP_DEFAULTS: Omit<Clip, 'id' | 'trackId' | 'type'> = {
  name: 'مقطع',
  start: 0,
  duration: 4,
  sourceStart: 0,
  speed: 1,

  x: 0.5,
  y: 0.5,
  scale: 1,
  rotation: 0,
  opacity: 1,
  fit: 'cover',

  filter: 'none',
  brightness: 0,
  contrast: 0,
  saturation: 0,
  temperature: 0,
  vignette: 0,
  blur: 0,

  animIn: 'none',
  animOut: 'none',
  animDur: 0.5,

  text: '',
  fontFamily: 'plex',
  fontSize: 72,
  color: '#ffffff',
  bold: false,
  italic: false,
  align: 'center',
  lineHeight: 1.25,
  letterSpacing: 0,
  maxWidth: 0.82,
  bgEnabled: false,
  bgColor: '#000000',
  bgOpacity: 0.65,
  padX: 24,
  padY: 14,
  radius: 16,
  strokeColor: '#000000',
  strokeWidth: 0,
  shadow: true,
  glow: false,

  volume: 1,
  muted: false,
  fadeIn: 0,
  fadeOut: 0,
  ducking: false,
  duckAmount: 0.6,

  keyframes: [],
  transition: 'none',
  transitionDur: 0.5,
  effect: 'none',
  effectIntensity: 60,
  chromaEnabled: false,
  chromaColor: '#00ff00',
  chromaSimilarity: 35,
  chromaSmoothness: 15,
  mask: 'none',
  maskFeather: 30,
  maskInvert: false,
  blendMode: 'normal',
};

export const makeClip = (
  type: ClipType,
  trackId: string,
  partial: Partial<Clip> & { id?: string } = {},
): Clip => {
  const defaults: Partial<Clip> =
    type === 'text'
      ? { name: 'نص', text: 'اكتب هنا', shadow: true, animIn: 'fade', animOut: 'fade', animDur: 0.5 }
      : type === 'sticker'
        ? {
            name: 'ملصق',
            text: '✨',
            fontSize: 200,
            shadow: false,
            bgEnabled: false,
            fit: 'contain',
            animIn: 'pop',
            animOut: 'fade',
            animDur: 0.5,
          }
        : type === 'audio'
          ? { name: 'صوت', fit: 'contain' }
          : { name: 'مقطع', fit: 'cover' };

  return {
    ...CLIP_DEFAULTS,
    ...defaults,
    ...partial,
    keyframes: (partial.keyframes ?? CLIP_DEFAULTS.keyframes).map((k) => ({ ...k })),
    id: partial.id ?? uid('clip'),
    trackId,
    type,
  };
};

/** Fills in fields that were added after older saved projects were created. */
export const normalizeClip = (clip: Clip): Clip => {
  const merged: Clip = { ...CLIP_DEFAULTS, ...clip };
  merged.keyframes = Array.isArray(clip.keyframes)
    ? clip.keyframes
        .filter((k) => k && typeof k.t === 'number')
        .map((k) => ({
          id: k.id ?? uid('kf'),
          t: Math.max(0, k.t),
          x: k.x ?? 0.5,
          y: k.y ?? 0.5,
          scale: k.scale ?? 1,
          rotation: k.rotation ?? 0,
          opacity: k.opacity ?? 1,
          volume: k.volume ?? 1,
          ease: k.ease === 'linear' ? 'linear' : 'smooth',
        }))
    : [];
  return merged;
};

export interface EffectiveProps {
  x: number;
  y: number;
  scale: number;
  rotation: number;
  opacity: number;
  volume: number;
}

const pickKeyframe = (k: Keyframe): EffectiveProps => ({
  x: k.x,
  y: k.y,
  scale: k.scale,
  rotation: k.rotation,
  opacity: k.opacity,
  volume: k.volume,
});

const lerp = (a: number, b: number, p: number): number => a + (b - a) * p;

/** Resolves transform/volume at `local` seconds into the clip, honoring keyframes. */
export const resolveAt = (clip: Clip, local: number): EffectiveProps => {
  const base: EffectiveProps = {
    x: clip.x,
    y: clip.y,
    scale: clip.scale,
    rotation: clip.rotation,
    opacity: clip.opacity,
    volume: clip.volume,
  };
  const kfs = clip.keyframes;
  if (!kfs || !kfs.length) return base;
  const sorted = [...kfs].sort((a, b) => a.t - b.t);
  if (local <= sorted[0].t) return pickKeyframe(sorted[0]);
  const last = sorted[sorted.length - 1];
  if (local >= last.t) return pickKeyframe(last);
  let i = 0;
  while (i < sorted.length - 1 && sorted[i + 1].t <= local) i++;
  const a = sorted[i];
  const b = sorted[i + 1];
  const span = Math.max(1e-4, b.t - a.t);
  let p = clamp((local - a.t) / span, 0, 1);
  if (b.ease !== 'linear') p = p * p * (3 - 2 * p);
  return {
    x: lerp(a.x, b.x, p),
    y: lerp(a.y, b.y, p),
    scale: lerp(a.scale, b.scale, p),
    rotation: lerp(a.rotation, b.rotation, p),
    opacity: lerp(a.opacity, b.opacity, p),
    volume: lerp(a.volume, b.volume, p),
  };
};

/** Splits keyframes at a local cut time: left keeps the past, right gets the future shifted. */
export const splitKeyframes = (keyframes: Keyframe[], at: number): { left: Keyframe[]; right: Keyframe[] } => {
  const left: Keyframe[] = [];
  const right: Keyframe[] = [];
  for (const k of keyframes ?? []) {
    if (k.t <= at + 1e-3) left.push({ ...k, t: round(Math.min(k.t, at), 3) });
    else right.push({ ...k, id: uid('kf'), t: round(k.t - at, 3) });
  }
  return { left, right };
};

export const clipEnd = (clip: Clip): number => clip.start + clip.duration;

export const getTrack = (project: Project, trackId: string): Track | undefined =>
  project.tracks.find((t) => t.id === trackId);

export const getTrackClips = (project: Project, trackId: string): Clip[] =>
  project.clips.filter((c) => c.trackId === trackId).sort((a, b) => a.start - b.start);

export const projectDuration = (project: Project): number => {
  let max = 0;
  for (const c of project.clips) max = Math.max(max, c.start + c.duration);
  return round(max, 3);
};

export const trackEnd = (project: Project, trackId: string): number => {
  let max = 0;
  for (const c of project.clips) {
    if (c.trackId === trackId) max = Math.max(max, c.start + c.duration);
  }
  return round(max, 3);
};

export const isSlotFree = (
  clips: Clip[],
  trackId: string,
  start: number,
  duration: number,
  excludeId?: string,
): boolean => {
  const eps = 0.002;
  const end = start + duration;
  return !clips.some(
    (c) =>
      c.trackId === trackId &&
      c.id !== excludeId &&
      start < c.start + c.duration - eps &&
      end > c.start + eps,
  );
};

/** Finds the earliest start >= desiredStart where the clip fits on the track. */
export const findFreeStart = (
  clips: Clip[],
  trackId: string,
  desiredStart: number,
  duration: number,
  excludeId?: string,
): number => {
  let start = Math.max(0, desiredStart);
  const others = clips
    .filter((c) => c.trackId === trackId && c.id !== excludeId)
    .sort((a, b) => a.start - b.start);
  const eps = 0.002;
  let guard = 0;
  while (guard++ < 200) {
    const hit = others.find(
      (c) => start < c.start + c.duration - eps && start + duration > c.start + eps,
    );
    if (!hit) break;
    start = hit.start + hit.duration;
  }
  return round(start, 3);
};

/** Maximum duration allowed by the source media (Infinity for text/image). */
export const maxClipDuration = (clip: Clip, media?: MediaAsset): number => {
  if (!media || clip.type === 'image' || clip.type === 'text' || clip.type === 'sticker') {
    return Infinity;
  }
  const speed = Math.max(0.05, clip.speed);
  return Math.max(0, (media.duration - clip.sourceStart) / speed);
};

export const trackCanHost = (trackType: TrackType, clipType: ClipType): boolean => {
  if (trackType === 'video') return clipType === 'video' || clipType === 'image' || clipType === 'sticker';
  if (trackType === 'text') return clipType === 'text';
  return clipType === 'audio';
};

export const defaultTrackIdFor = (project: Project, type: ClipType): string => {
  const want: TrackType = type === 'audio' ? 'audio' : type === 'text' ? 'text' : 'video';
  if (want === 'video') {
    if (type === 'sticker' && project.tracks.some((t) => t.id === 'track-overlay')) return 'track-overlay';
    if (project.tracks.some((t) => t.id === 'track-main')) return 'track-main';
    return project.tracks.find((t) => t.type === 'video')?.id ?? 'track-main';
  }
  if (want === 'text') {
    if (project.tracks.some((t) => t.id === 'track-text')) return 'track-text';
    return project.tracks.find((t) => t.type === 'text')?.id ?? 'track-text';
  }
  if (project.tracks.some((t) => t.id === 'track-audio')) return 'track-audio';
  return project.tracks.find((t) => t.type === 'audio')?.id ?? 'track-audio';
};

const TRACK_LABELS: Record<TrackType, string> = {
  video: 'فيديو',
  text: 'نصوص',
  audio: 'صوت',
};

/** Returns a new track definition and the index at which it should be inserted. */
export const buildNewTrack = (
  project: Project,
  type: TrackType,
  name?: string,
): { track: Track; index: number } => {
  const count = project.tracks.filter((t) => t.type === type).length;
  const id = uid('track');
  const track: Track = {
    id,
    type,
    name: name?.trim() || `${TRACK_LABELS[type]} ${count + 1}`,
    muted: false,
    hidden: false,
    locked: false,
  };
  let index: number;
  if (type === 'text') {
    index = 0;
  } else if (type === 'video') {
    const mainIdx = project.tracks.findIndex((t) => t.id === 'track-main');
    index = mainIdx >= 0 ? mainIdx : project.tracks.findIndex((t) => t.type === 'video');
    if (index < 0) index = 0;
  } else {
    index = project.tracks.length;
  }
  return { track, index };
};

export const normalizeClipTiming = (
  clip: Clip,
  media?: MediaAsset,
  patch: Partial<Clip> = {},
): Clip => {
  const merged: Clip = { ...clip, ...patch };
  merged.speed = clamp(merged.speed, 0.1, 8);
  merged.sourceStart = Math.max(0, merged.sourceStart);
  if (media && (merged.type === 'video' || merged.type === 'audio')) {
    const remaining = Math.max(0.05, media.duration - merged.sourceStart);
    const maxDur = remaining / merged.speed;
    merged.duration = clamp(merged.duration, Math.min(LIMITS.minClip, maxDur), Math.max(LIMITS.minClip, maxDur));
    if (merged.sourceStart > media.duration - 0.05) {
      merged.sourceStart = Math.max(0, media.duration - 0.05 * merged.speed);
    }
  } else {
    merged.duration = Math.max(LIMITS.minClip, merged.duration);
  }
  merged.start = Math.max(0, merged.start);
  return merged;
};

export const findActiveClip = (
  project: Project,
  mediaId: string,
  time: number,
): Clip | undefined => {
  let best: Clip | undefined;
  for (const c of project.clips) {
    if (c.mediaId !== mediaId) continue;
    if (time >= c.start - 0.001 && time < c.start + c.duration) {
      // If multiple clips overlap, prefer the visual one (video over audio).
      if (!best || (best.type === 'audio' && c.type !== 'audio')) best = c;
    }
  }
  return best;
};

export const clipTrack = (project: Project, clip: Clip): Track | undefined =>
  project.tracks.find((t) => t.id === clip.trackId);

/**
 * Finds the free slot closest to desiredStart (used for interactive moves so clips
 * don't jump to the far end of a track when dropped on a neighbor).
 */
export const findNearestFreeStart = (
  clips: Clip[],
  trackId: string,
  desiredStart: number,
  duration: number,
  excludeId?: string,
): number => {
  const desired = Math.max(0, desiredStart);
  if (isSlotFree(clips, trackId, desired, duration, excludeId)) return round(desired, 3);
  const others = clips.filter((c) => c.trackId === trackId && c.id !== excludeId).sort((a, b) => a.start - b.start);
  const candidates = new Set<number>([0]);
  for (const c of others) {
    candidates.add(round(c.start + c.duration, 3));
    candidates.add(round(c.start - duration, 3));
  }
  let best: number | null = null;
  let bestDiff = Infinity;
  for (const cand of candidates) {
    if (cand < 0) continue;
    if (!isSlotFree(clips, trackId, cand, duration, excludeId)) continue;
    const diff = Math.abs(cand - desired);
    if (diff < bestDiff - 1e-6 || (Math.abs(diff - bestDiff) <= 1e-6 && best !== null && cand > best)) {
      best = cand;
      bestDiff = diff;
    }
  }
  if (best === null) return findFreeStart(clips, trackId, desired, duration, excludeId);
  return round(best, 3);
};

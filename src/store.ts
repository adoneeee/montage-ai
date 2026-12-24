import { create } from 'zustand';
import type {
  AiConfig,
  ChatMessage,
  Clip,
  ClipType,
  ExportResult,
  Keyframe,
  MediaAsset,
  PanelTab,
  Project,
  ProjectMeta,
  ProjectRecord,
  TextPresetId,
  Toast,
  ToolAction,
  Track,
  TrackType,
} from './types';
import {
  BACKGROUND_ASSETS,
  DEFAULT_AI_CONFIG,
  DEFAULT_BACKGROUND,
  DEFAULT_BACKGROUND_2,
  LIMITS,
  STORAGE_KEYS,
  TEXT_PRESET_MAP,
  createDefaultProject,
} from './lib/constants';
import { dbDeleteBlob, dbDeleteProject, dbGetAllProjects, dbGetBlob, dbGetProject, dbPutProject } from './lib/db';
import {
  blobStore,
  createDemoMusic,
  createDemoScene,
  createGradientAsset,
  removeStoredBlob,
  setBlob,
  type SceneKind,
} from './lib/media';
import {
  buildNewTrack,
  defaultTrackIdFor,
  findFreeStart,
  findNearestFreeStart,
  isSlotFree,
  makeClip,
  maxClipDuration,
  normalizeClip,
  projectDuration,
  resolveAt,
  splitKeyframes,
  trackCanHost,
  trackEnd,
} from './lib/timeline';
import { getTemplate } from './lib/templates';
import { getThumbnail } from './lib/thumbs';
import { clamp, deepClone, round, safeJsonParse, uid } from './lib/utils';

interface AddMediaOptions {
  trackId?: string;
  start?: number;
  duration?: number;
  sourceStart?: number;
  select?: boolean;
  history?: boolean;
}

interface AddTextOptions extends Partial<Clip> {
  preset?: TextPresetId;
  text?: string;
  start?: number;
  duration?: number;
  select?: boolean;
}

interface EditorState {
  project: Project;
  media: MediaAsset[];
  hydrated: boolean;
  demoLoading: boolean;
  selectedClipId: string | null;
  playhead: number;
  isPlaying: boolean;
  zoom: number;
  panelTab: PanelTab;
  past: Project[];
  future: Project[];

  aiOpen: boolean;
  aiConfig: AiConfig;
  aiMessages: ChatMessage[];
  aiBusy: boolean;
  aiActivity: ToolAction[];
  settingsOpen: boolean;
  exportOpen: boolean;
  libraryOpen: boolean;
  library: ProjectMeta[];
  templateBusy: string | null;
  toasts: Toast[];

  // UI setters
  setHydrated: (v: boolean) => void;
  setPlayhead: (time: number) => void;
  setPlaying: (v: boolean) => void;
  setZoom: (zoom: number) => void;
  setPanelTab: (tab: PanelTab) => void;
  selectClip: (id: string | null) => void;
  setAiOpen: (open: boolean) => void;
  setSettingsOpen: (open: boolean) => void;
  setExportOpen: (open: boolean) => void;
  setLibraryOpen: (open: boolean) => void;
  notify: (message: string, tone?: Toast['tone']) => void;
  dismissToast: (id: string) => void;

  // History
  pushHistory: () => void;
  undo: () => void;
  redo: () => void;
  beginAiBatch: () => void;
  endAiBatch: () => void;

  // Media
  addMedia: (assets: MediaAsset[]) => void;
  removeMedia: (mediaId: string) => void;
  addMediaToTimeline: (mediaId: string, opts?: AddMediaOptions) => Clip | null;
  addTextClip: (opts: AddTextOptions) => Clip | null;
  addStickerClip: (
    emoji: string,
    opts?: Partial<Clip> & { start?: number; duration?: number; select?: boolean },
  ) => Clip | null;
  addBackgroundAsset: (presetId: string, opts?: { start?: number; duration?: number }) => Promise<Clip | null>;

  // Clip / timeline edits
  updateClip: (clipId: string, patch: Partial<Clip>, opts?: { history?: boolean }) => Clip | null;
  moveClip: (clipId: string, start: number, trackId?: string, opts?: { history?: boolean }) => Clip | null;
  reorderTrack: (trackId: string, orderedClipIds: string[], opts?: { history?: boolean }) => boolean;
  trimClip: (clipId: string, edge: 'start' | 'end', newTime: number, opts?: { history?: boolean }) => Clip | null;
  deleteClip: (clipId: string) => boolean;
  deleteSelected: () => void;
  duplicateClip: (clipId: string) => Clip | null;
  splitClipAt: (time: number, clipId?: string | null) => string[];
  clearTimeline: () => void;

  // Tracks / project
  addTrack: (type: TrackType, name?: string) => Track | null;
  removeTrack: (trackId: string) => boolean;
  updateTrack: (trackId: string, patch: Partial<Pick<Track, 'name' | 'muted' | 'hidden' | 'locked'>>) => void;
  setProjectSettings: (
    patch: Partial<Pick<Project, 'name' | 'aspect' | 'background' | 'background2' | 'fps'>>,
    opts?: { history?: boolean },
  ) => void;

  // Project lifecycle
  hydrate: () => Promise<void>;
  newProject: () => void;
  loadDemoProject: () => Promise<boolean>;

  // AI
  setAiConfig: (patch: Partial<AiConfig>) => void;
  addAiMessage: (msg: ChatMessage) => void;
  updateAiMessage: (id: string, patch: Partial<ChatMessage>) => void;
  setAiBusy: (v: boolean) => void;
  setAiActivity: (actions: ToolAction[]) => void;
  clearAiChat: () => void;
}

let batchDepth = 0;
let batchPushed = false;

const createInitialAiConfig = (): AiConfig => {
  const saved = safeJsonParse<Partial<AiConfig>>(
    typeof localStorage !== 'undefined' ? localStorage.getItem(STORAGE_KEYS.ai) ?? '' : '',
    {},
  );
  return { ...DEFAULT_AI_CONFIG, ...saved };
};

const isLockedClip = (project: Project, clip: Clip): boolean =>
  !!project.tracks.find((t) => t.id === clip.trackId)?.locked;

const normalizeAngle = (deg: number): number => {
  let a = ((deg + 180) % 360 + 360) % 360 - 180;
  if (a === -180) a = 180;
  return round(a, 2);
};

const buildProjectRecord = (
  project: Project,
  media: MediaAsset[],
  thumb?: string,
  existing?: ProjectMeta,
): ProjectRecord => ({
  id: project.id,
  name: project.name,
  aspect: project.aspect,
  createdAt: existing?.createdAt ?? project.updatedAt,
  updatedAt: project.updatedAt,
  duration: projectDuration(project),
  clipCount: project.clips.length,
  thumb: thumb ?? existing?.thumb,
  project: deepClone(project),
  media: media.map((m) => {
    const { url: _url, ...meta } = m;
    void _url;
    return meta;
  }),
});

const archiveSnapshot = async (
  project: Project,
  media: MediaAsset[],
  thumb?: string,
  existing?: ProjectMeta,
): Promise<void> => {
  if (!project?.id) return;
  try {
    await dbPutProject(buildProjectRecord(project, media, thumb, existing));
  } catch {
    /* best effort */
  }
};

export const useEditorStore = create<EditorState>()((set, get) => {
  /**
   * Applies a project mutation with undo bookkeeping. During an AI batch, only the first
   * mutation records a snapshot, so one undo reverts the whole AI turn.
   */
  const mutate = (
    fn: (draft: Project) => void,
    opts: { history?: boolean } = {},
  ): Project => {
    const state = get();
    const prev = state.project;
    const draft = deepClone(prev);
    fn(draft);
    draft.updatedAt = Date.now();
    const record = opts.history !== false;
    if (!record) {
      set({ project: draft });
      return draft;
    }
    if (batchDepth > 0) {
      if (!batchPushed) {
        batchPushed = true;
        set({
          project: draft,
          past: [...get().past, prev].slice(-LIMITS.maxHistory),
          future: [],
        });
      } else {
        set({ project: draft });
      }
      return draft;
    }
    set({
      project: draft,
      past: [...get().past, prev].slice(-LIMITS.maxHistory),
      future: [],
    });
    return draft;
  };

  const findTextTrackFor = (project: Project, start: number, duration: number): string => {
    const textTracks = project.tracks.filter((t) => t.type === 'text');
    for (const t of textTracks) {
      if (isSlotFree(project.clips, t.id, start, duration)) return t.id;
    }
    const { track, index } = buildNewTrack(project, 'text');
    project.tracks.splice(index, 0, track);
    return track.id;
  };

  const findStickerTrackFor = (project: Project, start: number, duration: number): string => {
    const preferred = project.tracks.find((t) => t.id === 'track-overlay');
    if (preferred && !preferred.locked && isSlotFree(project.clips, preferred.id, start, duration)) {
      return preferred.id;
    }
    for (const t of project.tracks) {
      if (t.type === 'video' && t.id !== 'track-main' && !t.locked && isSlotFree(project.clips, t.id, start, duration)) {
        return t.id;
      }
    }
    const { track, index } = buildNewTrack(project, 'video');
    project.tracks.splice(index, 0, track);
    return track.id;
  };

  const addTextInternal = (opts: AddTextOptions, type: 'text' | 'sticker'): Clip | null => {
    const state = get();
    const project = deepClone(state.project);
    const start = Math.max(0, round(opts.start ?? state.playhead, 3));
    const duration = Math.max(LIMITS.minClip, round(opts.duration ?? 3, 3));
    const preset = opts.preset ? TEXT_PRESET_MAP[opts.preset] : undefined;
    const presetProps: Partial<Clip> = preset ? { ...preset } : {};
    delete (presetProps as Record<string, unknown>).id;
    delete (presetProps as Record<string, unknown>).label;
    delete (presetProps as Record<string, unknown>).sample;
    const overrides = { ...opts } as Record<string, unknown>;
    delete overrides.preset;
    delete overrides.select;
    delete overrides.start;
    delete overrides.duration;
    delete overrides.trackId;

    const trackId =
      type === 'sticker'
        ? findStickerTrackFor(project, start, duration)
        : findTextTrackFor(project, start, duration);

    const text = opts.text ?? preset?.sample ?? (type === 'sticker' ? '✨' : 'اكتب هنا');
    const clip = makeClip(type, trackId, {
      ...presetProps,
      ...(overrides as Partial<Clip>),
      type,
      trackId,
      start,
      duration,
      sourceStart: 0,
      speed: 1,
      text,
      name:
        type === 'sticker'
          ? 'ملصق ' + text
          : `نص · ${text.replace(/\s+/g, ' ').trim().slice(0, 22) || 'بدون عنوان'}`,
    });
    project.clips.push(clip);
    project.updatedAt = Date.now();
    const record = opts.select === false ? true : true;
    if (batchDepth > 0) {
      if (!batchPushed) {
        batchPushed = true;
        set({
          project,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      } else {
        set({ project });
      }
    } else {
      set({
        project,
        past: [...state.past, state.project].slice(-LIMITS.maxHistory),
        future: [],
      });
    }
    if (opts.select !== false) set({ selectedClipId: clip.id });
    void record;
    return clip;
  };

  return {
    project: createDefaultProject(),
    media: [],
    hydrated: false,
    demoLoading: false,
    selectedClipId: null,
    playhead: 0,
    isPlaying: false,
    zoom: 70,
    panelTab: 'media',
    past: [],
    future: [],

    aiOpen: false,
    aiConfig: createInitialAiConfig(),
    aiMessages: [],
    aiBusy: false,
    aiActivity: [],
    settingsOpen: false,
    exportOpen: false,
    libraryOpen: false,
    library: [],
    templateBusy: null,
    toasts: [],

    setHydrated: (v) => set({ hydrated: v }),
    setPlayhead: (time) => {
      const duration = projectDuration(get().project);
      set({ playhead: clamp(time, 0, Math.max(duration, 0)) });
    },
    setPlaying: (v) => set({ isPlaying: v }),
    setZoom: (zoom) => set({ zoom: clamp(zoom, LIMITS.minZoom, LIMITS.maxZoom) }),
    setPanelTab: (tab) => set({ panelTab: tab }),
    selectClip: (id) => set({ selectedClipId: id }),
    setAiOpen: (open) => set({ aiOpen: open }),
    setSettingsOpen: (open) => set({ settingsOpen: open }),
    setExportOpen: (open) => set({ exportOpen: open }),
    setLibraryOpen: (open) => set({ libraryOpen: open }),

    notify: (message, tone = 'info') => {
      const id = uid('toast');
      set({ toasts: [...get().toasts, { id, message, tone }].slice(-4) });
      window.setTimeout(() => {
        if (get().toasts.some((t) => t.id === id)) {
          set({ toasts: get().toasts.filter((t) => t.id !== id) });
        }
      }, 3600);
    },
    dismissToast: (id) => set({ toasts: get().toasts.filter((t) => t.id !== id) }),

    pushHistory: () => {
      const { project, past } = get();
      set({ past: [...past, deepClone(project)].slice(-LIMITS.maxHistory), future: [] });
    },

    undo: () => {
      if (batchDepth > 0) return;
      const { past, project, future, selectedClipId, playhead } = get();
      if (!past.length) return;
      const prev = past[past.length - 1];
      const stillExists = selectedClipId && prev.clips.some((c) => c.id === selectedClipId);
      set({
        project: prev,
        past: past.slice(0, -1),
        future: [deepClone(project), ...future].slice(0, LIMITS.maxHistory),
        selectedClipId: stillExists ? selectedClipId : null,
        playhead: clamp(playhead, 0, projectDuration(prev)),
        isPlaying: false,
      });
    },

    redo: () => {
      if (batchDepth > 0) return;
      const { past, project, future, selectedClipId, playhead } = get();
      if (!future.length) return;
      const next = future[0];
      const stillExists = selectedClipId && next.clips.some((c) => c.id === selectedClipId);
      set({
        project: next,
        past: [...past, deepClone(project)].slice(-LIMITS.maxHistory),
        future: future.slice(1),
        selectedClipId: stillExists ? selectedClipId : null,
        playhead: clamp(playhead, 0, projectDuration(next)),
        isPlaying: false,
      });
    },

    beginAiBatch: () => {
      batchDepth += 1;
      if (batchDepth === 1) batchPushed = false;
    },
    endAiBatch: () => {
      batchDepth = 0;
      batchPushed = false;
    },

    addMedia: (assets) => {
      if (!assets.length) return;
      set({ media: [...get().media, ...assets] });
    },

    removeMedia: (mediaId) => {
      const state = get();
      const used = state.project.clips.some((c) => c.mediaId === mediaId);
      if (used) {
        const draft = deepClone(state.project);
        draft.clips = draft.clips.filter((c) => c.mediaId !== mediaId);
        draft.updatedAt = Date.now();
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({
              project: draft,
              past: [...state.past, state.project].slice(-LIMITS.maxHistory),
              future: [],
            });
          } else set({ project: draft });
        } else {
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        }
        const selected = get().selectedClipId;
        if (selected && !draft.clips.some((c) => c.id === selected)) set({ selectedClipId: null });
        set({ playhead: clamp(get().playhead, 0, projectDuration(draft)) });
      }
      const asset = get().media.find((m) => m.id === mediaId);
      if (asset) URL.revokeObjectURL(asset.url);
      removeStoredBlob(mediaId);
      set({ media: get().media.filter((m) => m.id !== mediaId) });
    },

    addMediaToTimeline: (mediaId, opts = {}) => {
      const state = get();
      const asset = state.media.find((m) => m.id === mediaId);
      if (!asset) return null;
      const project = deepClone(state.project);
      const type: ClipType = asset.type;
      let trackId: string = opts.trackId ?? defaultTrackIdFor(project, type);
      const candidate = opts.trackId ? project.tracks.find((t) => t.id === opts.trackId) : undefined;
      if (!candidate || !trackCanHost(candidate.type, type) || candidate.locked) {
        trackId = defaultTrackIdFor(project, type);
      }
      const track = project.tracks.find((t) => t.id === trackId);
      if (!track) return null;
      if (track.locked) {
        get().notify('هذا المسار مقفل. افتحه أولاً من شريط المسار.', 'error');
        return null;
      }
      const sourceStart = clamp(opts.sourceStart ?? 0, 0, Math.max(0, asset.duration - 0.05));
      const defaultDuration =
        asset.type === 'image' ? 4 : Math.max(0.1, asset.duration - sourceStart);
      let duration = Math.max(LIMITS.minClip, opts.duration ?? defaultDuration);
      if (asset.type !== 'image') {
        duration = Math.min(duration, Math.max(LIMITS.minClip, (asset.duration - sourceStart) / 1));
      }
      const desiredStart = opts.start !== undefined ? Math.max(0, opts.start) : trackEnd(project, trackId);
      const start = findFreeStart(project.clips, trackId, desiredStart, duration);
      const clip = makeClip(type, trackId, {
        mediaId: asset.id,
        name: asset.name,
        start,
        duration: round(duration, 3),
        sourceStart: round(sourceStart, 3),
        volume: type === 'audio' ? 1 : 1,
      });
      project.clips.push(clip);
      project.updatedAt = Date.now();
      const record = opts.history !== false;
      if (record) {
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({
              project,
              past: [...state.past, state.project].slice(-LIMITS.maxHistory),
              future: [],
            });
          } else set({ project });
        } else {
          set({
            project,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        }
      } else set({ project });
      if (opts.select !== false) set({ selectedClipId: clip.id });
      return clip;
    },

    addTextClip: (opts) => addTextInternal(opts, 'text'),

    addStickerClip: (emoji, opts = {}) =>
      addTextInternal({ ...opts, text: emoji, select: opts.select !== false } as AddTextOptions, 'sticker'),

    addBackgroundAsset: async (presetId, opts = {}) => {
      const preset = BACKGROUND_ASSETS.find((b) => b.id === presetId);
      if (!preset) return null;
      try {
        const asset = await createGradientAsset(preset.label, preset.from, preset.to, preset.angle);
        get().addMedia([asset]);
        return get().addMediaToTimeline(asset.id, {
          start: opts.start,
          duration: opts.duration ?? 4,
          select: true,
        });
      } catch {
        get().notify('تعذّر إنشاء الخلفية', 'error');
        return null;
      }
    },

    updateClip: (clipId, patch, opts = {}) => {
      const state = get();
      const original = state.project.clips.find((c) => c.id === clipId);
      if (!original) return null;
      if (isLockedClip(state.project, original)) return null;
      const media = original.mediaId ? state.media.find((m) => m.id === original.mediaId) : undefined;
      const next: Clip = { ...original, ...patch };

      // Speed: preserve the source range unless a new duration is explicitly supplied.
      const speedChanged = patch.speed !== undefined && patch.speed !== original.speed;
      if (original.type === 'video' || original.type === 'audio') {
        next.speed = clamp(patch.speed ?? original.speed, 0.1, 8);
        if (speedChanged && patch.duration === undefined) {
          next.duration = (original.duration * original.speed) / next.speed;
        }
      } else {
        next.speed = 1;
      }

      const timingTouched =
        'start' in patch || 'duration' in patch || 'sourceStart' in patch || speedChanged;
      if (timingTouched) {
        if (media && (next.type === 'video' || next.type === 'audio')) {
          const maxSourceStart = Math.max(0, media.duration - 0.05 * next.speed);
          next.sourceStart = clamp(next.sourceStart, 0, maxSourceStart);
          const maxDur = Math.max(0.05, (media.duration - next.sourceStart) / next.speed);
          next.duration = clamp(next.duration, Math.min(LIMITS.minClip, maxDur), maxDur);
        } else {
          next.duration = Math.max(LIMITS.minClip, next.duration);
        }
        const clips = state.project.clips;
        if (patch.start !== undefined && Math.abs(next.start - original.start) > 0.0001) {
          next.start = findFreeStart(clips, next.trackId, Math.max(0, next.start), next.duration, clipId);
        } else {
          next.start = original.start;
          // Clamp against the next clip on the same track when extending.
          const nextClip = clips
            .filter((c) => c.trackId === next.trackId && c.id !== clipId && c.start >= original.start + 0.001)
            .sort((a, b) => a.start - b.start)[0];
          if (nextClip) {
            const allowed = Math.max(LIMITS.minClip, nextClip.start - next.start);
            if (next.duration > allowed + 0.0001) next.duration = allowed;
          }
        }
        next.start = round(Math.max(0, next.start), 3);
        next.duration = round(Math.max(LIMITS.minClip, next.duration), 3);
        next.sourceStart = round(Math.max(0, next.sourceStart), 3);
      }

      // Sanitize style fields
      next.scale = clamp(next.scale, 0.05, 8);
      next.rotation = normalizeAngle(next.rotation);
      next.opacity = clamp(next.opacity, 0, 1);
      next.x = clamp(next.x, -0.5, 1.5);
      next.y = clamp(next.y, -0.5, 1.5);
      next.volume = clamp(next.volume, 0, 2);
      next.fontSize = clamp(next.fontSize, 8, 420);
      next.brightness = clamp(next.brightness, -100, 100);
      next.contrast = clamp(next.contrast, -100, 100);
      next.saturation = clamp(next.saturation, -100, 100);
      next.temperature = clamp(next.temperature, -100, 100);
      next.vignette = clamp(next.vignette, 0, 100);
      next.blur = clamp(next.blur, 0, 20);
      next.maxWidth = clamp(next.maxWidth, 0.1, 1);
      next.animDur = clamp(next.animDur, 0.05, 5);
      next.lineHeight = clamp(next.lineHeight, 0.7, 3);
      next.letterSpacing = clamp(next.letterSpacing, -20, 60);
      next.padX = clamp(next.padX, 0, 150);
      next.padY = clamp(next.padY, 0, 150);
      next.radius = clamp(next.radius, 0, 150);
      next.strokeWidth = clamp(next.strokeWidth, 0, 20);
      next.bgOpacity = clamp(next.bgOpacity, 0, 1);
      next.fadeIn = clamp(next.fadeIn, 0, next.duration);
      next.fadeOut = clamp(next.fadeOut, 0, next.duration);
      next.duckAmount = clamp(next.duckAmount, 0, 1);
      next.effectIntensity = clamp(next.effectIntensity, 0, 100);
      next.chromaSimilarity = clamp(next.chromaSimilarity, 0, 100);
      next.chromaSmoothness = clamp(next.chromaSmoothness, 0, 100);
      next.maskFeather = clamp(next.maskFeather, 0, 100);
      next.transitionDur = clamp(next.transitionDur, 0.05, Math.max(0.05, next.duration / 2));
      next.keyframes = (Array.isArray(next.keyframes) ? next.keyframes : [])
        .map((k): Keyframe => ({
          id: k.id ?? uid('kf'),
          t: clamp(Number.isFinite(k.t) ? k.t : 0, 0, next.duration),
          x: clamp(k.x ?? 0.5, -0.5, 1.5),
          y: clamp(k.y ?? 0.5, -0.5, 1.5),
          scale: clamp(k.scale ?? 1, 0.05, 8),
          rotation: normalizeAngle(k.rotation ?? 0),
          opacity: clamp(k.opacity ?? 1, 0, 1),
          volume: clamp(k.volume ?? 1, 0, 2),
          ease: k.ease === 'linear' ? 'linear' : 'smooth',
        }))
        .sort((a, b) => a.t - b.t);

      const draft = deepClone(state.project);
      const idx = draft.clips.findIndex((c) => c.id === clipId);
      if (idx < 0) return null;
      draft.clips[idx] = next;
      draft.updatedAt = Date.now();
      const record = opts.history !== false;
      if (record) {
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({
              project: draft,
              past: [...state.past, state.project].slice(-LIMITS.maxHistory),
              future: [],
            });
          } else set({ project: draft });
        } else {
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        }
      } else set({ project: draft });
      return next;
    },

    moveClip: (clipId, start, trackId, opts = {}) => {
      const state = get();
      const original = state.project.clips.find((c) => c.id === clipId);
      if (!original) return null;
      if (isLockedClip(state.project, original)) return null;
      const project = state.project;
      let targetTrackId = original.trackId;
      if (trackId && trackId !== original.trackId) {
        const target = project.tracks.find((t) => t.id === trackId);
        if (!target || target.locked || !trackCanHost(target.type, original.type)) return null;
        targetTrackId = trackId;
      }
      const newStart = findNearestFreeStart(project.clips, targetTrackId, Math.max(0, start), original.duration, clipId);
      const draft = deepClone(project);
      const clip = draft.clips.find((c) => c.id === clipId);
      if (!clip) return null;
      clip.start = round(newStart, 3);
      clip.trackId = targetTrackId;
      draft.updatedAt = Date.now();
      const record = opts.history !== false;
      if (record) {
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({
              project: draft,
              past: [...state.past, state.project].slice(-LIMITS.maxHistory),
              future: [],
            });
          } else set({ project: draft });
        } else {
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        }
      } else set({ project: draft });
      return clip;
    },

    reorderTrack: (trackId, orderedClipIds, opts = {}) => {
      const state = get();
      const track = state.project.tracks.find((t) => t.id === trackId);
      if (!track || track.locked) return false;
      const draft = deepClone(state.project);
      let cursor = 0;
      for (const id of orderedClipIds) {
        const clip = draft.clips.find((c) => c.id === id && c.trackId === trackId);
        if (!clip) continue;
        clip.start = round(cursor, 3);
        cursor += clip.duration;
      }
      draft.updatedAt = Date.now();
      const record = opts.history !== false;
      if (record) {
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({ project: draft, past: [...state.past, state.project].slice(-LIMITS.maxHistory), future: [] });
          } else set({ project: draft });
        } else {
          set({ project: draft, past: [...state.past, state.project].slice(-LIMITS.maxHistory), future: [] });
        }
      } else set({ project: draft });
      return true;
    },

    trimClip: (clipId, edge, newTime, opts = {}) => {
      const state = get();
      const project = state.project;
      const original = project.clips.find((c) => c.id === clipId);
      if (!original) return null;
      if (isLockedClip(project, original)) return null;
      const media = original.mediaId ? state.media.find((m) => m.id === original.mediaId) : undefined;
      const others = project.clips.filter((c) => c.trackId === original.trackId && c.id !== clipId);
      const prev = others.filter((c) => c.start + c.duration <= original.start + 0.002).sort((a, b) => b.start - a.start)[0];
      const nextClip = others.filter((c) => c.start >= original.start + original.duration - 0.002).sort((a, b) => a.start - b.start)[0];
      const oldEnd = original.start + original.duration;
      const minDur = LIMITS.minClip;
      let newStart = original.start;
      let newEnd = oldEnd;
      let newSourceStart = original.sourceStart;

      if (edge === 'end') {
        let limit = Infinity;
        if (media && (original.type === 'video' || original.type === 'audio')) {
          limit = original.start + (media.duration - original.sourceStart) / original.speed;
        }
        if (nextClip) limit = Math.min(limit, nextClip.start);
        newEnd = clamp(newTime, original.start + minDur, Math.max(original.start + minDur, limit));
      } else {
        let minStart = prev ? prev.start + prev.duration : 0;
        if (media && (original.type === 'video' || original.type === 'audio')) {
          const sourceLimitStart = original.start - original.sourceStart / original.speed;
          minStart = Math.max(minStart, sourceLimitStart);
        }
        newStart = clamp(newTime, Math.max(0, minStart), oldEnd - minDur);
        if (media && (original.type === 'video' || original.type === 'audio')) {
          newSourceStart = original.sourceStart + (newStart - original.start) * original.speed;
        }
      }
      const next: Clip = {
        ...original,
        start: round(newStart, 3),
        duration: round(Math.max(minDur, newEnd - newStart), 3),
        sourceStart: round(Math.max(0, newSourceStart), 3),
      };
      const draft = deepClone(project);
      const idx = draft.clips.findIndex((c) => c.id === clipId);
      if (idx < 0) return null;
      draft.clips[idx] = next;
      draft.updatedAt = Date.now();
      const record = opts.history !== false;
      if (record) {
        if (batchDepth > 0) {
          if (!batchPushed) {
            batchPushed = true;
            set({
              project: draft,
              past: [...state.past, state.project].slice(-LIMITS.maxHistory),
              future: [],
            });
          } else set({ project: draft });
        } else {
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        }
      } else set({ project: draft });
      return next;
    },

    deleteClip: (clipId) => {
      const state = get();
      const clip = state.project.clips.find((c) => c.id === clipId);
      if (!clip) return false;
      if (isLockedClip(state.project, clip)) return false;
      const draft = deepClone(state.project);
      draft.clips = draft.clips.filter((c) => c.id !== clipId);
      draft.updatedAt = Date.now();
      if (batchDepth > 0) {
        if (!batchPushed) {
          batchPushed = true;
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        } else set({ project: draft });
      } else {
        set({
          project: draft,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      }
      if (get().selectedClipId === clipId) set({ selectedClipId: null });
      set({ playhead: clamp(get().playhead, 0, projectDuration(draft)) });
      return true;
    },

    deleteSelected: () => {
      const id = get().selectedClipId;
      if (id) {
        const ok = get().deleteClip(id);
        if (!ok) get().notify('لا يمكن حذف المقطع: المسار مقفل.', 'error');
      }
    },

    duplicateClip: (clipId) => {
      const state = get();
      const original = state.project.clips.find((c) => c.id === clipId);
      if (!original) return null;
      if (isLockedClip(state.project, original)) return null;
      const project = deepClone(state.project);
      const start = findFreeStart(project.clips, original.trackId, original.start + original.duration, original.duration);
      const copy: Clip = { ...deepClone(original), id: uid('clip'), start: round(start, 3) };
      project.clips.push(copy);
      project.updatedAt = Date.now();
      if (batchDepth > 0) {
        if (!batchPushed) {
          batchPushed = true;
          set({
            project,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        } else set({ project });
      } else {
        set({
          project,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      }
      set({ selectedClipId: copy.id });
      return copy;
    },

    splitClipAt: (time, clipId = null) => {
      const state = get();
      const project = state.project;
      const t = round(time, 3);
      let targets: Clip[] = [];
      if (clipId) {
        const c = project.clips.find((x) => x.id === clipId);
        if (c && !isLockedClip(project, c) && t > c.start + LIMITS.minClip - 0.001 && t < c.start + c.duration - LIMITS.minClip + 0.001) {
          targets = [c];
        }
      } else {
        targets = project.clips.filter(
          (c) =>
            !isLockedClip(project, c) &&
            t > c.start + LIMITS.minClip - 0.001 &&
            t < c.start + c.duration - LIMITS.minClip + 0.001,
        );
      }
      if (!targets.length) return [];
      const draft = deepClone(project);
      const newIds: string[] = [];
      for (const target of targets) {
        const left = draft.clips.find((c) => c.id === target.id);
        if (!left) continue;
        const oldEnd = left.start + left.duration;
        const at = round(t - left.start, 3);
        const kf = splitKeyframes(left.keyframes ?? [], at);
        const right: Clip = {
          ...deepClone(left),
          id: uid('clip'),
          start: t,
          duration: round(oldEnd - t, 3),
          sourceStart: round(left.sourceStart + (t - left.start) * left.speed, 3),
          transition: 'none',
          keyframes: kf.right,
        };
        left.duration = round(t - left.start, 3);
        left.keyframes = kf.left;
        draft.clips.push(right);
        newIds.push(right.id);
      }
      draft.updatedAt = Date.now();
      if (batchDepth > 0) {
        if (!batchPushed) {
          batchPushed = true;
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        } else set({ project: draft });
      } else {
        set({
          project: draft,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      }
      return newIds;
    },

    clearTimeline: () => {
      const state = get();
      if (!state.project.clips.length) return;
      mutate((draft) => {
        draft.clips = [];
      });
      set({ selectedClipId: null, playhead: 0, isPlaying: false });
    },

    addTrack: (type, name) => {
      const state = get();
      const draft = deepClone(state.project);
      const { track, index } = buildNewTrack(draft, type, name);
      draft.tracks.splice(index, 0, track);
      draft.updatedAt = Date.now();
      if (batchDepth > 0) {
        if (!batchPushed) {
          batchPushed = true;
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        } else set({ project: draft });
      } else {
        set({
          project: draft,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      }
      return track;
    },

    removeTrack: (trackId) => {
      const state = get();
      if (state.project.clips.some((c) => c.trackId === trackId)) return false;
      const draft = deepClone(state.project);
      draft.tracks = draft.tracks.filter((t) => t.id !== trackId);
      draft.updatedAt = Date.now();
      if (batchDepth > 0) {
        if (!batchPushed) {
          batchPushed = true;
          set({
            project: draft,
            past: [...state.past, state.project].slice(-LIMITS.maxHistory),
            future: [],
          });
        } else set({ project: draft });
      } else {
        set({
          project: draft,
          past: [...state.past, state.project].slice(-LIMITS.maxHistory),
          future: [],
        });
      }
      return true;
    },

    updateTrack: (trackId, patch) => {
      mutate((draft) => {
        const track = draft.tracks.find((t) => t.id === trackId);
        if (track) Object.assign(track, patch);
      });
    },

    setProjectSettings: (patch, opts) => {
      mutate((draft) => {
        if (patch.name !== undefined) draft.name = patch.name.slice(0, 80) || 'مشروع بدون اسم';
        if (patch.aspect !== undefined) draft.aspect = patch.aspect;
        if (patch.background !== undefined) draft.background = patch.background;
        if (patch.background2 !== undefined) draft.background2 = patch.background2;
        if (patch.fps !== undefined) draft.fps = patch.fps;
      }, opts);
    },

    hydrate: async () => {
      try {
        const raw = localStorage.getItem(STORAGE_KEYS.project);
        if (raw) {
          const parsed = safeJsonParse<{ project?: Project; media?: Omit<MediaAsset, 'url'>[] }>(raw, {});
          if (parsed.project && Array.isArray(parsed.project.tracks) && Array.isArray(parsed.project.clips)) {
            const project: Project = {
              ...createDefaultProject(),
              ...parsed.project,
            };
            const metaList = Array.isArray(parsed.media) ? parsed.media : [];
            const assets: MediaAsset[] = [];
            for (const meta of metaList) {
              const blob = await dbGetBlob(meta.id);
              if (!blob) continue;
              blobStore.set(meta.id, blob);
              assets.push({ ...meta, url: URL.createObjectURL(blob) });
            }
            const validIds = new Set(assets.map((a) => a.id));
            const tracks = project.tracks.length ? project.tracks : createDefaultProject().tracks;
            const trackIds = new Set(tracks.map((t) => t.id));
            const clips = project.clips.filter((c) => {
              if (!trackIds.has(c.trackId)) return false;
              if (c.mediaId && !validIds.has(c.mediaId)) return false;
              return true;
            });
            set({
              project: { ...project, tracks, clips },
              media: assets,
              past: [],
              future: [],
              playhead: 0,
              selectedClipId: null,
              hydrated: true,
            });
            return;
          }
        }
      } catch (err) {
        console.warn('hydrate failed', err);
      }
      set({ hydrated: true });
    },

    newProject: () => {
      const state = get();
      for (const m of state.media) {
        URL.revokeObjectURL(m.url);
        removeStoredBlob(m.id);
      }
      set({
        project: createDefaultProject(),
        media: [],
        past: [],
        future: [],
        selectedClipId: null,
        playhead: 0,
        isPlaying: false,
        panelTab: 'media',
      });
    },

    loadDemoProject: async () => {
      if (get().demoLoading) return false;
      set({ demoLoading: true });
      try {
        const [sunset, night, ocean, forest, music] = await Promise.all([
          createDemoScene('sunset', 'غروب ذهبي'),
          createDemoScene('night', 'مدينة الليل'),
          createDemoScene('ocean', 'نسيم البحر'),
          createDemoScene('forest', 'غابة الضباب'),
          createDemoMusic(),
        ]);
        const assets = [sunset, night, ocean, forest, music];
        const project = createDefaultProject();
        project.name = 'مشروع تجريبي';
        project.aspect = '16:9';
        project.background = DEFAULT_BACKGROUND;
        project.background2 = DEFAULT_BACKGROUND_2;
        const textTrack2: Track = {
          id: 'track-text-2',
          type: 'text',
          name: 'نصوص 2',
          muted: false,
          hidden: false,
          locked: false,
        };
        project.tracks = [
          { id: 'track-text', type: 'text', name: 'النصوص', muted: false, hidden: false, locked: false },
          textTrack2,
          { id: 'track-overlay', type: 'video', name: 'فيديو إضافي', muted: false, hidden: false, locked: false },
          { id: 'track-main', type: 'video', name: 'الفيديو الرئيسي', muted: false, hidden: false, locked: false },
          { id: 'track-audio', type: 'audio', name: 'الصوت', muted: false, hidden: false, locked: false },
        ];

        const sceneSpecs: { asset: MediaAsset; filter: Clip['filter']; animIn: Clip['animIn'] }[] = [
          { asset: sunset, filter: 'warm', animIn: 'zoomIn' },
          { asset: night, filter: 'cool', animIn: 'fade' },
          { asset: ocean, filter: 'vivid', animIn: 'slideUp' },
          { asset: forest, filter: 'cinematic', animIn: 'zoomOut' },
        ];
        sceneSpecs.forEach((spec, i) => {
          project.clips.push(
            makeClip('image', 'track-main', {
              mediaId: spec.asset.id,
              name: spec.asset.name,
              start: i * 4,
              duration: 4,
              filter: spec.filter,
              animIn: spec.animIn,
              animOut: 'fade',
              animDur: 0.55,
            }),
          );
        });

        const title = TEXT_PRESET_MAP.title;
        const titleProps: Partial<Clip> = { ...title };
        delete (titleProps as Record<string, unknown>).id;
        delete (titleProps as Record<string, unknown>).label;
        delete (titleProps as Record<string, unknown>).sample;
        project.clips.push(
          makeClip('text', 'track-text', {
            ...titleProps,
            text: 'لحظات لا تُنسى',
            name: 'نص · لحظات لا تُنسى',
            start: 0.5,
            duration: 3.3,
            y: 0.42,
            fontSize: 108,
          }),
        );

        const sub = TEXT_PRESET_MAP.subtitle;
        const subProps: Partial<Clip> = { ...sub };
        delete (subProps as Record<string, unknown>).id;
        delete (subProps as Record<string, unknown>).label;
        delete (subProps as Record<string, unknown>).sample;
        project.clips.push(
          makeClip('text', 'track-text-2', {
            ...subProps,
            text: 'مونتاج سينمائي جاهز للتعديل',
            name: 'نص · مونتاج سينمائي جاهز للتعديل',
            start: 1.3,
            duration: 2.4,
            y: 0.64,
            fontSize: 40,
          }),
        );

        const captions: { start: number; text: string; color?: string; preset: TextPresetId }[] = [
          { start: 4.4, text: 'غروبٌ يذوب في الأفق', preset: 'quote' },
          { start: 8.4, text: 'مدينةٌ لا تنام', preset: 'neon' },
          { start: 12.4, text: 'هيا نصنع شيئاً جميلاً', preset: 'minimal' },
        ];
        for (const cap of captions) {
          const preset = TEXT_PRESET_MAP[cap.preset];
          const props: Partial<Clip> = { ...preset };
          delete (props as Record<string, unknown>).id;
          delete (props as Record<string, unknown>).label;
          delete (props as Record<string, unknown>).sample;
          project.clips.push(
            makeClip('text', 'track-text', {
              ...props,
              ...(cap.color ? { color: cap.color } : {}),
              text: cap.text,
              name: `نص · ${cap.text}`,
              start: cap.start,
              duration: 2.9,
              ...(cap.preset === 'neon' ? { color: '#9be7ff', fontSize: 88 } : {}),
              ...(cap.preset === 'minimal' ? { fontSize: 52 } : {}),
            }),
          );
        }

        const stickers: { start: number; emoji: string; x: number; y: number; size: number }[] = [
          { start: 0.9, emoji: '✨', x: 0.79, y: 0.29, size: 120 },
          { start: 4.6, emoji: '🌙', x: 0.8, y: 0.24, size: 130 },
          { start: 8.6, emoji: '🌊', x: 0.82, y: 0.28, size: 120 },
          { start: 12.6, emoji: '🌿', x: 0.8, y: 0.27, size: 120 },
        ];
        for (const s of stickers) {
          project.clips.push(
            makeClip('sticker', 'track-overlay', {
              text: s.emoji,
              name: 'ملصق ' + s.emoji,
              start: s.start,
              duration: 2.7,
              x: s.x,
              y: s.y,
              fontSize: s.size,
              animIn: 'bounce',
              animOut: 'fade',
              animDur: 0.7,
            }),
          );
        }

        project.clips.push(
          makeClip('audio', 'track-audio', {
            mediaId: music.id,
            name: music.name,
            start: 0,
            duration: 16,
            volume: 0.85,
            fadeIn: 0.8,
            fadeOut: 1.6,
          }),
        );
        project.updatedAt = Date.now();

        const prevMedia = get().media;
        for (const m of prevMedia) {
          URL.revokeObjectURL(m.url);
          removeStoredBlob(m.id);
        }
        // Ensure demo blobs are persisted
        assets.forEach((a) => {
          const b = blobStore.get(a.id);
          if (b) setBlob(a.id, b);
        });
        set({
          project,
          media: assets,
          past: [],
          future: [],
          selectedClipId: null,
          playhead: 0,
          isPlaying: false,
          zoom: 70,
          panelTab: 'media',
        });
        get().notify('تم تجهيز المشروع التجريبي — جرّب الضغط على تشغيل أو اطلب من الذكاء الاصطناعي تعديله.', 'success');
        return true;
      } catch (err) {
        console.error(err);
        get().notify('تعذّر تجهيز المشروع التجريبي في هذا المتصفح.', 'error');
        return false;
      } finally {
        set({ demoLoading: false });
      }
    },

    setAiConfig: (patch) => {
      const next = { ...get().aiConfig, ...patch };
      set({ aiConfig: next });
      try {
        localStorage.setItem(STORAGE_KEYS.ai, JSON.stringify(next));
      } catch {
        /* ignore */
      }
    },
    addAiMessage: (msg) => set({ aiMessages: [...get().aiMessages, msg] }),
    updateAiMessage: (id, patch) =>
      set({ aiMessages: get().aiMessages.map((m) => (m.id === id ? { ...m, ...patch } : m)) }),
    setAiBusy: (v) => set({ aiBusy: v }),
    setAiActivity: (actions) => set({ aiActivity: actions }),
    clearAiChat: () => set({ aiMessages: [], aiActivity: [] }),
  };
});

/* ----------------------------- persistence ----------------------------- */

let saveTimer: number | undefined;
let saveWarned = false;

const saveNow = (): void => {
  const state = useEditorStore.getState();
  if (!state.hydrated) return;
  try {
    const media = state.media.map((m) => {
      const { url: _url, ...meta } = m;
      void _url;
      return meta;
    });
    localStorage.setItem(
      STORAGE_KEYS.project,
      JSON.stringify({ version: 1, project: state.project, media }),
    );
    saveWarned = false;
  } catch (err) {
    if (!saveWarned) {
      saveWarned = true;
      state.notify('تعذّر الحفظ التلقائي (مساحة التخزين ممتلئة). المشروع ما زال يعمل في هذه الجلسة.', 'error');
    }
    console.warn('save failed', err);
  }
};

useEditorStore.subscribe((state, prev) => {
  if (!state.hydrated) return;
  if (state.project !== prev.project || state.media !== prev.media) {
    window.clearTimeout(saveTimer);
    saveTimer = window.setTimeout(saveNow, 450);
  }
});

export const flushSave = (): void => {
  window.clearTimeout(saveTimer);
  saveNow();
};

export const getExportUrlCleanup = (result: ExportResult | null): void => {
  if (result?.url) URL.revokeObjectURL(result.url);
};

export { dbDeleteBlob };

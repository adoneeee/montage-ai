import type { Clip, ExportOptions, ExportResult, MediaAsset, Project } from '../types';
import { useEditorStore } from '../store';
import { ASPECTS } from './constants';
import { renderFrame } from './renderer';
import { clipEnd, projectDuration, resolveAt } from './timeline';
import { setThumbnailer } from './thumbs';
import { clamp, deepClone, sleep } from './utils';

const EXPORT_MIME_CANDIDATES: { mimeType: string; format: 'mp4' | 'webm'; label: string }[] = [
  { mimeType: 'video/mp4;codecs=avc1.42E01E,mp4a.40.2', format: 'mp4', label: 'MP4 · H.264 + AAC' },
  { mimeType: 'video/mp4;codecs=avc1.4D401F,mp4a.40.2', format: 'mp4', label: 'MP4 · H.264 + AAC' },
  { mimeType: 'video/mp4;codecs=avc1.42E01E,opus', format: 'mp4', label: 'MP4 · H.264 + Opus' },
  { mimeType: 'video/mp4', format: 'mp4', label: 'MP4' },
  { mimeType: 'video/webm;codecs=vp9,opus', format: 'webm', label: 'WebM · VP9 + Opus' },
  { mimeType: 'video/webm;codecs=vp8,opus', format: 'webm', label: 'WebM · VP8 + Opus' },
  { mimeType: 'video/webm', format: 'webm', label: 'WebM' },
];

export interface SupportedFormat {
  mimeType: string;
  format: 'mp4' | 'webm';
  label: string;
}

export const getSupportedFormats = (): SupportedFormat[] => {
  if (typeof MediaRecorder === 'undefined') return [];
  const seen = new Set<string>();
  const out: SupportedFormat[] = [];
  for (const c of EXPORT_MIME_CANDIDATES) {
    try {
      if (MediaRecorder.isTypeSupported(c.mimeType)) {
        const key = `${c.format}:${c.label}`;
        if (!seen.has(key)) {
          seen.add(key);
          out.push(c);
        }
      }
    } catch {
      /* ignore */
    }
  }
  return out;
};

const clipFade = (clip: Clip, t: number): number => {
  let g = 1;
  const local = t - clip.start;
  if (clip.fadeIn > 0 && local < clip.fadeIn) g *= clamp(local / clip.fadeIn, 0, 1);
  const remaining = clip.start + clip.duration - t;
  if (clip.fadeOut > 0 && remaining < clip.fadeOut) g *= clamp(remaining / clip.fadeOut, 0, 1);
  return clamp(g, 0, 1);
};

/** Auto-ducking: lower a ducked clip while a non-ducked audible clip overlaps it. */
const duckFactor = (project: Project, clip: Clip, t: number): number => {
  if (!clip.ducking) return 1;
  const overlap = project.clips.some(
    (c) =>
      c.id !== clip.id &&
      !c.ducking &&
      !c.muted &&
      c.volume > 0.01 &&
      (c.type === 'audio' || c.type === 'video') &&
      t >= c.start - 0.001 &&
      t < c.start + c.duration - 0.001,
  );
  if (!overlap) return 1;
  return 1 - clamp(clip.duckAmount, 0, 1);
};

const activeClipForMedia = (
  project: Project,
  mediaId: string,
  t: number,
  kind: 'video' | 'audio',
): Clip | undefined => {
  let best: Clip | undefined;
  for (const c of project.clips) {
    if (c.mediaId !== mediaId || c.type !== kind) continue;
    if (t >= c.start - 0.001 && t < c.start + c.duration) {
      if (!best || c.start > best.start) best = c;
    }
  }
  return best;
};

class PlaybackEngine {
  private canvas: HTMLCanvasElement | null = null;
  private ctx: CanvasRenderingContext2D | null = null;
  private videos = new Map<string, HTMLVideoElement>();
  private audios = new Map<string, HTMLAudioElement>();
  private images = new Map<string, HTMLImageElement>();
  private pool: HTMLDivElement | null = null;
  private audioCtx: AudioContext | null = null;
  private masterGain: GainNode | null = null;
  private elementNodes = new Map<HTMLMediaElement, { source: MediaElementAudioSourceNode; gain: GainNode }>();
  private monitorConnected = false;
  private raf = 0;
  private playing = false;
  private clockBase = 0;
  private wallStart = 0;
  private lastMediaKey = '';
  private unsub: (() => void) | null = null;
  private exporting = false;

  init(): void {
    if (this.unsub) return;
    this.unsub = useEditorStore.subscribe((state, prev) => {
      const key = state.media.map((m) => `${m.id}:${m.url}`).join('|');
      if (key !== this.lastMediaKey) {
        this.lastMediaKey = key;
        this.syncResources(state.media);
      }
      if (state.isPlaying !== this.playing && !this.exporting) {
        if (state.isPlaying) this.startClock();
        else this.pauseInternal();
      }
      if (state.project !== prev.project) {
        this.ensureCanvasSize();
        if (!this.playing && !this.exporting) {
          this.syncMedia(state.project, state.playhead, false);
          this.renderCurrent();
        }
      } else if (state.playhead !== prev.playhead && !this.playing && !this.exporting) {
        this.syncMedia(state.project, state.playhead, false);
        this.renderCurrent();
      }
    });
    this.lastMediaKey = useEditorStore.getState().media.map((m) => `${m.id}:${m.url}`).join('|');
    this.syncResources(useEditorStore.getState().media);
    setThumbnailer((w, h) => this.snapshotDataUrl(w, h));
  }

  attach(canvas: HTMLCanvasElement): void {
    this.init();
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d', { alpha: false });
    this.ensureCanvasSize();
    this.syncMedia(useEditorStore.getState().project, useEditorStore.getState().playhead, false);
    this.renderCurrent();
  }

  detach(canvas?: HTMLCanvasElement): void {
    if (canvas && this.canvas !== canvas) return;
    this.canvas = null;
    this.ctx = null;
  }

  private ensurePool(): HTMLDivElement {
    if (!this.pool) {
      const div = document.createElement('div');
      div.id = 'montage-media-pool';
      div.setAttribute('aria-hidden', 'true');
      div.style.cssText =
        'position:fixed;left:-10000px;top:0;width:2px;height:2px;overflow:hidden;opacity:0;pointer-events:none;';
      document.body.appendChild(div);
      this.pool = div;
    }
    return this.pool;
  }

  private ensureCanvasSize(): void {
    if (!this.canvas) return;
    const aspect = useEditorStore.getState().project.aspect;
    const [w, h] = (ASPECTS[aspect] ?? ASPECTS['16:9']).preview;
    if (this.canvas.width !== w || this.canvas.height !== h) {
      this.canvas.width = w;
      this.canvas.height = h;
    }
  }

  private ensureAudio(): AudioContext | null {
    if (this.audioCtx) return this.audioCtx;
    try {
      const Ctor: typeof AudioContext | undefined =
        window.AudioContext ??
        (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (!Ctor) return null;
      const ctx = new Ctor({ latencyHint: 'interactive' });
      const master = ctx.createGain();
      master.gain.value = 1;
      master.connect(ctx.destination);
      this.audioCtx = ctx;
      this.masterGain = master;
      this.monitorConnected = true;
      return ctx;
    } catch {
      return null;
    }
  }

  private resumeAudio(): void {
    const ctx = this.ensureAudio();
    if (ctx && ctx.state === 'suspended') void ctx.resume().catch(() => undefined);
  }

  private attachAudioNodes(el: HTMLMediaElement): void {
    if (this.elementNodes.has(el)) return;
    const ctx = this.ensureAudio();
    if (!ctx || !this.masterGain) return;
    try {
      const source = ctx.createMediaElementSource(el);
      const gain = ctx.createGain();
      gain.gain.value = 0;
      source.connect(gain);
      gain.connect(this.masterGain);
      this.elementNodes.set(el, { source, gain });
    } catch {
      /* If WebAudio can't be attached, the element still plays through the default path. */
    }
  }

  private setGain(el: HTMLMediaElement, value: number): void {
    const node = this.elementNodes.get(el);
    if (node && this.audioCtx) {
      const target = Math.max(0, value);
      try {
        node.gain.gain.setTargetAtTime(target, this.audioCtx.currentTime, 0.015);
      } catch {
        node.gain.gain.value = target;
      }
    } else {
      try {
        el.volume = clamp(value, 0, 1);
      } catch {
        /* ignore */
      }
    }
  }

  private syncResources(media: MediaAsset[]): void {
    const pool = this.ensurePool();
    const ids = new Set(media.map((m) => m.id));
    // Remove stale
    for (const [id, el] of Array.from(this.videos.entries())) {
      if (!ids.has(id)) {
        el.pause();
        el.removeAttribute('src');
        el.load();
        el.remove();
        this.videos.delete(id);
        this.elementNodes.delete(el);
      }
    }
    for (const [id, el] of Array.from(this.audios.entries())) {
      if (!ids.has(id)) {
        el.pause();
        el.removeAttribute('src');
        el.load();
        el.remove();
        this.audios.delete(id);
        this.elementNodes.delete(el);
      }
    }
    for (const id of Array.from(this.images.keys())) {
      if (!ids.has(id)) this.images.delete(id);
    }
    // Add new
    for (const asset of media) {
      if (asset.type === 'image') {
        if (this.images.has(asset.id)) continue;
        const img = new Image();
        img.decoding = 'async';
        img.onload = () => {
          if (!this.playing) this.renderCurrent();
        };
        img.src = asset.url;
        this.images.set(asset.id, img);
      } else if (asset.type === 'video') {
        if (this.videos.has(asset.id)) continue;
        const video = document.createElement('video');
        video.preload = 'auto';
        video.playsInline = true;
        video.setAttribute('playsinline', '');
        video.src = asset.url;
        video.style.cssText = 'width:2px;height:2px;';
        pool.appendChild(video);
        this.videos.set(asset.id, video);
        this.attachAudioNodes(video);
        const onReady = () => {
          if (!this.playing && !this.exporting) {
            const st = useEditorStore.getState();
            this.syncMedia(st.project, st.playhead, false);
            this.renderCurrent();
          }
        };
        video.addEventListener('loadeddata', onReady);
        video.addEventListener('seeked', onReady);
        video.addEventListener('canplay', onReady);
      } else if (asset.type === 'audio') {
        if (this.audios.has(asset.id)) continue;
        const audio = document.createElement('audio');
        audio.preload = 'auto';
        audio.src = asset.url;
        pool.appendChild(audio);
        this.audios.set(asset.id, audio);
        this.attachAudioNodes(audio);
      }
    }
  }

  private syncOneMedia(
    project: Project,
    el: HTMLMediaElement,
    mediaId: string,
    kind: 'video' | 'audio',
    t: number,
    playing: boolean,
  ): void {
    const clip = activeClipForMedia(project, mediaId, t, kind);
    if (!clip) {
      if (!el.paused) el.pause();
      this.setGain(el, 0);
      return;
    }
    const track = project.tracks.find((tr) => tr.id === clip.trackId);
    const desired = clamp(
      clip.sourceStart + Math.max(0, t - clip.start) * clip.speed,
      0,
      Math.max(0, (Number.isFinite(el.duration) ? el.duration : 1e9) - 0.02),
    );
    const rate = clamp(clip.speed, 0.1, 8);
    try {
      if (el.playbackRate !== rate) el.playbackRate = rate;
    } catch {
      /* ignore */
    }
    if (playing) {
      if (Math.abs(el.currentTime - desired) > 0.32) {
        try {
          el.currentTime = desired;
        } catch {
          /* ignore */
        }
      }
      if (el.paused) {
        const p = el.play();
        if (p && typeof p.catch === 'function') p.catch(() => undefined);
      }
      const local = clamp(t - clip.start, 0, clip.duration);
      const volume = resolveAt(clip, local).volume;
      const gain =
        volume * (clip.muted ? 0 : 1) * (track?.muted ? 0 : 1) * clipFade(clip, t) * duckFactor(project, clip, t);
      this.setGain(el, gain);
    } else {
      if (!el.paused) el.pause();
      this.setGain(el, 0);
      if (Math.abs(el.currentTime - desired) > 0.025) {
        try {
          el.currentTime = desired;
        } catch {
          /* ignore */
        }
      }
    }
  }

  syncMedia(project: Project, t: number, playing: boolean): void {
    for (const [id, el] of this.videos) this.syncOneMedia(project, el, id, 'video', t, playing);
    for (const [id, el] of this.audios) this.syncOneMedia(project, el, id, 'audio', t, playing);
  }

  renderAt(ctx: CanvasRenderingContext2D, W: number, H: number, project: Project, t: number): void {
    renderFrame(ctx, W, H, { project, videos: this.videos, images: this.images }, t);
  }

  /** Renders a still frame of the current project at `time` (defaults to the playhead). */
  snapshotDataUrl(width: number, height: number, time?: number): string | null {
    const st = useEditorStore.getState();
    const duration = projectDuration(st.project);
    let t = time ?? st.playhead;
    if (t >= duration - 0.04) t = 0;
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(width));
    canvas.height = Math.max(1, Math.round(height));
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    renderFrame(ctx, canvas.width, canvas.height, { project: st.project, videos: this.videos, images: this.images }, t);
    try {
      return canvas.toDataURL('image/jpeg', 0.74);
    } catch {
      return null;
    }
  }

  renderCurrent(): void {
    if (!this.canvas || !this.ctx) return;
    const st = useEditorStore.getState();
    this.ensureCanvasSize();
    renderFrame(
      this.ctx,
      this.canvas.width,
      this.canvas.height,
      { project: st.project, videos: this.videos, images: this.images },
      st.playhead,
    );
  }

  play(): void {
    this.init();
    const st = useEditorStore.getState();
    const duration = projectDuration(st.project);
    if (duration <= 0.001) return;
    this.resumeAudio();
    let start = st.playhead;
    if (start >= duration - 0.04) start = 0;
    if (st.isPlaying) return;
    if (start !== st.playhead) useEditorStore.setState({ playhead: start });
    useEditorStore.setState({ isPlaying: true });
  }

  pause(): void {
    const st = useEditorStore.getState();
    if (st.isPlaying) useEditorStore.setState({ isPlaying: false });
    else this.pauseInternal();
  }

  toggle(): void {
    if (useEditorStore.getState().isPlaying) this.pause();
    else this.play();
  }

  private startClock(): void {
    const st = useEditorStore.getState();
    this.playing = true;
    this.clockBase = st.playhead;
    this.wallStart = performance.now();
    this.resumeAudio();
    this.syncMedia(st.project, this.clockBase, true);
    this.loop();
  }

  private pauseInternal(): void {
    this.playing = false;
    if (this.raf) cancelAnimationFrame(this.raf);
    this.raf = 0;
    const st = useEditorStore.getState();
    this.syncMedia(st.project, st.playhead, false);
    this.renderCurrent();
  }

  private loop = (): void => {
    if (!this.playing) return;
    const st = useEditorStore.getState();
    const duration = projectDuration(st.project);
    if (duration <= 0.001) {
      this.playing = false;
      useEditorStore.setState({ isPlaying: false });
      return;
    }
    const t = this.clockBase + (performance.now() - this.wallStart) / 1000;
    if (t >= duration) {
      this.playing = false;
      this.raf = 0;
      this.syncMedia(st.project, duration, false);
      useEditorStore.setState({ playhead: duration, isPlaying: false });
      this.renderCurrent();
      return;
    }
    useEditorStore.setState({ playhead: t });
    this.syncMedia(st.project, t, true);
    this.renderCurrent();
    this.raf = requestAnimationFrame(this.loop);
  };

  seek(time: number): void {
    this.init();
    const st = useEditorStore.getState();
    const duration = projectDuration(st.project);
    const t = clamp(time, 0, Math.max(0, duration));
    if (this.playing) {
      this.clockBase = t;
      this.wallStart = performance.now();
    }
    useEditorStore.setState({ playhead: t });
    this.syncMedia(st.project, t, this.playing);
    this.renderCurrent();
  }

  private async waitForMediaReady(project: Project, timeout = 5000): Promise<void> {
    const needed = new Set<string>();
    for (const c of project.clips) {
      if ((c.type === 'video' || c.type === 'audio') && c.mediaId) needed.add(c.mediaId);
    }
    const waits: Promise<void>[] = [];
    for (const id of needed) {
      const el = this.videos.get(id) ?? this.audios.get(id);
      if (!el) continue;
      if (el.readyState >= 2) continue;
      waits.push(
        new Promise<void>((resolve) => {
          let done = false;
          const finish = () => {
            if (done) return;
            done = true;
            el.removeEventListener('loadeddata', finish);
            el.removeEventListener('canplay', finish);
            el.removeEventListener('error', finish);
            resolve();
          };
          el.addEventListener('loadeddata', finish);
          el.addEventListener('canplay', finish);
          el.addEventListener('error', finish);
          window.setTimeout(finish, timeout);
          try {
            el.load();
          } catch {
            /* ignore */
          }
        }),
      );
    }
    if (waits.length) await Promise.all(waits);
  }

  private async primeForExport(project: Project): Promise<void> {
    const waits: Promise<void>[] = [];
    const prime = (el: HTMLMediaElement, mediaId: string) => {
      const clips = project.clips
        .filter((c) => c.mediaId === mediaId)
        .sort((a, b) => a.start - b.start);
      if (!clips.length) return;
      const target = clamp(clips[0].sourceStart, 0, Math.max(0, (el.duration || 1e9) - 0.02));
      try {
        el.pause();
        if (Math.abs(el.currentTime - target) < 0.01 && el.readyState >= 2) return;
        el.currentTime = target;
      } catch {
        return;
      }
      waits.push(
        new Promise<void>((resolve) => {
          let done = false;
          const finish = () => {
            if (done) return;
            done = true;
            el.removeEventListener('seeked', finish);
            resolve();
          };
          el.addEventListener('seeked', finish);
          window.setTimeout(finish, 700);
        }),
      );
    };
    for (const [id, el] of this.videos) prime(el, id);
    for (const [id, el] of this.audios) prime(el, id);
    if (waits.length) await Promise.all(waits);
  }

  async exportVideo(
    opts: ExportOptions,
    onProgress: (progress: number) => void,
    signal?: AbortSignal,
  ): Promise<ExportResult> {
    this.pause();
    if (typeof MediaRecorder === 'undefined') throw new Error('متصفحك لا يدعم تسجيل الفيديو (MediaRecorder).');
    if (!MediaRecorder.isTypeSupported(opts.mimeType)) throw new Error('صيغة التصدير غير مدعومة في هذا المتصفح.');
    this.init();
    this.exporting = true;
    const st = useEditorStore.getState();
    const project = deepClone(st.project);
    const duration = projectDuration(project);
    if (duration <= 0.001) {
      this.exporting = false;
      throw new Error('أضف مقاطع إلى التايملاين أولاً.');
    }
    try {
      await document.fonts?.ready;
    } catch {
      /* ignore */
    }
    await this.waitForMediaReady(project, 5000);
    await this.primeForExport(project);

    const audioCtx = this.ensureAudio();
    if (audioCtx && audioCtx.state === 'suspended') {
      try {
        await audioCtx.resume();
      } catch {
        /* ignore */
      }
    }
    let exportDest: MediaStreamAudioDestinationNode | null = null;
    if (audioCtx && this.masterGain) {
      try {
        exportDest = audioCtx.createMediaStreamDestination();
        this.masterGain.connect(exportDest);
        if (this.monitorConnected) {
          try {
            this.masterGain.disconnect(audioCtx.destination);
          } catch {
            /* ignore */
          }
          this.monitorConnected = false;
        }
      } catch {
        exportDest = null;
      }
    }

    const canvas = document.createElement('canvas');
    canvas.width = opts.width;
    canvas.height = opts.height;
    const ctx = canvas.getContext('2d', { alpha: false });
    if (!ctx) {
      this.exporting = false;
      throw new Error('تعذّر تهيئة محرك الرسم.');
    }

    // First frame before capture starts
    this.syncMedia(project, 0, false);
    this.renderAt(ctx, opts.width, opts.height, project, 0);

    const stream = canvas.captureStream(opts.fps);
    if (exportDest) {
      for (const track of exportDest.stream.getAudioTracks()) stream.addTrack(track);
    }
    let recorder: MediaRecorder;
    try {
      recorder = new MediaRecorder(stream, {
        mimeType: opts.mimeType,
        videoBitsPerSecond: opts.bitrate,
        audioBitsPerSecond: 192000,
      });
    } catch (err) {
      this.cleanupExport(exportDest, stream, project);
      this.exporting = false;
      throw new Error('تعذّر بدء التسجيل بهذه الصيغة: ' + (err instanceof Error ? err.message : ''));
    }
    const chunks: Blob[] = [];
    recorder.ondataavailable = (e) => {
      if (e.data && e.data.size > 0) chunks.push(e.data);
    };
    let stopResolve: (() => void) | null = null;
    const stopped = new Promise<void>((resolve) => {
      stopResolve = resolve;
    });
    recorder.onstop = () => {
      stopResolve?.();
    };
    recorder.onerror = () => {
      stopResolve?.();
    };

    let aborted = false;
    const onAbort = () => {
      aborted = true;
    };
    signal?.addEventListener('abort', onAbort);
    const abortError = () => new DOMException('تم إلغاء التصدير', 'AbortError');

    try {
      recorder.start(200);
      // Let the recorder settle on the first frame.
      await sleep(80);
      const runStart = performance.now();
      await new Promise<void>((resolve, reject) => {
        const step = () => {
          if (aborted || signal?.aborted) {
            reject(abortError());
            return;
          }
          const elapsed = (performance.now() - runStart) / 1000;
          const t = Math.min(duration, elapsed);
          this.syncMedia(project, t, true);
          this.renderAt(ctx, opts.width, opts.height, project, t);
          onProgress(clamp(t / duration, 0, 1));
          if (t >= duration) {
            resolve();
            return;
          }
          requestAnimationFrame(step);
        };
        requestAnimationFrame(step);
      });
      // Capture the tail audio/video.
      await sleep(300);
      if (aborted || signal?.aborted) throw abortError();
      if (recorder.state !== 'inactive') recorder.stop();
      await stopped;
      onProgress(1);
      const blob = new Blob(chunks, { type: opts.mimeType.split(';')[0] });
      if (!blob.size) throw new Error('لم يُنتج التصدير أي بيانات. جرّب صيغة أخرى.');
      const url = URL.createObjectURL(blob);
      return {
        url,
        blob,
        mimeType: opts.mimeType,
        width: opts.width,
        height: opts.height,
        duration,
        size: blob.size,
        format: opts.format,
      };
    } catch (err) {
      if (recorder.state !== 'inactive') {
        try {
          recorder.stop();
        } catch {
          /* ignore */
        }
        await Promise.race([stopped, sleep(1200)]);
      }
      throw err;
    } finally {
      signal?.removeEventListener('abort', onAbort);
      this.cleanupExport(exportDest, stream, project);
      this.exporting = false;
    }
  }

  private cleanupExport(
    exportDest: MediaStreamAudioDestinationNode | null,
    stream: MediaStream,
    project: Project,
  ): void {
    try {
      stream.getTracks().forEach((t) => t.stop());
    } catch {
      /* ignore */
    }
    if (exportDest && this.masterGain) {
      try {
        this.masterGain.disconnect(exportDest);
      } catch {
        /* ignore */
      }
    }
    if (this.audioCtx && this.masterGain && !this.monitorConnected) {
      try {
        this.masterGain.connect(this.audioCtx.destination);
        this.monitorConnected = true;
      } catch {
        /* ignore */
      }
    }
    for (const el of [...this.videos.values(), ...this.audios.values()]) {
      if (!el.paused) el.pause();
      this.setGain(el, 0);
    }
    const st = useEditorStore.getState();
    this.syncMedia(project, st.playhead, false);
    this.renderCurrent();
  }

  get isExporting(): boolean {
    return this.exporting;
  }
}

export const engine = new PlaybackEngine();

export const seekToClipStart = (clip: Clip): void => {
  engine.seek(clip.start);
};

export const seekToClipEnd = (clip: Clip): void => {
  engine.seek(clipEnd(clip));
};

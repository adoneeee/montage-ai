import type { MediaAsset, MediaType } from '../types';
import { dbDeleteBlob, dbPutBlob } from './db';
import { clamp, round, uid } from './utils';

export const blobStore = new Map<string, Blob>();

export const getBlob = (id: string): Blob | undefined => blobStore.get(id);

export const setBlob = (id: string, blob: Blob): void => {
  blobStore.set(id, blob);
  void dbPutBlob(id, blob);
};

export const removeStoredBlob = (id: string): void => {
  blobStore.delete(id);
  void dbDeleteBlob(id);
};

const once = <K extends keyof HTMLElementEventMap>(
  el: HTMLElement,
  event: K,
  timeout = 12000,
): Promise<void> =>
  new Promise((resolve, reject) => {
    let done = false;
    const timer = window.setTimeout(() => {
      if (done) return;
      done = true;
      cleanup();
      reject(new Error('timeout'));
    }, timeout);
    const onOk = () => {
      if (done) return;
      done = true;
      cleanup();
      resolve();
    };
    const onErr = () => {
      if (done) return;
      done = true;
      cleanup();
      reject(new Error('media error'));
    };
    const cleanup = () => {
      window.clearTimeout(timer);
      el.removeEventListener(event, onOk);
      el.removeEventListener('error', onErr);
    };
    el.addEventListener(event, onOk);
    el.addEventListener('error', onErr);
  });

export const detectKind = (file: File): MediaType | null => {
  const mime = (file.type || '').toLowerCase();
  if (mime.startsWith('video/')) return 'video';
  if (mime.startsWith('image/')) return 'image';
  if (mime.startsWith('audio/')) return 'audio';
  const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
  if (['mp4', 'mov', 'webm', 'm4v', 'ogv', 'mkv'].includes(ext)) return 'video';
  if (['png', 'jpg', 'jpeg', 'webp', 'gif', 'bmp', 'avif', 'svg'].includes(ext)) return 'image';
  if (['mp3', 'wav', 'ogg', 'm4a', 'aac', 'flac', 'opus'].includes(ext)) return 'audio';
  return null;
};

const loadImage = (url: string): Promise<HTMLImageElement> =>
  new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error('تعذّر قراءة الصورة'));
    img.src = url;
  });

interface VideoMeta {
  duration: number;
  width: number;
  height: number;
}

const probeVideo = (url: string): Promise<VideoMeta> =>
  new Promise((resolve, reject) => {
    const video = document.createElement('video');
    video.preload = 'metadata';
    video.muted = true;
    video.playsInline = true;
    let settled = false;
    const finish = (meta: VideoMeta) => {
      if (settled) return;
      settled = true;
      video.removeAttribute('src');
      video.load();
      resolve(meta);
    };
    const timer = window.setTimeout(() => {
      if (!settled) {
        settled = true;
        reject(new Error('انتهت مهلة قراءة الفيديو'));
      }
    }, 15000);
    video.onloadedmetadata = () => {
      const width = video.videoWidth || 1280;
      const height = video.videoHeight || 720;
      if (Number.isFinite(video.duration) && video.duration > 0) {
        window.clearTimeout(timer);
        finish({ duration: video.duration, width, height });
      } else {
        // Some WebM files report Infinity until we seek far ahead.
        const onDur = () => {
          if (Number.isFinite(video.duration)) {
            video.removeEventListener('durationchange', onDur);
            window.clearTimeout(timer);
            finish({ duration: video.duration, width, height });
          }
        };
        video.addEventListener('durationchange', onDur);
        try {
          video.currentTime = 1e7;
        } catch {
          window.clearTimeout(timer);
          finish({ duration: 10, width, height });
        }
      }
    };
    video.onerror = () => {
      window.clearTimeout(timer);
      reject(new Error('تعذّر قراءة الفيديو'));
    };
    video.src = url;
  });

const captureVideoThumb = (url: string, duration: number): Promise<string | undefined> =>
  new Promise((resolve) => {
    const video = document.createElement('video');
    video.preload = 'auto';
    video.muted = true;
    video.playsInline = true;
    let settled = false;
    const finish = (thumb?: string) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      video.removeAttribute('src');
      video.load();
      resolve(thumb);
    };
    const timer = window.setTimeout(() => finish(undefined), 9000);
    const draw = () => {
      try {
        const w = 360;
        const h = Math.max(1, Math.round((w * (video.videoHeight || 9)) / (video.videoWidth || 16)));
        const canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) return finish(undefined);
        ctx.drawImage(video, 0, 0, w, h);
        finish(canvas.toDataURL('image/jpeg', 0.72));
      } catch {
        finish(undefined);
      }
    };
    video.onloadeddata = () => {
      const target = Math.min(Math.max(0.05, duration * 0.08), 0.8);
      if (Math.abs(video.currentTime - target) < 0.02) {
        draw();
      } else {
        video.onseeked = draw;
        try {
          video.currentTime = target;
        } catch {
          draw();
        }
      }
    };
    video.onerror = () => finish(undefined);
    video.src = url;
  });

const imageThumb = (img: HTMLImageElement, maxW = 360): string => {
  const ratio = img.naturalHeight / Math.max(1, img.naturalWidth);
  const w = Math.min(maxW, img.naturalWidth || maxW);
  const h = Math.max(1, Math.round(w * ratio));
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (ctx) ctx.drawImage(img, 0, 0, w, h);
  return canvas.toDataURL('image/jpeg', 0.74);
};

export const extractPeaks = async (blob: Blob, buckets = 180): Promise<number[]> => {
  try {
    const arrayBuffer = await blob.arrayBuffer();
    const OfflineCtor: typeof OfflineAudioContext | undefined =
      window.OfflineAudioContext ??
      (window as unknown as { webkitOfflineAudioContext?: typeof OfflineAudioContext }).webkitOfflineAudioContext;
    if (!OfflineCtor) return [];
    const ctx = new OfflineCtor(1, 1, 44100);
    const audio = await ctx.decodeAudioData(arrayBuffer.slice(0));
    const length = audio.length;
    const channels = audio.numberOfChannels;
    const peaks: number[] = [];
    let max = 0;
    for (let i = 0; i < buckets; i++) {
      const from = Math.floor((i / buckets) * length);
      const to = Math.max(from + 1, Math.floor(((i + 1) / buckets) * length));
      let peak = 0;
      const step = Math.max(1, Math.floor((to - from) / 400));
      for (let ch = 0; ch < channels; ch++) {
        const data = audio.getChannelData(ch);
        for (let j = from; j < to && j < length; j += step) {
          const v = Math.abs(data[j]);
          if (v > peak) peak = v;
        }
      }
      peaks.push(peak);
      if (peak > max) max = peak;
    }
    return max > 0 ? peaks.map((p) => round(clamp(p / max, 0, 1), 3)) : [];
  } catch {
    return [];
  }
};

/**
 * Tempo/beat estimation from the waveform peaks. Uses the autocorrelation of the
 * onset envelope to find the dominant period, then picks the best beat phase.
 */
export const detectBeats = (
  peaks: number[] | undefined,
  duration: number,
): { bpm: number; beats: number[] } | null => {
  if (!peaks || peaks.length < 24 || duration < 1.2) return null;
  const n = peaks.length;
  const env: number[] = new Array(n);
  for (let i = 0; i < n; i++) env[i] = Math.max(0, peaks[i] - (i > 0 ? peaks[i - 1] : peaks[i]));
  const fps = n / duration;
  const envAt = (x: number): number => {
    if (x < 0 || x > n - 1) return 0;
    const i0 = Math.floor(x);
    const f = x - i0;
    return (env[i0] ?? 0) * (1 - f) + (env[Math.min(n - 1, i0 + 1)] ?? 0) * f;
  };
  const lagMin = Math.max(1, Math.round((fps * 60) / 180));
  const lagMax = Math.max(lagMin + 1, Math.round((fps * 60) / 60));
  const scoreLag = (lag: number): number => {
    let score = 0;
    let count = 0;
    for (let i = 0; i + lag < n; i++) {
      score += env[i] * envAt(i + lag);
      count++;
    }
    return score / Math.max(1, count);
  };
  let bestLag = lagMin;
  let bestScore = -1;
  for (let lag = lagMin; lag <= lagMax; lag++) {
    let score = scoreLag(lag);
    const bpm = (60 * fps) / lag;
    if (bpm >= 85 && bpm <= 160) score *= 1.12;
    if (score > bestScore) {
      bestScore = score;
      bestLag = lag;
    }
  }
  if (bestScore <= 0) return null;
  // Refine the period with fractional lags.
  let bestLagF = bestLag;
  let bestF = -1;
  for (let lagF = bestLag - 0.7; lagF <= bestLag + 0.7; lagF += 0.05) {
    let score = 0;
    let count = 0;
    for (let i = 0; i + lagF < n; i++) {
      score += env[i] * envAt(i + lagF);
      count++;
    }
    score /= Math.max(1, count);
    if (score > bestF) {
      bestF = score;
      bestLagF = lagF;
    }
  }
  const period = bestLagF / fps;
  const bpm = Math.round(60 / period);
  // Phase search: maximize onset energy on beat positions.
  let bestPhase = 0;
  let bestPhaseScore = -1;
  const steps = Math.max(8, Math.round(bestLagF * 2));
  for (let s = 0; s < steps; s++) {
    const phase = (s / steps) * bestLagF;
    let sum = 0;
    for (let pos = phase, guard = 0; pos < n && guard < 400; pos += bestLagF, guard++) {
      const idx = Math.round(pos);
      let local = 0;
      for (let d = -1; d <= 1; d++) {
        const j = idx + d;
        if (j >= 0 && j < n) local = Math.max(local, env[j]);
      }
      sum += local;
    }
    if (sum > bestPhaseScore) {
      bestPhaseScore = sum;
      bestPhase = phase;
    }
  }
  const beats: number[] = [];
  for (let pos = bestPhase, guard = 0; pos < n && guard < 400; pos += bestLagF, guard++) {
    const idx = Math.round(pos);
    let best = idx;
    let bestVal = -1;
    for (let d = -1; d <= 1; d++) {
      const j = idx + d;
      if (j >= 0 && j < n && env[j] > bestVal) {
        bestVal = env[j];
        best = j;
      }
    }
    const t = round((best / n) * duration, 3);
    if (t >= 0 && t <= duration) beats.push(t);
  }
  return beats.length >= 2 ? { bpm: Math.max(40, Math.min(220, bpm)), beats } : null;
};

export const makeAsset = async (params: {
  name: string;
  type: MediaType;
  mime: string;
  blob: Blob;
  duration?: number;
  width?: number;
  height?: number;
  thumb?: string;
  peaks?: number[];
  bpm?: number;
  beats?: number[];
  isDemo?: boolean;
  skipDb?: boolean;
}): Promise<MediaAsset> => {
  const id = uid('media');
  if (!params.skipDb) setBlob(id, params.blob);
  else blobStore.set(id, params.blob);
  const url = URL.createObjectURL(params.blob);
  return {
    id,
    name: params.name,
    type: params.type,
    mime: params.mime || params.blob.type || 'application/octet-stream',
    size: params.blob.size,
    duration: round(params.duration ?? 0, 3),
    width: params.width ?? 0,
    height: params.height ?? 0,
    url,
    thumb: params.thumb,
    peaks: params.peaks,
    bpm: params.bpm,
    beats: params.beats,
    createdAt: Date.now(),
    isDemo: params.isDemo,
  };
};

export const importMediaFile = async (file: File): Promise<MediaAsset> => {
  const kind = detectKind(file);
  if (!kind) throw new Error(`صيغة غير مدعومة: ${file.name}`);
  if (kind === 'image') {
    const url = URL.createObjectURL(file);
    try {
      const img = await loadImage(url);
      return await makeAsset({
        name: file.name,
        type: 'image',
        mime: file.type || 'image/*',
        blob: file,
        width: img.naturalWidth,
        height: img.naturalHeight,
        duration: 0,
        thumb: imageThumb(img),
      });
    } finally {
      URL.revokeObjectURL(url);
    }
  }
  if (kind === 'video') {
    const url = URL.createObjectURL(file);
    try {
      const meta = await probeVideo(url);
      const thumb = await captureVideoThumb(url, meta.duration);
      return await makeAsset({
        name: file.name,
        type: 'video',
        mime: file.type || 'video/mp4',
        blob: file,
        duration: meta.duration,
        width: meta.width,
        height: meta.height,
        thumb,
      });
    } finally {
      URL.revokeObjectURL(url);
    }
  }
  // audio
  const peaks = await extractPeaks(file);
  let duration = 0;
  const url = URL.createObjectURL(file);
  try {
    duration = await new Promise<number>((resolve) => {
      const audio = document.createElement('audio');
      audio.preload = 'metadata';
      const timer = window.setTimeout(() => resolve(0), 6000);
      audio.onloadedmetadata = () => {
        window.clearTimeout(timer);
        resolve(Number.isFinite(audio.duration) ? audio.duration : 0);
      };
      audio.onerror = () => {
        window.clearTimeout(timer);
        resolve(0);
      };
      audio.src = url;
    });
  } finally {
    URL.revokeObjectURL(url);
  }
  const finalDuration = duration || 10;
  const beatInfo = detectBeats(peaks, finalDuration);
  return makeAsset({
    name: file.name,
    type: 'audio',
    mime: file.type || 'audio/mpeg',
    blob: file,
    duration: finalDuration,
    peaks,
    bpm: beatInfo?.bpm,
    beats: beatInfo?.beats,
  });
};

/* ------------------------------------------------------------------ */
/* Demo content generation (all local, no network)                     */
/* ------------------------------------------------------------------ */

const seeded = (seed: number) => {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
};

const roundRectPath = (
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number,
) => {
  const rr = Math.min(r, w / 2, h / 2);
  ctx.beginPath();
  ctx.moveTo(x + rr, y);
  ctx.arcTo(x + w, y, x + w, y + h, rr);
  ctx.arcTo(x + w, y + h, x, y + h, rr);
  ctx.arcTo(x, y + h, x, y, rr);
  ctx.arcTo(x, y, x + w, y, rr);
  ctx.closePath();
};

const drawGrain = (ctx: CanvasRenderingContext2D, w: number, h: number, count: number, alpha: number, seed: number) => {
  const rand = seeded(seed);
  for (let i = 0; i < count; i++) {
    ctx.fillStyle = rand() > 0.5 ? `rgba(255,255,255,${alpha * rand()})` : `rgba(0,0,0,${alpha * rand()})`;
    const s = rand() * 1.8 + 0.4;
    ctx.fillRect(rand() * w, rand() * h, s, s);
  }
};

export type SceneKind = 'sunset' | 'night' | 'ocean' | 'forest';

const drawDemoScene = (ctx: CanvasRenderingContext2D, w: number, h: number, kind: SceneKind) => {
  const rand = seeded(kind === 'sunset' ? 11 : kind === 'night' ? 23 : kind === 'ocean' ? 37 : 53);
  if (kind === 'sunset') {
    const sky = ctx.createLinearGradient(0, 0, 0, h);
    sky.addColorStop(0, '#170f3a');
    sky.addColorStop(0.32, '#55256b');
    sky.addColorStop(0.58, '#c9485a');
    sky.addColorStop(0.78, '#ff9a52');
    sky.addColorStop(1, '#ffd98a');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, w, h);
    const sunX = w * 0.67;
    const sunY = h * 0.53;
    const glow = ctx.createRadialGradient(sunX, sunY, 10, sunX, sunY, h * 0.62);
    glow.addColorStop(0, 'rgba(255,240,190,0.95)');
    glow.addColorStop(0.14, 'rgba(255,190,110,0.65)');
    glow.addColorStop(0.45, 'rgba(255,120,90,0.22)');
    glow.addColorStop(1, 'rgba(255,120,90,0)');
    ctx.fillStyle = glow;
    ctx.fillRect(0, 0, w, h);
    ctx.fillStyle = '#fff3c4';
    ctx.beginPath();
    ctx.arc(sunX, sunY, h * 0.085, 0, Math.PI * 2);
    ctx.fill();
    // Clouds
    for (let i = 0; i < 7; i++) {
      const cx = rand() * w;
      const cy = h * (0.2 + rand() * 0.3);
      const cw = w * (0.12 + rand() * 0.2);
      ctx.fillStyle = `rgba(255,170,130,${0.06 + rand() * 0.1})`;
      ctx.beginPath();
      ctx.ellipse(cx, cy, cw, h * 0.018, 0, 0, Math.PI * 2);
      ctx.fill();
    }
    const layers = [
      { base: 0.66, amp: 0.12, color: '#5a2557' },
      { base: 0.75, amp: 0.1, color: '#341338' },
      { base: 0.86, amp: 0.08, color: '#14081c' },
    ];
    layers.forEach((layer, idx) => {
      ctx.fillStyle = layer.color;
      ctx.beginPath();
      ctx.moveTo(0, h);
      const steps = 9;
      for (let i = 0; i <= steps; i++) {
        const x = (i / steps) * w;
        const peak = Math.sin(i * 1.7 + idx * 2.1) * 0.5 + 0.5;
        const y = h * (layer.base - layer.amp * peak * (0.6 + rand() * 0.4));
        ctx.lineTo(x, y);
      }
      ctx.lineTo(w, h);
      ctx.closePath();
      ctx.fill();
    });
    drawGrain(ctx, w, h, 1400, 0.05, 7);
  } else if (kind === 'night') {
    const sky = ctx.createLinearGradient(0, 0, 0, h);
    sky.addColorStop(0, '#02030a');
    sky.addColorStop(0.5, '#0a1430');
    sky.addColorStop(0.85, '#1d3157');
    sky.addColorStop(1, '#2c4269');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, w, h);
    for (let i = 0; i < 190; i++) {
      const x = rand() * w;
      const y = rand() * h * 0.72;
      const r = rand() * 1.9 + 0.4;
      ctx.fillStyle = `rgba(255,255,255,${0.25 + rand() * 0.65})`;
      ctx.beginPath();
      ctx.arc(x, y, r, 0, Math.PI * 2);
      ctx.fill();
    }
    const moonX = w * 0.76;
    const moonY = h * 0.25;
    const moonGlow = ctx.createRadialGradient(moonX, moonY, 10, moonX, moonY, h * 0.38);
    moonGlow.addColorStop(0, 'rgba(200,225,255,0.5)');
    moonGlow.addColorStop(0.25, 'rgba(140,180,255,0.18)');
    moonGlow.addColorStop(1, 'rgba(140,180,255,0)');
    ctx.fillStyle = moonGlow;
    ctx.fillRect(0, 0, w, h);
    ctx.fillStyle = '#eef4ff';
    ctx.beginPath();
    ctx.arc(moonX, moonY, h * 0.068, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = 'rgba(170,190,230,0.35)';
    ctx.beginPath();
    ctx.arc(moonX - 20, moonY - 12, 16, 0, Math.PI * 2);
    ctx.arc(moonX + 24, moonY + 18, 11, 0, Math.PI * 2);
    ctx.fill();
    // Skyline
    let x = -20;
    while (x < w) {
      const bw = 50 + rand() * 90;
      const bh = h * (0.12 + rand() * 0.24);
      const by = h - bh;
      ctx.fillStyle = '#070c1a';
      ctx.fillRect(x, by, bw, bh);
      ctx.fillStyle = '#0b1224';
      ctx.fillRect(x + bw * 0.15, by - 14, bw * 0.7, 14);
      for (let wy = by + 18; wy < h - 18; wy += 24) {
        for (let wx = x + 12; wx < x + bw - 12; wx += 20) {
          if (rand() > 0.62) {
            ctx.fillStyle = `rgba(255,205,110,${0.35 + rand() * 0.55})`;
            ctx.fillRect(wx, wy, 7, 10);
          }
        }
      }
      x += bw + 6;
    }
    const haze = ctx.createLinearGradient(0, h * 0.72, 0, h);
    haze.addColorStop(0, 'rgba(40,70,120,0)');
    haze.addColorStop(1, 'rgba(20,35,70,0.55)');
    ctx.fillStyle = haze;
    ctx.fillRect(0, h * 0.72, w, h * 0.28);
    drawGrain(ctx, w, h, 1200, 0.045, 9);
  } else if (kind === 'ocean') {
    const sky = ctx.createLinearGradient(0, 0, 0, h * 0.56);
    sky.addColorStop(0, '#0b2236');
    sky.addColorStop(0.55, '#2a6f8f');
    sky.addColorStop(1, '#8fd3e8');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, w, h * 0.56);
    const sunX = w * 0.32;
    const sunY = h * 0.44;
    const glow = ctx.createRadialGradient(sunX, sunY, 10, sunX, sunY, h * 0.5);
    glow.addColorStop(0, 'rgba(255,250,220,0.95)');
    glow.addColorStop(0.16, 'rgba(255,225,160,0.55)');
    glow.addColorStop(0.5, 'rgba(255,210,150,0.12)');
    glow.addColorStop(1, 'rgba(255,210,150,0)');
    ctx.fillStyle = glow;
    ctx.fillRect(0, 0, w, h * 0.7);
    ctx.fillStyle = '#fff8dc';
    ctx.beginPath();
    ctx.arc(sunX, sunY, h * 0.072, 0, Math.PI * 2);
    ctx.fill();
    const sea = ctx.createLinearGradient(0, h * 0.55, 0, h);
    sea.addColorStop(0, '#2b7b97');
    sea.addColorStop(0.4, '#14506c');
    sea.addColorStop(1, '#072235');
    ctx.fillStyle = sea;
    ctx.fillRect(0, h * 0.56, w, h * 0.44);
    // sun reflection
    for (let i = 0; i < 26; i++) {
      const y = h * 0.57 + i * (h * 0.016);
      const width = w * (0.03 + rand() * 0.1) * (1 - i / 40);
      ctx.fillStyle = `rgba(255,230,170,${0.35 - i * 0.01})`;
      ctx.fillRect(sunX - width / 2 + (rand() - 0.5) * 80, y, width, 4);
    }
    // waves
    for (let i = 0; i < 34; i++) {
      const y = h * (0.58 + rand() * 0.4);
      const x = rand() * w;
      const len = w * (0.04 + rand() * 0.14);
      ctx.strokeStyle = `rgba(255,255,255,${0.05 + rand() * 0.16})`;
      ctx.lineWidth = 2 + rand() * 3;
      ctx.beginPath();
      ctx.moveTo(x, y);
      ctx.quadraticCurveTo(x + len / 2, y - 8 - rand() * 8, x + len, y);
      ctx.stroke();
    }
    // birds
    ctx.strokeStyle = 'rgba(15,35,45,0.6)';
    ctx.lineWidth = 3;
    for (let i = 0; i < 5; i++) {
      const bx = w * (0.55 + rand() * 0.35);
      const by = h * (0.18 + rand() * 0.2);
      const s = 14 + rand() * 14;
      ctx.beginPath();
      ctx.moveTo(bx - s, by);
      ctx.quadraticCurveTo(bx - s / 2, by - s * 0.7, bx, by);
      ctx.quadraticCurveTo(bx + s / 2, by - s * 0.7, bx + s, by);
      ctx.stroke();
    }
    drawGrain(ctx, w, h, 1200, 0.045, 13);
  } else {
    const sky = ctx.createLinearGradient(0, 0, 0, h);
    sky.addColorStop(0, '#05120d');
    sky.addColorStop(0.45, '#123a2c');
    sky.addColorStop(0.8, '#5d9a82');
    sky.addColorStop(1, '#cfe4d6');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, w, h);
    // light rays
    ctx.save();
    ctx.globalAlpha = 0.08;
    ctx.fillStyle = '#eafff2';
    for (let i = 0; i < 6; i++) {
      ctx.beginPath();
      ctx.moveTo(w * 0.62, -40);
      ctx.lineTo(w * (0.45 + i * 0.09), h);
      ctx.lineTo(w * (0.5 + i * 0.09), h);
      ctx.closePath();
      ctx.fill();
    }
    ctx.restore();
    // mist
    for (let i = 0; i < 9; i++) {
      ctx.fillStyle = `rgba(210,235,220,${0.04 + rand() * 0.08})`;
      ctx.beginPath();
      ctx.ellipse(rand() * w, h * (0.35 + rand() * 0.4), w * (0.2 + rand() * 0.3), h * 0.035, 0, 0, Math.PI * 2);
      ctx.fill();
    }
    const treeLayer = (baseY: number, height: number, color: string, count: number) => {
      for (let i = 0; i < count; i++) {
        const tx = rand() * w;
        const th = height * (0.7 + rand() * 0.6);
        const tw = th * 0.36;
        ctx.fillStyle = color;
        ctx.beginPath();
        ctx.moveTo(tx, baseY - th);
        ctx.lineTo(tx - tw / 2, baseY);
        ctx.lineTo(tx + tw / 2, baseY);
        ctx.closePath();
        ctx.fill();
        ctx.fillRect(tx - tw * 0.05, baseY, tw * 0.1, th * 0.1);
      }
    };
    treeLayer(h * 0.78, h * 0.42, 'rgba(14,48,38,0.75)', 26);
    treeLayer(h * 0.92, h * 0.55, 'rgba(7,28,22,0.9)', 20);
    ctx.fillStyle = '#04120e';
    ctx.fillRect(0, h * 0.94, w, h * 0.06);
    const mistBottom = ctx.createLinearGradient(0, h * 0.6, 0, h);
    mistBottom.addColorStop(0, 'rgba(190,225,205,0)');
    mistBottom.addColorStop(1, 'rgba(190,225,205,0.25)');
    ctx.fillStyle = mistBottom;
    ctx.fillRect(0, h * 0.6, w, h * 0.4);
    drawGrain(ctx, w, h, 1400, 0.05, 17);
  }
};

export const createDemoScene = async (kind: SceneKind, name: string): Promise<MediaAsset> => {
  const w = 1600;
  const h = 900;
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas not supported');
  drawDemoScene(ctx, w, h, kind);
  const blob = await new Promise<Blob>((resolve, reject) => {
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('toBlob failed'))), 'image/jpeg', 0.92);
  });
  const tc = document.createElement('canvas');
  tc.width = 360;
  tc.height = 203;
  tc.getContext('2d')?.drawImage(canvas, 0, 0, 360, 203);
  const thumb = tc.toDataURL('image/jpeg', 0.74);
  return makeAsset({
    name,
    type: 'image',
    mime: 'image/jpeg',
    blob,
    width: w,
    height: h,
    duration: 0,
    thumb,
    isDemo: true,
  });
};

export const createGradientAsset = async (
  label: string,
  from: string,
  to: string,
  angle: number,
): Promise<MediaAsset> => {
  const w = 1600;
  const h = 900;
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas not supported');
  const rad = (angle * Math.PI) / 180;
  const x1 = w / 2 - (Math.cos(rad) * w) / 2;
  const y1 = h / 2 - (Math.sin(rad) * h) / 2;
  const x2 = w / 2 + (Math.cos(rad) * w) / 2;
  const y2 = h / 2 + (Math.sin(rad) * h) / 2;
  const g = ctx.createLinearGradient(x1, y1, x2, y2);
  g.addColorStop(0, from);
  g.addColorStop(1, to);
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, w, h);
  const glow = ctx.createRadialGradient(w * 0.28, h * 0.22, 20, w * 0.28, h * 0.22, w * 0.6);
  glow.addColorStop(0, 'rgba(255,255,255,0.22)');
  glow.addColorStop(1, 'rgba(255,255,255,0)');
  ctx.fillStyle = glow;
  ctx.fillRect(0, 0, w, h);
  drawGrain(ctx, w, h, 1100, 0.035, 31);
  const blob = await new Promise<Blob>((resolve, reject) => {
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('toBlob failed'))), 'image/jpeg', 0.92);
  });
  const tc = document.createElement('canvas');
  tc.width = 360;
  tc.height = 203;
  tc.getContext('2d')?.drawImage(canvas, 0, 0, 360, 203);
  return makeAsset({
    name: `خلفية · ${label}`,
    type: 'image',
    mime: 'image/jpeg',
    blob,
    width: w,
    height: h,
    duration: 0,
    thumb: tc.toDataURL('image/jpeg', 0.74),
  });
};

/* ------------------------- Demo music (synth) ------------------------- */

const encodeWav = (left: Float32Array, right: Float32Array, sampleRate: number): Blob => {
  const length = left.length;
  const buffer = new ArrayBuffer(44 + length * 4);
  const view = new DataView(buffer);
  const writeStr = (offset: number, s: string) => {
    for (let i = 0; i < s.length; i++) view.setUint8(offset + i, s.charCodeAt(i));
  };
  writeStr(0, 'RIFF');
  view.setUint32(4, 36 + length * 4, true);
  writeStr(8, 'WAVE');
  writeStr(12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 2, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 4, true);
  view.setUint16(32, 4, true);
  view.setUint16(34, 16, true);
  writeStr(36, 'data');
  view.setUint32(40, length * 4, true);
  let offset = 44;
  for (let i = 0; i < length; i++) {
    view.setInt16(offset, Math.max(-1, Math.min(1, left[i])) * 0x7fff, true);
    view.setInt16(offset + 2, Math.max(-1, Math.min(1, right[i])) * 0x7fff, true);
    offset += 4;
  }
  return new Blob([buffer], { type: 'audio/wav' });
};

const smoothstep = (x: number, a: number, b: number): number => {
  const t = clamp((x - a) / (b - a), 0, 1);
  return t * t * (3 - 2 * t);
};

export const createDemoMusic = async (): Promise<MediaAsset> => {
  const sampleRate = 44100;
  const duration = 16;
  const total = sampleRate * duration;
  const left = new Float32Array(total);
  const right = new Float32Array(total);
  const chords: { notes: number[]; bass: number }[] = [
    { notes: [261.63, 329.63, 392.0, 523.25], bass: 130.81 }, // C
    { notes: [220.0, 261.63, 329.63, 440.0], bass: 110.0 }, // Am
    { notes: [174.61, 220.0, 261.63, 349.23], bass: 87.31 }, // F
    { notes: [196.0, 246.94, 293.66, 392.0], bass: 98.0 }, // G
  ];
  const chordLen = 4;
  // Pads
  for (let c = 0; c < chords.length; c++) {
    const t0 = c * chordLen;
    const t1 = t0 + chordLen;
    const from = Math.floor(t0 * sampleRate);
    const to = Math.min(total, Math.floor(t1 * sampleRate));
    chords[c].notes.forEach((f, idx) => {
      const pan = [-0.35, 0.25, -0.15, 0.4][idx] ?? 0;
      for (let i = from; i < to; i++) {
        const t = i / sampleRate;
        const env = smoothstep(t, t0, t0 + 0.9) * (1 - smoothstep(t, t1 - 1.4, t1));
        const base =
          Math.sin(2 * Math.PI * f * t) * 0.075 +
          Math.sin(2 * Math.PI * f * 1.0035 * t + 0.6) * 0.045 +
          Math.sin(2 * Math.PI * (f / 2) * t) * 0.03;
        left[i] += base * env * (1 - pan * 0.5);
        right[i] += base * env * (1 + pan * 0.5);
      }
    });
    // Bass plucks every 2s
    for (let b = 0; b < 2; b++) {
      const start = Math.floor((t0 + b * 2) * sampleRate);
      const len = Math.floor(2 * sampleRate);
      for (let j = 0; j < len && start + j < total; j++) {
        const dt = j / sampleRate;
        const env = Math.exp(-2.6 * dt) * smoothstep(dt, 0, 0.03);
        const v = Math.sin(2 * Math.PI * chords[c].bass * dt) * 0.22 * env;
        left[start + j] += v;
        right[start + j] += v;
      }
    }
    // Arpeggio / pluck every 0.5s
    const pattern = [0, 1, 2, 3, 2, 1, 2, 3];
    for (let step = 0; step < 8; step++) {
      const noteF = chords[c].notes[pattern[step]] * 2;
      const start = Math.floor((t0 + step * 0.5) * sampleRate);
      const len = Math.floor(1.4 * sampleRate);
      const pan = step % 2 === 0 ? -0.3 : 0.3;
      for (let j = 0; j < len && start + j < total; j++) {
        const dt = j / sampleRate;
        const env = Math.exp(-4.2 * dt) * smoothstep(dt, 0, 0.012);
        const v =
          (Math.sin(2 * Math.PI * noteF * dt) * 0.07 + Math.sin(2 * Math.PI * noteF * 2 * dt) * 0.02) * env;
        left[start + j] += v * (1 - pan * 0.6);
        right[start + j] += v * (1 + pan * 0.6);
      }
    }
    // Soft bell at chord start
    const bellF = chords[c].notes[3] * 4;
    const bellStart = Math.floor(t0 * sampleRate);
    const bellLen = Math.floor(2.4 * sampleRate);
    for (let j = 0; j < bellLen && bellStart + j < total; j++) {
      const dt = j / sampleRate;
      const env = Math.exp(-2.4 * dt) * smoothstep(dt, 0, 0.01);
      const v = (Math.sin(2 * Math.PI * bellF * dt) * 0.03 + Math.sin(2 * Math.PI * bellF * 2.01 * dt) * 0.008) * env;
      left[bellStart + j] += v;
      right[bellStart + j] += v;
    }
  }
  // Global fades + gentle saturation
  let max = 0;
  for (let i = 0; i < total; i++) {
    const t = i / sampleRate;
    const g = smoothstep(t, 0, 0.5) * (1 - smoothstep(t, duration - 1.4, duration));
    left[i] = Math.tanh(left[i] * 1.15) * g;
    right[i] = Math.tanh(right[i] * 1.15) * g;
    max = Math.max(max, Math.abs(left[i]), Math.abs(right[i]));
  }
  if (max > 0.9) {
    const k = 0.9 / max;
    for (let i = 0; i < total; i++) {
      left[i] *= k;
      right[i] *= k;
    }
  }
  const blob = encodeWav(left, right, sampleRate);
  const buckets = 220;
  const peaks: number[] = [];
  let peakMax = 0;
  for (let i = 0; i < buckets; i++) {
    const from = Math.floor((i / buckets) * total);
    const to = Math.floor(((i + 1) / buckets) * total);
    let p = 0;
    const step = Math.max(1, Math.floor((to - from) / 300));
    for (let j = from; j < to; j += step) p = Math.max(p, Math.abs(left[j]), Math.abs(right[j]));
    peaks.push(p);
    peakMax = Math.max(peakMax, p);
  }
  const normalizedPeaks = peakMax > 0 ? peaks.map((p) => round(p / peakMax, 3)) : [];
  const beatInfo = detectBeats(normalizedPeaks, duration);
  return makeAsset({
    name: 'موسيقى تجريبية · Ambient Waves',
    type: 'audio',
    mime: 'audio/wav',
    blob,
    duration,
    peaks: normalizedPeaks,
    bpm: beatInfo?.bpm,
    beats: beatInfo?.beats,
    isDemo: true,
  });
};

export { roundRectPath };

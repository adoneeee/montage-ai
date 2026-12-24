import type { AnimId, Clip, MaskId, Project, TransitionId } from '../types';
import { EMOJI_FONT, FILTER_MAP, fontCss } from './constants';
import { resolveAt, type EffectiveProps } from './timeline';
import { clamp, withAlpha } from './utils';

export interface RenderResources {
  project: Project;
  videos: Map<string, HTMLVideoElement>;
  images: Map<string, HTMLImageElement>;
}

interface AnimState {
  alpha: number;
  dx: number;
  dy: number;
  scale: number;
  rot: number;
}

/** Per-draw transform modifier used by transitions and time-based effects. */
interface DrawMod {
  alpha: number;
  dx: number;
  dy: number;
  scale: number;
  rot: number;
  blur: number;
  /** 0..1 horizontal slice displacement (glitch). */
  slice: number;
  /** Iris radius in canvas pixels; 0 = disabled. */
  circle: number;
}

const newMod = (): DrawMod => ({ alpha: 1, dx: 0, dy: 0, scale: 1, rot: 0, blur: 0, slice: 0, circle: 0 });

const easeOutCubic = (p: number): number => 1 - (1 - p) ** 3;
const easeInCubic = (p: number): number => p ** 3;
const easeInOut = (p: number): number => p * p * (3 - 2 * p);
const easeOutBack = (p: number): number => {
  const c1 = 1.70158;
  const c3 = c1 + 1;
  return 1 + c3 * (p - 1) ** 3 + c1 * (p - 1) ** 2;
};

const hashStr = (s: string): number => {
  let h = 0;
  for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0;
  return Math.abs(h) % 9973;
};

const rand = (seed: number, n: number): number => {
  const x = Math.sin(seed * 12.9898 + n * 78.233) * 43758.5453;
  return x - Math.floor(x);
};

const applyAnim = (state: AnimState, anim: AnimId, pRaw: number, W: number, H: number): void => {
  if (anim === 'none') return;
  const p = clamp(pRaw, 0, 1);
  const e = easeOutCubic(p);
  switch (anim) {
    case 'fade':
      state.alpha *= p;
      break;
    case 'slideLeft':
      state.dx += (e - 1) * W;
      break;
    case 'slideRight':
      state.dx += (1 - e) * W;
      break;
    case 'slideUp':
      state.dy += (1 - e) * H;
      break;
    case 'slideDown':
      state.dy += (e - 1) * H;
      break;
    case 'zoomIn':
      state.scale *= 0.82 + 0.18 * e;
      state.alpha *= Math.min(1, p * 2.5);
      break;
    case 'zoomOut':
      state.scale *= 1.18 - 0.18 * e;
      state.alpha *= Math.min(1, p * 2.5);
      break;
    case 'pop': {
      const b = easeOutBack(p);
      state.scale *= Math.max(0.001, b);
      state.alpha *= Math.min(1, p * 3);
      break;
    }
    case 'spin':
      state.rot += (1 - e) * -Math.PI;
      state.alpha *= Math.min(1, p * 2.5);
      break;
    case 'bounce':
      state.dy -= Math.abs(Math.sin(p * Math.PI * 2.5)) * (1 - p) * 0.08 * H;
      state.alpha *= Math.min(1, p * 3);
      break;
    default:
      break;
  }
};

export const computeAnim = (clip: Clip, local: number, W: number, H: number): AnimState => {
  const state: AnimState = { alpha: 1, dx: 0, dy: 0, scale: 1, rot: 0 };
  const dur = Math.max(0.02, Math.min(clip.animDur, clip.duration / 2));
  if (clip.animIn !== 'none') {
    // At the exact first frame, sample slightly into the entrance so previews and
    // thumbnails don't flash pure black/empty.
    const entranceLocal = local < 0.0005 ? Math.min(dur * 0.4, 0.14) : local;
    applyAnim(state, clip.animIn, entranceLocal / dur, W, H);
  }
  if (clip.animOut !== 'none') {
    const remaining = clip.duration - local;
    applyAnim(state, clip.animOut, remaining / dur, W, H);
  }
  return state;
};

/* ------------------------------------------------------------------ */
/* Transitions                                                         */
/* ------------------------------------------------------------------ */

/**
 * Returns the transform modifier for the incoming (`role = 'in'`) or outgoing
 * (`role = 'out'`) clip at progress `pRaw` (0 → 1) of a transition.
 */
const transitionMod = (
  type: TransitionId,
  pRaw: number,
  role: 'in' | 'out',
  W: number,
  H: number,
  flash: { v: number },
): DrawMod => {
  const mod = newMod();
  const p = clamp(pRaw, 0, 1);
  const e = easeInOut(p);
  switch (type) {
    case 'fade':
      mod.alpha = role === 'in' ? p : 1 - p;
      break;
    case 'slideLeft':
      mod.dx = role === 'in' ? (1 - e) * W : -e * W;
      break;
    case 'slideRight':
      mod.dx = role === 'in' ? -(1 - e) * W : e * W;
      break;
    case 'slideUp':
      mod.dy = role === 'in' ? (1 - e) * H : -e * H;
      break;
    case 'slideDown':
      mod.dy = role === 'in' ? -(1 - e) * H : e * H;
      break;
    case 'zoom':
      if (role === 'in') {
        mod.scale = 0.72 + 0.28 * e;
        mod.alpha = Math.min(1, p * 1.8);
      } else {
        mod.scale = 1 + 0.35 * e;
        mod.alpha = 1 - p;
      }
      break;
    case 'spin':
      if (role === 'in') {
        mod.rot = (1 - e) * -Math.PI * 0.5;
        mod.scale = 0.7 + 0.3 * e;
        mod.alpha = Math.min(1, p * 2);
      } else {
        mod.rot = e * Math.PI * 0.5;
        mod.scale = 1 - 0.15 * e;
        mod.alpha = 1 - p;
      }
      break;
    case 'flash':
      flash.v = Math.max(flash.v, Math.sin(Math.PI * p));
      break;
    case 'glitch':
      if (role === 'in') {
        mod.alpha = p < 0.35 ? p / 0.35 : 1;
        mod.slice = 1 - p;
      } else {
        mod.slice = p;
      }
      break;
    case 'whipLeft':
      if (role === 'in') {
        mod.dx = (1 - easeOutCubic(p)) * W;
        mod.blur = (1 - p) * 10;
      } else {
        mod.dx = -easeInCubic(p) * W;
        mod.blur = p * 10;
      }
      break;
    case 'whipRight':
      if (role === 'in') {
        mod.dx = -(1 - easeOutCubic(p)) * W;
        mod.blur = (1 - p) * 10;
      } else {
        mod.dx = easeInCubic(p) * W;
        mod.blur = p * 10;
      }
      break;
    case 'iris':
      if (role === 'in') mod.circle = Math.max(0.001, e) * Math.hypot(W, H) * 0.62;
      break;
    default:
      break;
  }
  return mod;
};

/** Duration of the transition into `cur` from `prev` (0 when they are not adjacent). */
const transitionDuration = (prev: Clip, cur: Clip): number => {
  if (!cur.transition || cur.transition === 'none') return 0;
  const prevEnd = prev.start + prev.duration;
  if (Math.abs(cur.start - prevEnd) > 0.02) return 0;
  return clamp(cur.transitionDur, 0.05, Math.min(cur.duration, prev.duration) * 0.5);
};

/* ------------------------------------------------------------------ */
/* Time-based effects                                                  */
/* ------------------------------------------------------------------ */

const applyEffectMod = (mod: DrawMod, clip: Clip, local: number): void => {
  if (!clip.effect || clip.effect === 'none' || clip.effectIntensity <= 0) return;
  const k = clamp(clip.effectIntensity / 100, 0, 1);
  const seed = hashStr(clip.id);
  switch (clip.effect) {
    case 'shake': {
      const tick = Math.floor(local * 24);
      mod.dx += (rand(seed, tick) - 0.5) * 24 * k;
      mod.dy += (rand(seed + 5, tick) - 0.5) * 17 * k;
      mod.rot += (rand(seed + 9, tick) - 0.5) * 0.02 * k;
      break;
    }
    case 'pulse':
      mod.scale *= 1 + 0.07 * k * Math.sin(local * Math.PI * 2 * 1.6);
      break;
    case 'flicker': {
      const f = rand(seed + 3, Math.floor(local * 24));
      mod.alpha *= 1 - 0.3 * k * f;
      break;
    }
    case 'dream':
      mod.blur += 2.6 * k;
      break;
    default:
      break;
  }
};

/* ------------------------------------------------------------------ */
/* Offscreen helpers: noise, tinted copies, chroma key, layers/masks    */
/* ------------------------------------------------------------------ */

let noiseCanvas: HTMLCanvasElement | null = null;
const getNoise = (): HTMLCanvasElement => {
  if (noiseCanvas) return noiseCanvas;
  const c = document.createElement('canvas');
  c.width = 96;
  c.height = 96;
  const x = c.getContext('2d');
  if (x) {
    const img = x.createImageData(96, 96);
    for (let i = 0; i < img.data.length; i += 4) {
      const v = Math.floor(rand(7, i) * 255);
      img.data[i] = v;
      img.data[i + 1] = v;
      img.data[i + 2] = v;
      img.data[i + 3] = 255;
    }
    x.putImageData(img, 0, 0);
  }
  noiseCanvas = c;
  return c;
};

const tintCache = new Map<string, HTMLCanvasElement>();
const getTinted = (
  cacheKey: string | null,
  source: CanvasImageSource,
  srcW: number,
  srcH: number,
  color: string,
): HTMLCanvasElement => {
  if (cacheKey) {
    const hit = tintCache.get(cacheKey);
    if (hit) return hit;
  }
  const scale = Math.min(1, 480 / Math.max(1, srcW));
  const c = document.createElement('canvas');
  c.width = Math.max(1, Math.round(srcW * scale));
  c.height = Math.max(1, Math.round(srcH * scale));
  const x = c.getContext('2d');
  if (x) {
    x.drawImage(source, 0, 0, c.width, c.height);
    x.globalCompositeOperation = 'multiply';
    x.fillStyle = color;
    x.fillRect(0, 0, c.width, c.height);
    x.globalCompositeOperation = 'destination-in';
    x.drawImage(source, 0, 0, c.width, c.height);
  }
  if (cacheKey) {
    tintCache.set(cacheKey, c);
    if (tintCache.size > 6) {
      const first = tintCache.keys().next().value;
      if (first) tintCache.delete(first);
    }
  }
  return c;
};

const parseHex = (hex: string): [number, number, number] => {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex.trim());
  if (!m) return [0, 255, 0];
  const n = parseInt(m[1], 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
};

const keyCache = new Map<string, HTMLCanvasElement>();
interface KeyedSource {
  source: CanvasImageSource;
  w: number;
  h: number;
}

/** Removes the key colour from a video frame / image and returns a transparent-background canvas. */
const getKeyedSource = (clip: Clip, source: CanvasImageSource, srcW: number, srcH: number): KeyedSource => {
  const isImage = clip.type === 'image';
  const cacheKey = isImage
    ? `${clip.id}:${clip.mediaId ?? ''}:${clip.chromaColor}:${clip.chromaSimilarity}:${clip.chromaSmoothness}`
    : `vid:${clip.id}`;
  let canvas = keyCache.get(cacheKey);
  if (canvas && isImage) return { source: canvas, w: canvas.width, h: canvas.height };
  const scale = Math.min(1, 640 / Math.max(1, srcW));
  const w = Math.max(1, Math.round(srcW * scale));
  const h = Math.max(1, Math.round(srcH * scale));
  if (!canvas) {
    canvas = document.createElement('canvas');
    canvas.width = w;
    canvas.height = h;
    keyCache.set(cacheKey, canvas);
    if (keyCache.size > 5) {
      const first = keyCache.keys().next().value;
      if (first && first !== cacheKey) keyCache.delete(first);
    }
  } else if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
  const x = canvas.getContext('2d', { willReadFrequently: true });
  if (!x) return { source, w: srcW, h: srcH };
  x.clearRect(0, 0, w, h);
  x.drawImage(source, 0, 0, w, h);
  let img: ImageData;
  try {
    img = x.getImageData(0, 0, w, h);
  } catch {
    return { source, w: srcW, h: srcH };
  }
  const d = img.data;
  const [kr, kg, kb] = parseHex(clip.chromaColor);
  const sim = clamp(clip.chromaSimilarity, 0, 100) / 100;
  const smooth = clamp(clip.chromaSmoothness, 0, 100) / 100;
  const t0 = sim * 0.62;
  const t1 = t0 + Math.max(0.02, smooth * 0.45);
  for (let i = 0; i < d.length; i += 4) {
    const dr = d[i] - kr;
    const dg = d[i + 1] - kg;
    const db = d[i + 2] - kb;
    // Weight green more heavily, since most green screens are keyed on green.
    const dist = Math.sqrt(dr * dr * 0.75 + dg * dg * 1.25 + db * db * 0.75) / 255;
    const a = clamp((dist - t0) / (t1 - t0), 0, 1);
    d[i + 3] = Math.round(d[i + 3] * a);
  }
  x.putImageData(img, 0, 0);
  return { source: canvas, w, h };
};

let layerCanvas: HTMLCanvasElement | null = null;
let layerCtx: CanvasRenderingContext2D | null = null;
const ensureLayer = (W: number, H: number): CanvasRenderingContext2D | null => {
  if (!layerCanvas) {
    layerCanvas = document.createElement('canvas');
    layerCtx = layerCanvas.getContext('2d');
  }
  if (layerCanvas.width !== W || layerCanvas.height !== H) {
    layerCanvas.width = W;
    layerCanvas.height = H;
  }
  if (layerCtx) {
    layerCtx.setTransform(1, 0, 0, 1, 0, 0);
    layerCtx.globalAlpha = 1;
    layerCtx.globalCompositeOperation = 'source-over';
    layerCtx.clearRect(0, 0, W, H);
  }
  return layerCtx;
};

let maskCanvas: HTMLCanvasElement | null = null;
let maskCtx: CanvasRenderingContext2D | null = null;
const ensureMask = (W: number, H: number): CanvasRenderingContext2D | null => {
  if (!maskCanvas) {
    maskCanvas = document.createElement('canvas');
    maskCtx = maskCanvas.getContext('2d');
  }
  if (maskCanvas.width !== W || maskCanvas.height !== H) {
    maskCanvas.width = W;
    maskCanvas.height = H;
  }
  if (maskCtx) {
    maskCtx.setTransform(1, 0, 0, 1, 0, 0);
    maskCtx.globalCompositeOperation = 'source-over';
    maskCtx.filter = 'none';
    maskCtx.clearRect(0, 0, W, H);
  }
  return maskCtx;
};

const linearGradientMask = (
  mctx: CanvasRenderingContext2D,
  W: number,
  H: number,
  mask: MaskId,
  feather: number,
  invert: boolean,
): void => {
  const soft = clamp(feather, 0.02, 1);
  const horizontal = mask === 'linearLeft' || mask === 'linearRight';
  const vertical = mask === 'linearTop' || mask === 'linearBottom';
  if (!horizontal && !vertical) return;
  let x0 = 0;
  let y0 = 0;
  let x1 = W;
  let y1 = 0;
  let opaqueAtStart = true;
  if (mask === 'linearRight') {
    x0 = W;
    x1 = 0;
  } else if (mask === 'linearTop') {
    x0 = 0;
    y0 = H;
    x1 = 0;
    y1 = 0;
  } else if (mask === 'linearBottom') {
    x0 = 0;
    y0 = 0;
    x1 = 0;
    y1 = H;
  }
  if (invert) opaqueAtStart = !opaqueAtStart;
  const g = mctx.createLinearGradient(x0, y0, x1, y1);
  const white = (a: number) => `rgba(255,255,255,${a})`;
  g.addColorStop(0, white(opaqueAtStart ? 1 : 0));
  g.addColorStop(1 - soft, white(opaqueAtStart ? 1 : 0));
  g.addColorStop(1, white(opaqueAtStart ? 0 : 1));
  mctx.fillStyle = g;
  mctx.fillRect(0, 0, W, H);
};

const applyMask = (ctx: CanvasRenderingContext2D, W: number, H: number, clip: Clip): void => {
  const mctx = ensureMask(W, H);
  if (!mctx) return;
  const mask = clip.mask;
  const f = clamp(clip.maskFeather, 0, 100) / 100;
  const invert = clip.maskInvert;
  mctx.save();
  if (mask === 'linearLeft' || mask === 'linearRight' || mask === 'linearTop' || mask === 'linearBottom') {
    linearGradientMask(mctx, W, H, mask, f, invert);
  } else {
    if (invert) {
      mctx.fillStyle = '#fff';
      mctx.fillRect(0, 0, W, H);
      mctx.globalCompositeOperation = 'destination-out';
    }
    if (mask === 'circle') {
      const cx = W / 2;
      const cy = H / 2;
      const r = Math.min(W, H) * 0.46;
      if (f > 0.01) {
        const g = mctx.createRadialGradient(cx, cy, r * (1 - f), cx, cy, r);
        g.addColorStop(0, 'rgba(255,255,255,1)');
        g.addColorStop(1, 'rgba(255,255,255,0)');
        mctx.fillStyle = g;
      } else {
        mctx.fillStyle = '#fff';
      }
      mctx.beginPath();
      mctx.arc(cx, cy, r, 0, Math.PI * 2);
      mctx.fill();
    } else if (mask === 'rect') {
      if (f > 0.01) mctx.filter = `blur(${(f * W * 0.06).toFixed(1)}px)`;
      const inset = W * 0.06 + f * W * 0.025;
      mctx.fillStyle = '#fff';
      roundRect(mctx, inset, inset, W - inset * 2, H - inset * 2, Math.min(W, H) * 0.045);
      mctx.fill();
      mctx.filter = 'none';
    }
  }
  mctx.restore();
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.globalCompositeOperation = 'destination-in';
  ctx.drawImage(maskCanvas!, 0, 0);
  ctx.restore();
};

/* ------------------------------------------------------------------ */
/* Visual drawing                                                      */
/* ------------------------------------------------------------------ */

const buildFilter = (clip: Clip, extraBlur: number): string => {
  const f = FILTER_MAP[clip.filter] ?? FILTER_MAP.none;
  const brightness = f.brightness * (1 + clip.brightness / 100);
  const contrast = f.contrast * (1 + clip.contrast / 100);
  const saturate = f.saturate * (1 + clip.saturation / 100);
  const blur = Math.max(0, f.blur + clip.blur + extraBlur);
  return [
    `brightness(${brightness.toFixed(3)})`,
    `contrast(${contrast.toFixed(3)})`,
    `saturate(${saturate.toFixed(3)})`,
    `sepia(${f.sepia})`,
    `grayscale(${f.grayscale})`,
    `hue-rotate(${f.hue}deg)`,
    `blur(${blur.toFixed(2)}px)`,
  ].join(' ');
};

const roundRect = (
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number,
): void => {
  const rr = Math.max(0, Math.min(r, w / 2, h / 2));
  ctx.beginPath();
  ctx.moveTo(x + rr, y);
  ctx.arcTo(x + w, y, x + w, y + h, rr);
  ctx.arcTo(x + w, y + h, x, y + h, rr);
  ctx.arcTo(x, y + h, x, y, rr);
  ctx.arcTo(x, y, x + w, y, rr);
  ctx.closePath();
};

/** Draws the source with glitch slices / RGB-split / VHS / grain / light-leak overlays. */
const drawSourceWithEffects = (
  ctx: CanvasRenderingContext2D,
  clip: Clip,
  source: CanvasImageSource,
  srcW: number,
  srcH: number,
  dw: number,
  dh: number,
  mod: DrawMod,
  local: number,
  seed: number,
): void => {
  const effect = clip.effect ?? 'none';
  const k = clamp(clip.effectIntensity / 100, 0, 1);
  const tick = Math.floor(local * 20) + Math.floor(rand(seed, 3) * 100);
  const isVideo = clip.type === 'video';
  const sliceAmt = Math.max(mod.slice * 0.16, effect === 'glitch' ? k * 0.11 : 0);

  if (sliceAmt > 0.004) {
    const bands = 12;
    for (let b = 0; b < bands; b++) {
      const sy = (b / bands) * srcH;
      const sh = srcH / bands;
      const active = rand(seed + b, tick) > 0.42;
      const off = active ? (rand(seed + b + 31, tick) - 0.5) * 2 * sliceAmt * dw : 0;
      ctx.drawImage(source, 0, sy, srcW, sh, -dw / 2 + off, -dh / 2 + (b / bands) * dh, dw, dh / bands + 0.7);
    }
  } else {
    ctx.drawImage(source, -dw / 2, -dh / 2, dw, dh);
  }

  const needsSplit = effect === 'rgbSplit' || effect === 'glitch' || effect === 'vhs';
  if (needsSplit) {
    const splitK = effect === 'vhs' ? k * 0.4 : k;
    const shift = (effect === 'rgbSplit' ? 0.012 : 0.008) * dw * splitK * (0.7 + 0.6 * rand(seed + 11, tick));
    const red = getTinted(isVideo ? null : `${clip.id}:red`, source, srcW, srcH, '#ff0000');
    const cyan = getTinted(isVideo ? null : `${clip.id}:cyan`, source, srcW, srcH, '#00ffff');
    ctx.save();
    ctx.globalCompositeOperation = 'screen';
    ctx.globalAlpha *= 0.85;
    ctx.drawImage(red, -dw / 2 - shift, -dh / 2, dw, dh);
    ctx.drawImage(cyan, -dw / 2 + shift, -dh / 2, dw, dh);
    ctx.restore();
  }

  if (effect === 'glitch') {
    ctx.save();
    ctx.globalCompositeOperation = 'screen';
    for (let i = 0; i < 5; i++) {
      const y = -dh / 2 + rand(seed + 40 + i, tick) * dh;
      const h = (0.01 + rand(seed + 50 + i, tick) * 0.05) * dh;
      ctx.fillStyle =
        i % 2 === 0 ? `rgba(0,255,255,${(0.16 * k).toFixed(3)})` : `rgba(255,0,120,${(0.16 * k).toFixed(3)})`;
      ctx.fillRect(-dw / 2, y, dw, h);
    }
    ctx.restore();
  }

  if (effect === 'vhs') {
    ctx.save();
    // Scanlines
    ctx.globalAlpha *= 0.22 * k;
    ctx.fillStyle = 'rgba(0,0,0,1)';
    const step = Math.max(2, dh / 220);
    for (let y = -dh / 2; y < dh / 2; y += step * 2) {
      ctx.fillRect(-dw / 2, y, dw, step);
    }
    ctx.globalAlpha = 1;
    // Tracking bar
    const barY = -dh / 2 + ((local * 0.35) % 1) * dh;
    ctx.fillStyle = `rgba(255,255,255,${(0.08 * k).toFixed(3)})`;
    ctx.fillRect(-dw / 2, barY, dw, dh * 0.035);
    // Chroma noise tint
    ctx.globalCompositeOperation = 'screen';
    ctx.fillStyle = `rgba(120,80,255,${(0.05 * k).toFixed(3)})`;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
    ctx.restore();
  }

  if (effect === 'grain') {
    ctx.save();
    const noise = getNoise();
    const pat = ctx.createPattern(noise, 'repeat');
    if (pat) {
      ctx.globalCompositeOperation = 'overlay';
      ctx.globalAlpha *= 0.5 * k;
      ctx.translate((rand(seed, tick) - 0.5) * 96, (rand(seed + 2, tick) - 0.5) * 96);
      ctx.fillStyle = pat;
      ctx.fillRect(-dw / 2 - 96, -dh / 2 - 96, dw + 192, dh + 192);
    }
    ctx.restore();
  }

  if (effect === 'lightLeak') {
    ctx.save();
    ctx.globalCompositeOperation = 'screen';
    const phase = (local * 0.28) % 1;
    const cx = -dw / 2 + phase * dw;
    const g = ctx.createRadialGradient(cx, -dh * 0.25, 0, cx, -dh * 0.25, Math.max(dw, dh) * 0.7);
    g.addColorStop(0, `rgba(255,170,80,${(0.55 * k).toFixed(3)})`);
    g.addColorStop(0.45, `rgba(255,70,130,${(0.25 * k).toFixed(3)})`);
    g.addColorStop(1, 'rgba(255,70,130,0)');
    ctx.fillStyle = g;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
    ctx.restore();
  }

  if (effect === 'dream') {
    ctx.save();
    ctx.globalCompositeOperation = 'screen';
    const g = ctx.createRadialGradient(0, 0, 0, 0, 0, Math.max(dw, dh) * 0.62);
    g.addColorStop(0, `rgba(255,245,235,${(0.22 * k).toFixed(3)})`);
    g.addColorStop(1, 'rgba(255,245,235,0)');
    ctx.fillStyle = g;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
    ctx.restore();
  }

  if (effect === 'flicker') {
    ctx.save();
    const f = rand(seed + 7, tick);
    ctx.fillStyle =
      f > 0.5 ? `rgba(255,255,255,${(0.1 * k).toFixed(3)})` : `rgba(0,0,0,${(0.16 * k).toFixed(3)})`;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
    ctx.restore();
  }
};

const drawVisualCore = (
  ctx: CanvasRenderingContext2D,
  clip: Clip,
  source: CanvasImageSource,
  srcW: number,
  srcH: number,
  W: number,
  H: number,
  anim: AnimState,
  eff: EffectiveProps,
  mod: DrawMod,
  local: number,
): void => {
  const seed = hashStr(clip.id);
  let drawSource = source;
  let drawW = srcW;
  let drawH = srcH;
  if (clip.chromaEnabled && (clip.type === 'video' || clip.type === 'image')) {
    const keyed = getKeyedSource(clip, source, srcW, srcH);
    drawSource = keyed.source;
    drawW = keyed.w;
    drawH = keyed.h;
  }
  const cover = clip.fit === 'cover';
  const baseScale = cover ? Math.max(W / drawW, H / drawH) : Math.min(W / drawW, H / drawH);
  const dw = drawW * baseScale;
  const dh = drawH * baseScale;

  ctx.save();
  if (mod.circle > 0) {
    ctx.beginPath();
    ctx.arc(W / 2, H / 2, mod.circle, 0, Math.PI * 2);
    ctx.clip();
  }
  const alpha = clamp(eff.opacity * anim.alpha * mod.alpha, 0, 1);
  if (alpha <= 0.002) {
    ctx.restore();
    return;
  }
  ctx.globalAlpha *= alpha;
  ctx.translate(eff.x * W + anim.dx + mod.dx, eff.y * H + anim.dy + mod.dy);
  ctx.rotate((eff.rotation * Math.PI) / 180 + anim.rot + mod.rot);
  const scale = eff.scale * anim.scale * mod.scale;
  ctx.scale(scale, scale);
  try {
    ctx.filter = buildFilter(clip, mod.blur);
  } catch {
    /* older browsers ignore filter */
  }

  drawSourceWithEffects(ctx, clip, drawSource, drawW, drawH, dw, dh, mod, local, seed);

  try {
    ctx.filter = 'none';
  } catch {
    /* ignore */
  }
  // Temperature tint
  if (Math.abs(clip.temperature) > 0.5) {
    const t = clamp(clip.temperature / 100, -1, 1);
    ctx.globalCompositeOperation = 'soft-light';
    ctx.fillStyle = t > 0 ? `rgba(255,145,60,${(t * 0.6).toFixed(3)})` : `rgba(60,145,255,${(-t * 0.6).toFixed(3)})`;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
    ctx.globalCompositeOperation = 'source-over';
  }
  // Vignette
  if (clip.vignette > 0.5) {
    const v = clamp(clip.vignette / 100, 0, 1);
    const g = ctx.createRadialGradient(0, 0, Math.min(dw, dh) * 0.28, 0, 0, Math.max(dw, dh) * 0.74);
    g.addColorStop(0, 'rgba(0,0,0,0)');
    g.addColorStop(0.7, `rgba(0,0,0,${(v * 0.35).toFixed(3)})`);
    g.addColorStop(1, `rgba(0,0,0,${(v * 0.92).toFixed(3)})`);
    ctx.fillStyle = g;
    ctx.fillRect(-dw / 2, -dh / 2, dw, dh);
  }
  ctx.restore();
};

const drawVisual = (
  ctx: CanvasRenderingContext2D,
  clip: Clip,
  source: CanvasImageSource,
  srcW: number,
  srcH: number,
  W: number,
  H: number,
  anim: AnimState,
  eff: EffectiveProps,
  mod: DrawMod,
  local: number,
): void => {
  const needsLayer = clip.mask !== 'none' || clip.blendMode !== 'normal';
  if (!needsLayer) {
    drawVisualCore(ctx, clip, source, srcW, srcH, W, H, anim, eff, mod, local);
    return;
  }
  const lctx = ensureLayer(W, H);
  if (!lctx) {
    drawVisualCore(ctx, clip, source, srcW, srcH, W, H, anim, eff, mod, local);
    return;
  }
  drawVisualCore(lctx, clip, source, srcW, srcH, W, H, anim, eff, mod, local);
  if (clip.mask !== 'none') applyMask(lctx, W, H, clip);
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.globalAlpha = 1;
  ctx.globalCompositeOperation = clip.blendMode === 'normal' ? 'source-over' : clip.blendMode;
  ctx.drawImage(layerCanvas!, 0, 0);
  ctx.restore();
};

/* ------------------------------------------------------------------ */
/* Text & stickers                                                     */
/* ------------------------------------------------------------------ */

const ARABIC_RE = /[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF]/;

const wrapText = (ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string[] => {
  const lines: string[] = [];
  const paragraphs = (text || '').replace(/\r/g, '').split('\n');
  for (const para of paragraphs) {
    if (!para.trim()) {
      lines.push('');
      continue;
    }
    const words = para.trim().split(/\s+/);
    let current = '';
    for (const word of words) {
      const candidate = current ? `${current} ${word}` : word;
      if (ctx.measureText(candidate).width <= maxWidth || !current) {
        if (ctx.measureText(candidate).width > maxWidth && !current) {
          // Hard-break a very long single word
          let chunk = '';
          for (const ch of word) {
            if (ctx.measureText(chunk + ch).width > maxWidth && chunk) {
              lines.push(chunk);
              chunk = ch;
            } else {
              chunk += ch;
            }
          }
          current = chunk;
        } else {
          current = candidate;
        }
      } else {
        lines.push(current);
        current = word;
      }
    }
    if (current) lines.push(current);
  }
  return lines.length ? lines : [''];
};

const drawTextClip = (
  ctx: CanvasRenderingContext2D,
  clip: Clip,
  W: number,
  H: number,
  anim: AnimState,
  eff: EffectiveProps,
  mod: DrawMod,
): void => {
  const unit = Math.min(W, H) / 1080;
  const isSticker = clip.type === 'sticker';
  const content = clip.text || '';
  if (!content.trim()) return;
  const fontPx = Math.max(1, clip.fontSize * unit);
  const family = isSticker ? EMOJI_FONT : fontCss(clip.fontFamily);
  const weight = clip.bold ? 700 : clip.fontFamily === 'amiri' ? 400 : 500;
  const style = clip.italic ? 'italic ' : '';
  const alpha = clamp(eff.opacity * anim.alpha * mod.alpha, 0, 1);
  if (alpha <= 0.002) return;
  ctx.save();
  if (mod.circle > 0) {
    ctx.beginPath();
    ctx.arc(W / 2, H / 2, mod.circle, 0, Math.PI * 2);
    ctx.clip();
  }
  ctx.globalAlpha *= alpha;
  const fontStr = `${style}${weight} ${fontPx}px ${family}`;
  ctx.font = fontStr;
  const spacing = isSticker ? 0 : clip.letterSpacing * unit;
  const ctxExt = ctx as CanvasRenderingContext2D & { letterSpacing?: string };
  try {
    ctxExt.letterSpacing = `${spacing}px`;
  } catch {
    /* not supported */
  }
  ctx.direction = ARABIC_RE.test(content) ? 'rtl' : 'ltr';
  ctx.textBaseline = 'middle';
  ctx.textAlign = 'center';
  const scale = eff.scale * anim.scale * mod.scale;

  if (isSticker) {
    const size = Math.max(4, fontPx);
    ctx.translate(eff.x * W + anim.dx + mod.dx, eff.y * H + anim.dy + mod.dy);
    ctx.rotate((eff.rotation * Math.PI) / 180 + anim.rot + mod.rot);
    ctx.scale(scale, scale);
    if (clip.shadow) {
      ctx.shadowColor = 'rgba(0,0,0,0.45)';
      ctx.shadowBlur = size * 0.14;
      ctx.shadowOffsetY = size * 0.05;
    }
    ctx.fillText(content, 0, 0);
    ctx.restore();
    return;
  }

  const maxWidth = Math.max(40 * unit, clip.maxWidth * W);
  const lines = wrapText(ctx, content, maxWidth);
  const lineH = fontPx * Math.max(0.8, clip.lineHeight);
  let textW = 0;
  for (const line of lines) textW = Math.max(textW, ctx.measureText(line).width);
  const textH = lines.length * lineH;
  const padX = clip.bgEnabled ? clip.padX * unit : 0;
  const padY = clip.bgEnabled ? clip.padY * unit : 0;

  ctx.translate(eff.x * W + anim.dx + mod.dx, eff.y * H + anim.dy + mod.dy);
  ctx.rotate((eff.rotation * Math.PI) / 180 + anim.rot + mod.rot);
  ctx.scale(scale, scale);

  if (clip.bgEnabled) {
    ctx.fillStyle = withAlpha(clip.bgColor, clip.bgOpacity);
    roundRect(ctx, -textW / 2 - padX, -textH / 2 - padY, textW + padX * 2, textH + padY * 2, clip.radius * unit);
    ctx.fill();
  }

  const alignX = clip.align === 'left' ? -textW / 2 : clip.align === 'right' ? textW / 2 : 0;
  ctx.textAlign = clip.align === 'left' ? 'left' : clip.align === 'right' ? 'right' : 'center';
  const startY = -textH / 2 + lineH / 2;

  const paint = (withShadow: boolean) => {
    if (withShadow) {
      if (clip.glow) {
        ctx.shadowColor = clip.color;
        ctx.shadowBlur = 26 * unit;
        ctx.shadowOffsetY = 0;
      } else if (clip.shadow) {
        ctx.shadowColor = 'rgba(0,0,0,0.6)';
        ctx.shadowBlur = 16 * unit;
        ctx.shadowOffsetY = 5 * unit;
      } else {
        ctx.shadowColor = 'transparent';
        ctx.shadowBlur = 0;
        ctx.shadowOffsetY = 0;
      }
    } else {
      ctx.shadowColor = 'transparent';
      ctx.shadowBlur = 0;
      ctx.shadowOffsetY = 0;
    }
    if (clip.strokeWidth > 0) {
      ctx.lineJoin = 'round';
      ctx.lineWidth = clip.strokeWidth * unit * 2;
      ctx.strokeStyle = clip.strokeColor;
      lines.forEach((line, i) => {
        ctx.strokeText(line, alignX, startY + i * lineH);
      });
    }
    ctx.fillStyle = clip.color;
    lines.forEach((line, i) => {
      ctx.fillText(line, alignX, startY + i * lineH);
    });
  };

  if (clip.glow) {
    paint(true);
    paint(true);
  } else {
    paint(true);
  }

  try {
    ctxExt.letterSpacing = '0px';
  } catch {
    /* ignore */
  }
  ctx.restore();
};

/* ------------------------------------------------------------------ */
/* Frame renderer                                                      */
/* ------------------------------------------------------------------ */

const drawClipAt = (
  ctx: CanvasRenderingContext2D,
  clip: Clip,
  local: number,
  W: number,
  H: number,
  modIn: DrawMod,
  res: RenderResources,
): void => {
  const anim = computeAnim(clip, local, W, H);
  const eff = resolveAt(clip, local);
  const mod: DrawMod = { ...modIn };
  applyEffectMod(mod, clip, local);
  if (clip.type === 'video' && clip.mediaId) {
    const video = res.videos.get(clip.mediaId);
    if (video && video.readyState >= 2 && video.videoWidth > 0) {
      drawVisual(ctx, clip, video, video.videoWidth, video.videoHeight, W, H, anim, eff, mod, local);
    }
  } else if (clip.type === 'image' && clip.mediaId) {
    const img = res.images.get(clip.mediaId);
    if (img && img.complete && img.naturalWidth > 0) {
      drawVisual(ctx, clip, img, img.naturalWidth, img.naturalHeight, W, H, anim, eff, mod, local);
    }
  } else if (clip.type === 'text' || clip.type === 'sticker') {
    drawTextClip(ctx, clip, W, H, anim, eff, mod);
  }
};

export const renderFrame = (
  ctx: CanvasRenderingContext2D,
  W: number,
  H: number,
  res: RenderResources,
  time: number,
): void => {
  const { project } = res;
  // Background
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.globalAlpha = 1;
  ctx.globalCompositeOperation = 'source-over';
  ctx.fillStyle = project.background || '#000000';
  ctx.fillRect(0, 0, W, H);
  if (project.background2 && project.background2 !== project.background) {
    const g = ctx.createLinearGradient(0, 0, W, H);
    g.addColorStop(0, project.background);
    g.addColorStop(1, project.background2);
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, W, H);
  }
  ctx.restore();

  const eps = 0.0005;
  const flash = { v: 0 };
  // Tracks are listed top-to-bottom in the timeline, so paint in reverse.
  for (let ti = project.tracks.length - 1; ti >= 0; ti--) {
    const track = project.tracks[ti];
    if (track.type === 'audio' || track.hidden) continue;
    const clips = project.clips
      .filter((c) => c.trackId === track.id)
      .sort((a, b) => a.start - b.start);
    for (let i = 0; i < clips.length; i++) {
      const clip = clips[i];
      const prev = clips[i - 1];
      const next = clips[i + 1];
      const dIn = prev ? transitionDuration(prev, clip) : 0;
      const dOut = next ? transitionDuration(clip, next) : 0;
      const end = clip.start + clip.duration;
      let local: number | null = null;
      let mod = newMod();

      if (time >= clip.start - eps && time < end - eps) {
        local = clamp(time - clip.start, 0, clip.duration);
        if (dIn > 0 && time < clip.start + dIn - eps) {
          const p = clamp((time - clip.start) / dIn, 0, 1);
          mod = transitionMod(clip.transition, p, 'in', W, H, flash);
        }
      } else if (dOut > 0 && time >= end - eps && time < end + dOut - eps) {
        local = clip.duration;
        const p = clamp((time - end) / dOut, 0, 1);
        mod = transitionMod(next.transition, p, 'out', W, H, flash);
      }

      if (local === null) continue;
      drawClipAt(ctx, clip, local, W, H, mod, res);
    }
  }

  // Flash transition overlay
  if (flash.v > 0.01) {
    ctx.save();
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.globalAlpha = clamp(flash.v * 0.78, 0, 1);
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);
    ctx.restore();
  }
};

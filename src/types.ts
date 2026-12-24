export type AspectId = '16:9' | '9:16' | '1:1' | '4:5';
export type TrackType = 'video' | 'text' | 'audio';
export type ClipType = 'video' | 'image' | 'text' | 'sticker' | 'audio';
export type MediaType = 'video' | 'image' | 'audio';
export type FitMode = 'cover' | 'contain';
export type FilterId =
  | 'none'
  | 'cinematic'
  | 'vivid'
  | 'bw'
  | 'warm'
  | 'cool'
  | 'vintage'
  | 'fade'
  | 'dramatic'
  | 'dreamy';

export type AnimId =
  | 'none'
  | 'fade'
  | 'slideLeft'
  | 'slideRight'
  | 'slideUp'
  | 'slideDown'
  | 'zoomIn'
  | 'zoomOut'
  | 'pop'
  | 'spin'
  | 'bounce';

export type TextPresetId =
  | 'title'
  | 'subtitle'
  | 'caption'
  | 'neon'
  | 'minimal'
  | 'lower_third'
  | 'quote';

export type PanelTab = 'media' | 'text' | 'stickers' | 'backgrounds' | 'templates';

export type TransitionId =
  | 'none'
  | 'fade'
  | 'slideLeft'
  | 'slideRight'
  | 'slideUp'
  | 'slideDown'
  | 'zoom'
  | 'spin'
  | 'flash'
  | 'glitch'
  | 'whipLeft'
  | 'whipRight'
  | 'iris';

export type EffectId =
  | 'none'
  | 'glitch'
  | 'vhs'
  | 'grain'
  | 'shake'
  | 'lightLeak'
  | 'pulse'
  | 'flicker'
  | 'dream'
  | 'rgbSplit';

export type MaskId =
  | 'none'
  | 'rect'
  | 'circle'
  | 'linearLeft'
  | 'linearRight'
  | 'linearTop'
  | 'linearBottom';

export type BlendModeId =
  | 'normal'
  | 'screen'
  | 'multiply'
  | 'overlay'
  | 'darken'
  | 'lighten'
  | 'soft-light'
  | 'hard-light'
  | 'color-dodge'
  | 'difference';

export type EaseId = 'linear' | 'smooth';

export interface Keyframe {
  id: string;
  /** Seconds relative to the clip start. */
  t: number;
  x: number;
  y: number;
  scale: number;
  rotation: number;
  opacity: number;
  volume: number;
  ease: EaseId;
}

export interface MediaAsset {
  id: string;
  name: string;
  type: MediaType;
  mime: string;
  size: number;
  duration: number;
  width: number;
  height: number;
  url: string;
  thumb?: string;
  peaks?: number[];
  /** Detected tempo (beats per minute) for audio assets. */
  bpm?: number;
  /** Detected beat times in source seconds. */
  beats?: number[];
  createdAt: number;
  isDemo?: boolean;
}

export interface Track {
  id: string;
  type: TrackType;
  name: string;
  muted: boolean;
  hidden: boolean;
  locked: boolean;
}

export interface Clip {
  id: string;
  trackId: string;
  type: ClipType;
  name: string;
  mediaId?: string;
  start: number;
  duration: number;
  sourceStart: number;
  speed: number;

  // Visual transform
  x: number;
  y: number;
  scale: number;
  rotation: number;
  opacity: number;
  fit: FitMode;

  // Color & effects
  filter: FilterId;
  brightness: number;
  contrast: number;
  saturation: number;
  temperature: number;
  vignette: number;
  blur: number;

  // Animation
  animIn: AnimId;
  animOut: AnimId;
  animDur: number;

  // Text / sticker
  text: string;
  fontFamily: string;
  fontSize: number;
  color: string;
  bold: boolean;
  italic: boolean;
  align: 'left' | 'center' | 'right';
  lineHeight: number;
  letterSpacing: number;
  maxWidth: number;
  bgEnabled: boolean;
  bgColor: string;
  bgOpacity: number;
  padX: number;
  padY: number;
  radius: number;
  strokeColor: string;
  strokeWidth: number;
  shadow: boolean;
  glow: boolean;

  // Audio
  volume: number;
  muted: boolean;
  fadeIn: number;
  fadeOut: number;
  /** Automatically lower this clip when another (non-ducked) audio clip overlaps it. */
  ducking: boolean;
  duckAmount: number;

  // Keyframes & transitions
  keyframes: Keyframe[];
  /** Transition INTO this clip from the adjacent previous clip on the same track. */
  transition: TransitionId;
  transitionDur: number;

  // Time-based visual effect
  effect: EffectId;
  effectIntensity: number;

  // Chroma key (green screen)
  chromaEnabled: boolean;
  chromaColor: string;
  chromaSimilarity: number;
  chromaSmoothness: number;

  // Mask & blend
  mask: MaskId;
  maskFeather: number;
  maskInvert: boolean;
  blendMode: BlendModeId;
}

export interface Project {
  id: string;
  name: string;
  aspect: AspectId;
  background: string;
  background2: string;
  fps: number;
  tracks: Track[];
  clips: Clip[];
  updatedAt: number;
}

export interface ProjectRecord {
  id: string;
  name: string;
  aspect: AspectId;
  createdAt: number;
  updatedAt: number;
  duration: number;
  clipCount: number;
  thumb?: string;
  project: Project;
  media: Omit<MediaAsset, 'url'>[];
}

export type ProjectMeta = Omit<ProjectRecord, 'project' | 'media'> & { mediaCount: number };

export type AiProviderId =
  | 'openai'
  | 'openrouter'
  | 'groq'
  | 'gemini'
  | 'deepseek'
  | 'ollama'
  | 'custom';

export interface AiConfig {
  provider: AiProviderId;
  baseUrl: string;
  apiKey: string;
  model: string;
  transcriptionModel: string;
  ttsModel: string;
  voice: string;
}

export interface ToolAction {
  id: string;
  name: string;
  label: string;
  args: Record<string, unknown>;
  status: 'running' | 'done' | 'error';
  summary?: string;
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  actions?: ToolAction[];
  error?: boolean;
  createdAt: number;
}

export interface Toast {
  id: string;
  message: string;
  tone: 'info' | 'success' | 'error';
}

export interface ExportOptions {
  width: number;
  height: number;
  fps: number;
  mimeType: string;
  bitrate: number;
  qualityLabel: string;
  format: 'mp4' | 'webm';
}

export interface ExportResult {
  url: string;
  blob: Blob;
  mimeType: string;
  width: number;
  height: number;
  duration: number;
  size: number;
  format: 'mp4' | 'webm';
}

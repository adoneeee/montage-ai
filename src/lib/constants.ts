import type {
  AiConfig,
  AiProviderId,
  AnimId,
  AspectId,
  BlendModeId,
  Clip,
  EffectId,
  FilterId,
  MaskId,
  Project,
  TextPresetId,
  Track,
  TransitionId,
} from '../types';

export const APP_NAME = 'Montage AI';
export const APP_VERSION = 1;

export const DEFAULT_TRACKS: Track[] = [
  { id: 'track-text', type: 'text', name: 'النصوص', muted: false, hidden: false, locked: false },
  { id: 'track-overlay', type: 'video', name: 'فيديو إضافي', muted: false, hidden: false, locked: false },
  { id: 'track-main', type: 'video', name: 'الفيديو الرئيسي', muted: false, hidden: false, locked: false },
  { id: 'track-audio', type: 'audio', name: 'الصوت', muted: false, hidden: false, locked: false },
];

export const DEFAULT_BACKGROUND = '#050507';
export const DEFAULT_BACKGROUND_2 = '#12131c';

export interface AspectInfo {
  id: AspectId;
  label: string;
  hint: string;
  ratio: number;
  preview: [number, number];
  export: { '720': [number, number]; '1080': [number, number] };
}

export const ASPECTS: Record<AspectId, AspectInfo> = {
  '16:9': {
    id: '16:9',
    label: '16:9',
    hint: 'يوتيوب · عريض',
    ratio: 16 / 9,
    preview: [960, 540],
    export: { '720': [1280, 720], '1080': [1920, 1080] },
  },
  '9:16': {
    id: '9:16',
    label: '9:16',
    hint: 'ريلز · شورتس · تيك توك',
    ratio: 9 / 16,
    preview: [540, 960],
    export: { '720': [720, 1280], '1080': [1080, 1920] },
  },
  '1:1': {
    id: '1:1',
    label: '1:1',
    hint: 'منشور مربع',
    ratio: 1,
    preview: [720, 720],
    export: { '720': [720, 720], '1080': [1080, 1080] },
  },
  '4:5': {
    id: '4:5',
    label: '4:5',
    hint: 'بورتريه · إنستغرام',
    ratio: 0.8,
    preview: [720, 900],
    export: { '720': [864, 1080], '1080': [1080, 1350] },
  },
};

export const ASPECT_LIST = Object.values(ASPECTS);

export interface FontOption {
  id: string;
  label: string;
  css: string;
}

export const FONTS: FontOption[] = [
  {
    id: 'plex',
    label: 'IBM Plex Sans Arabic',
    css: "'IBM Plex Sans Arabic', 'SF Arabic', 'Segoe UI', Tahoma, sans-serif",
  },
  {
    id: 'cairo',
    label: 'Cairo',
    css: "'Cairo', 'IBM Plex Sans Arabic', 'Segoe UI', Tahoma, sans-serif",
  },
  {
    id: 'tajawal',
    label: 'Tajawal',
    css: "'Tajawal', 'IBM Plex Sans Arabic', 'Segoe UI', Tahoma, sans-serif",
  },
  {
    id: 'amiri',
    label: 'Amiri (كلاسيكي)',
    css: "'Amiri', 'IBM Plex Sans Arabic', Georgia, serif",
  },
  {
    id: 'system',
    label: 'خط النظام',
    css: "-apple-system, BlinkMacSystemFont, 'SF Pro Display', 'Segoe UI', Tahoma, sans-serif",
  },
];

export const EMOJI_FONT =
  "'Apple Color Emoji', 'Segoe UI Emoji', 'Noto Color Emoji', 'Twemoji Mozilla', sans-serif";

export const fontCss = (id: string): string => FONTS.find((f) => f.id === id)?.css ?? FONTS[0].css;

export interface FilterPreset {
  id: FilterId;
  label: string;
  swatch: string;
  brightness: number;
  contrast: number;
  saturate: number;
  sepia: number;
  grayscale: number;
  hue: number;
  blur: number;
}

export const FILTERS: FilterPreset[] = [
  {
    id: 'none',
    label: 'بدون',
    swatch: 'linear-gradient(135deg,#7c8794,#3b4450)',
    brightness: 1,
    contrast: 1,
    saturate: 1,
    sepia: 0,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'cinematic',
    label: 'سينمائي',
    swatch: 'linear-gradient(135deg,#0f2a3a,#d98a4e)',
    brightness: 0.98,
    contrast: 1.13,
    saturate: 0.9,
    sepia: 0.16,
    grayscale: 0,
    hue: -5,
    blur: 0,
  },
  {
    id: 'vivid',
    label: 'زاهي',
    swatch: 'linear-gradient(135deg,#ff5f6d,#ffc371)',
    brightness: 1.02,
    contrast: 1.09,
    saturate: 1.38,
    sepia: 0,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'bw',
    label: 'أبيض وأسود',
    swatch: 'linear-gradient(135deg,#f5f5f5,#1c1c1e)',
    brightness: 1,
    contrast: 1.18,
    saturate: 0,
    sepia: 0,
    grayscale: 1,
    hue: 0,
    blur: 0,
  },
  {
    id: 'warm',
    label: 'دافئ',
    swatch: 'linear-gradient(135deg,#ff9966,#ffd194)',
    brightness: 1.03,
    contrast: 1.04,
    saturate: 1.12,
    sepia: 0.24,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'cool',
    label: 'بارد',
    swatch: 'linear-gradient(135deg,#2b5876,#4e4376)',
    brightness: 1.02,
    contrast: 1.05,
    saturate: 1.06,
    sepia: 0,
    grayscale: 0,
    hue: -14,
    blur: 0,
  },
  {
    id: 'vintage',
    label: 'ريترو',
    swatch: 'linear-gradient(135deg,#b7986a,#3d2b1f)',
    brightness: 1.05,
    contrast: 0.95,
    saturate: 0.82,
    sepia: 0.44,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'fade',
    label: 'باهت ناعم',
    swatch: 'linear-gradient(135deg,#cfd9df,#e2ebf0)',
    brightness: 1.08,
    contrast: 0.88,
    saturate: 0.8,
    sepia: 0.08,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'dramatic',
    label: 'دراماتيكي',
    swatch: 'linear-gradient(135deg,#141e30,#243b55)',
    brightness: 0.92,
    contrast: 1.32,
    saturate: 0.94,
    sepia: 0,
    grayscale: 0,
    hue: 0,
    blur: 0,
  },
  {
    id: 'dreamy',
    label: 'حالم',
    swatch: 'linear-gradient(135deg,#fbc2eb,#a6c1ee)',
    brightness: 1.08,
    contrast: 1.02,
    saturate: 1.12,
    sepia: 0.05,
    grayscale: 0,
    hue: 4,
    blur: 1.2,
  },
];

export const FILTER_MAP: Record<FilterId, FilterPreset> = Object.fromEntries(
  FILTERS.map((f) => [f.id, f]),
) as Record<FilterId, FilterPreset>;

export const ANIMATIONS: { id: AnimId; label: string }[] = [
  { id: 'none', label: 'بدون' },
  { id: 'fade', label: 'تلاشي' },
  { id: 'slideUp', label: 'من الأسفل' },
  { id: 'slideDown', label: 'من الأعلى' },
  { id: 'slideLeft', label: 'من اليسار' },
  { id: 'slideRight', label: 'من اليمين' },
  { id: 'zoomIn', label: 'تقريب' },
  { id: 'zoomOut', label: 'تبعيد' },
  { id: 'pop', label: 'نبضة' },
  { id: 'spin', label: 'دوران' },
  { id: 'bounce', label: 'ارتداد' },
];

export type TextPreset = Partial<Clip> & { id: TextPresetId; label: string; sample: string };

export const TEXT_PRESETS: TextPreset[] = [
  {
    id: 'title',
    label: 'عنوان رئيسي',
    sample: 'عنوانك هنا',
    fontSize: 100,
    bold: true,
    color: '#ffffff',
    shadow: true,
    y: 0.42,
    x: 0.5,
    maxWidth: 0.84,
    lineHeight: 1.15,
    letterSpacing: -1,
    animIn: 'slideUp',
    animOut: 'fade',
    animDur: 0.7,
  },
  {
    id: 'subtitle',
    label: 'عنوان فرعي',
    sample: 'سطر وصفي أنيق',
    fontSize: 46,
    color: '#ffffff',
    shadow: true,
    y: 0.66,
    x: 0.5,
    maxWidth: 0.8,
    animIn: 'fade',
    animOut: 'fade',
    animDur: 0.5,
  },
  {
    id: 'caption',
    label: 'ترجمة',
    sample: 'نص الترجمة يظهر هنا',
    fontSize: 42,
    bold: true,
    color: '#ffffff',
    shadow: false,
    bgEnabled: true,
    bgColor: '#000000',
    bgOpacity: 0.68,
    padX: 26,
    padY: 14,
    radius: 16,
    y: 0.84,
    x: 0.5,
    maxWidth: 0.82,
    lineHeight: 1.3,
    animIn: 'fade',
    animOut: 'fade',
    animDur: 0.25,
  },
  {
    id: 'neon',
    label: 'نيون',
    sample: 'طاقة الليل',
    fontSize: 96,
    bold: true,
    color: '#7df9ff',
    glow: true,
    shadow: true,
    y: 0.46,
    x: 0.5,
    maxWidth: 0.86,
    letterSpacing: 2,
    animIn: 'pop',
    animOut: 'fade',
    animDur: 0.6,
  },
  {
    id: 'minimal',
    label: 'مينيمال',
    sample: 'أقل… أجمل',
    fontSize: 58,
    bold: false,
    color: '#ffffff',
    shadow: false,
    letterSpacing: 5,
    y: 0.5,
    x: 0.5,
    maxWidth: 0.82,
    animIn: 'fade',
    animOut: 'fade',
    animDur: 0.8,
  },
  {
    id: 'lower_third',
    label: 'بطاقة تعريف',
    sample: 'الاسم · المسمى',
    fontSize: 44,
    bold: true,
    color: '#ffffff',
    shadow: false,
    bgEnabled: true,
    bgColor: '#0a84ff',
    bgOpacity: 0.94,
    padX: 30,
    padY: 14,
    radius: 14,
    x: 0.36,
    y: 0.8,
    maxWidth: 0.56,
    animIn: 'slideRight',
    animOut: 'fade',
    animDur: 0.5,
  },
  {
    id: 'quote',
    label: 'اقتباس',
    sample: '«الإبداع يبدأ بلقطة»',
    fontSize: 62,
    italic: true,
    bold: false,
    color: '#ffffff',
    shadow: false,
    bgEnabled: true,
    bgColor: '#000000',
    bgOpacity: 0.45,
    padX: 36,
    padY: 24,
    radius: 24,
    y: 0.5,
    x: 0.5,
    maxWidth: 0.76,
    lineHeight: 1.4,
    animIn: 'slideUp',
    animOut: 'fade',
    animDur: 0.6,
  },
];

export const TEXT_PRESET_MAP: Record<TextPresetId, TextPreset> = Object.fromEntries(
  TEXT_PRESETS.map((p) => [p.id, p]),
) as Record<TextPresetId, TextPreset>;

export const STICKERS: { emoji: string; label: string }[] = [
  { emoji: '✨', label: 'بريق' },
  { emoji: '🔥', label: 'نار' },
  { emoji: '❤️', label: 'قلب' },
  { emoji: '😍', label: 'إعجاب' },
  { emoji: '😎', label: 'كول' },
  { emoji: '🥳', label: 'احتفال' },
  { emoji: '👑', label: 'تاج' },
  { emoji: '🚀', label: 'صاروخ' },
  { emoji: '⚡', label: 'برق' },
  { emoji: '⭐', label: 'نجمة' },
  { emoji: '🌙', label: 'قمر' },
  { emoji: '☀️', label: 'شمس' },
  { emoji: '🎬', label: 'سينما' },
  { emoji: '🎵', label: 'موسيقى' },
  { emoji: '🎯', label: 'هدف' },
  { emoji: '💡', label: 'فكرة' },
  { emoji: '📸', label: 'كاميرا' },
  { emoji: '💯', label: 'مئة' },
  { emoji: '🏆', label: 'كأس' },
  { emoji: '🌈', label: 'قوس' },
  { emoji: '🌸', label: 'زهرة' },
  { emoji: '☕', label: 'قهوة' },
  { emoji: '📍', label: 'موقع' },
  { emoji: '✅', label: 'تم' },
  { emoji: '💬', label: 'تعليق' },
  { emoji: '🙌', label: 'تصفيق' },
  { emoji: '👀', label: 'عيون' },
  { emoji: '🤍', label: 'قلب أبيض' },
  { emoji: '🌊', label: 'موجة' },
  { emoji: '🌴', label: 'نخلة' },
  { emoji: '🍿', label: 'فشار' },
  { emoji: '🎉', label: 'قصاصات' },
  { emoji: '🧡', label: 'قلب برتقالي' },
  { emoji: '🪄', label: 'سحر' },
  { emoji: '🕶️', label: 'نظارة' },
  { emoji: '💫', label: 'نجوم' },
];

export interface BackgroundPreset {
  id: string;
  label: string;
  from: string;
  to: string;
  angle: number;
}

export const BACKGROUND_PRESETS: BackgroundPreset[] = [
  { id: 'midnight', label: 'منتصف الليل', from: '#050507', to: '#12131c', angle: 135 },
  { id: 'royal', label: 'بنفسجي ملكي', from: '#1b1035', to: '#07060f', angle: 135 },
  { id: 'ocean', label: 'محيط', from: '#06283d', to: '#0b132b', angle: 135 },
  { id: 'sunset', label: 'غروب', from: '#3a1c3d', to: '#0f0c1d', angle: 135 },
  { id: 'ember', label: 'جمر', from: '#2b160e', to: '#0c0806', angle: 135 },
  { id: 'forest', label: 'غابة', from: '#0b241c', to: '#07110d', angle: 135 },
  { id: 'rose', label: 'وردي داكن', from: '#3d1028', to: '#12050c', angle: 135 },
  { id: 'paper', label: 'ورقي فاتح', from: '#f5f5f7', to: '#d9d9e0', angle: 135 },
];

export const BACKGROUND_ASSETS: { id: string; label: string; from: string; to: string; angle: number }[] = [
  { id: 'aurora', label: 'شفق', from: '#0f2027', to: '#2c5364', angle: 135 },
  { id: 'violet', label: 'بنفسجي', from: '#41295a', to: '#2f0743', angle: 135 },
  { id: 'sunrise', label: 'شروق', from: '#ff7e5f', to: '#feb47b', angle: 135 },
  { id: 'mint', label: 'نعناع', from: '#0f3443', to: '#34e89e', angle: 135 },
  { id: 'peach', label: 'خوخ', from: '#ffecd2', to: '#fcb69f', angle: 135 },
  { id: 'ink', label: 'حبر', from: '#000000', to: '#1c1c1e', angle: 135 },
  { id: 'candy', label: 'حلوى', from: '#a18cd1', to: '#fbc2eb', angle: 135 },
  { id: 'sky', label: 'سماء', from: '#2193b0', to: '#6dd5ed', angle: 135 },
];

export const PROVIDER_PRESETS: {
  id: AiProviderId;
  name: string;
  baseUrl: string;
  models: string[];
  defaultModel: string;
  needsKey: boolean;
  hint: string;
}[] = [
  {
    id: 'openai',
    name: 'OpenAI',
    baseUrl: 'https://api.openai.com/v1',
    models: ['gpt-4o-mini', 'gpt-4.1-mini', 'gpt-4o', 'gpt-4.1', 'o4-mini'],
    defaultModel: 'gpt-4o-mini',
    needsKey: true,
    hint: 'الأفضل والأكثر توافقاً مع أدوات الذكاء الاصطناعي.',
  },
  {
    id: 'gemini',
    name: 'Google Gemini',
    baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai',
    models: ['gemini-2.5-flash', 'gemini-2.5-pro', 'gemini-2.0-flash'],
    defaultModel: 'gemini-2.5-flash',
    needsKey: true,
    hint: 'عبر واجهة OpenAI المتوافقة من Google AI Studio.',
  },
  {
    id: 'openrouter',
    name: 'OpenRouter',
    baseUrl: 'https://openrouter.ai/api/v1',
    models: [
      'openai/gpt-4o-mini',
      'google/gemini-2.5-flash',
      'anthropic/claude-3.7-sonnet',
      'meta-llama/llama-3.3-70b-instruct',
    ],
    defaultModel: 'openai/gpt-4o-mini',
    needsKey: true,
    hint: 'مفتاح واحد لعشرات النماذج من مزوّدين مختلفين.',
  },
  {
    id: 'groq',
    name: 'Groq',
    baseUrl: 'https://api.groq.com/openai/v1',
    models: ['llama-3.3-70b-versatile', 'openai/gpt-oss-120b', 'qwen/qwen3-32b'],
    defaultModel: 'llama-3.3-70b-versatile',
    needsKey: true,
    hint: 'استجابة فائقة السرعة للنماذج المفتوحة.',
  },
  {
    id: 'deepseek',
    name: 'DeepSeek',
    baseUrl: 'https://api.deepseek.com/v1',
    models: ['deepseek-chat', 'deepseek-reasoner'],
    defaultModel: 'deepseek-chat',
    needsKey: true,
    hint: 'نماذج قوية واقتصادية.',
  },
  {
    id: 'ollama',
    name: 'Ollama (محلي)',
    baseUrl: 'http://localhost:11434/v1',
    models: ['llama3.1', 'qwen2.5:14b', 'mistral'],
    defaultModel: 'llama3.1',
    needsKey: false,
    hint: 'يعمل على جهازك بدون مفتاح. يجب تشغيل Ollama مع OLLAMA_ORIGINS=*.',
  },
  {
    id: 'custom',
    name: 'مخصص (OpenAI-compatible)',
    baseUrl: '',
    models: [],
    defaultModel: '',
    needsKey: true,
    hint: 'أي خدمة تدعم /chat/completions مع أدوات Function Calling.',
  },
];

export const DEFAULT_AI_CONFIG: AiConfig = {
  provider: 'openai',
  baseUrl: 'https://api.openai.com/v1',
  apiKey: '',
  model: 'gpt-4o-mini',
  transcriptionModel: 'whisper-1',
  ttsModel: 'gpt-4o-mini-tts',
  voice: 'alloy',
};

export const TTS_VOICES = ['alloy', 'ash', 'coral', 'echo', 'fable', 'nova', 'onyx', 'sage', 'shimmer'];


export const TRANSITIONS: { id: TransitionId; label: string; hint: string }[] = [
  { id: 'none', label: 'بدون', hint: 'قطع مباشر' },
  { id: 'fade', label: 'تلاشي', hint: 'مزج ناعم بين المقطعين' },
  { id: 'slideLeft', label: 'انزلاق يسار', hint: 'المقطع الجديد يدخل من اليمين' },
  { id: 'slideRight', label: 'انزلاق يمين', hint: 'المقطع الجديد يدخل من اليسار' },
  { id: 'slideUp', label: 'انزلاق أعلى', hint: 'المقطع الجديد يصعد من الأسفل' },
  { id: 'slideDown', label: 'انزلاق أسفل', hint: 'المقطع الجديد ينزل من الأعلى' },
  { id: 'zoom', label: 'تكبير', hint: 'تكبير مع تلاشي' },
  { id: 'spin', label: 'دوران', hint: 'دوران سينمائي' },
  { id: 'flash', label: 'وميض', hint: 'ومضة بيضاء عند القطع' },
  { id: 'glitch', label: 'جليتش', hint: 'تشويش رقمي' },
  { id: 'whipLeft', label: 'ويب يسار', hint: 'انزلاق سريع مع ضبابية' },
  { id: 'whipRight', label: 'ويب يمين', hint: 'انزلاق سريع مع ضبابية' },
  { id: 'iris', label: 'دائرة', hint: 'فتحة دائرية تكشف المقطع' },
];

export const EFFECTS: { id: EffectId; label: string; hint: string }[] = [
  { id: 'none', label: 'بدون', hint: 'بدون تأثير زمني' },
  { id: 'glitch', label: 'جليتش', hint: 'تقطيع وتشويش رقمي' },
  { id: 'vhs', label: 'VHS', hint: 'شريط فيديو قديم' },
  { id: 'grain', label: 'حبيبات', hint: 'حبيبات فيلم' },
  { id: 'shake', label: 'اهتزاز', hint: 'رجّة كاميرا' },
  { id: 'lightLeak', label: 'تسريب ضوء', hint: 'وهج دافئ متحرك' },
  { id: 'pulse', label: 'نبض', hint: 'نبض تكبير إيقاعي' },
  { id: 'flicker', label: 'وميض قديم', hint: 'تذبذب إضاءة' },
  { id: 'dream', label: 'حلم', hint: 'ضبابية ووهج ناعم' },
  { id: 'rgbSplit', label: 'انفصال الألوان', hint: 'إزاحة أحمر/سماوي' },
];

export const MASKS: { id: MaskId; label: string }[] = [
  { id: 'none', label: 'بدون' },
  { id: 'rect', label: 'مستطيل' },
  { id: 'circle', label: 'دائرة' },
  { id: 'linearLeft', label: 'تلاشي لليسار' },
  { id: 'linearRight', label: 'تلاشي لليمين' },
  { id: 'linearTop', label: 'تلاشي للأعلى' },
  { id: 'linearBottom', label: 'تلاشي للأسفل' },
];

export const BLEND_MODES: { id: BlendModeId; label: string }[] = [
  { id: 'normal', label: 'عادي' },
  { id: 'screen', label: 'شاشة (إضاءة)' },
  { id: 'multiply', label: 'ضرب (تعتيم)' },
  { id: 'overlay', label: 'تراكب' },
  { id: 'soft-light', label: 'ضوء ناعم' },
  { id: 'hard-light', label: 'ضوء قوي' },
  { id: 'lighten', label: 'أفتح' },
  { id: 'darken', label: 'أغمق' },
  { id: 'color-dodge', label: 'تفتيح لوني' },
  { id: 'difference', label: 'اختلاف' },
];

export const CHROMA_PRESETS: { color: string; label: string }[] = [
  { color: '#00ff00', label: 'أخضر' },
  { color: '#00b140', label: 'أخضر داكن' },
  { color: '#0047bb', label: 'أزرق' },
];

export const createDefaultProject = (): Project => ({
  id: 'proj_' + Math.random().toString(36).slice(2, 10),
  name: 'مشروعي الأول',
  aspect: '16:9',
  background: DEFAULT_BACKGROUND,
  background2: DEFAULT_BACKGROUND_2,
  fps: 30,
  tracks: DEFAULT_TRACKS.map((t) => ({ ...t })),
  clips: [],
  updatedAt: Date.now(),
});

export const LIMITS = {
  minClip: 0.1,
  minZoom: 16,
  maxZoom: 320,
  maxHistory: 60,
  maxAiRounds: 14,
};

export const STORAGE_KEYS = {
  project: 'montage.project.v1',
  ai: 'montage.ai.v1',
  chat: 'montage.chat.v1',
};

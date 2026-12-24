import type { AspectId, Clip, MediaAsset, Project, TextPresetId, Track } from '../types';
import { DEFAULT_BACKGROUND, DEFAULT_BACKGROUND_2, TEXT_PRESET_MAP } from './constants';
import { makeClip } from './timeline';
import { uid } from './utils';

export interface TemplateDef {
  id: string;
  name: string;
  desc: string;
  aspect: AspectId;
  badge: string;
  gradient: string;
  seconds: number;
  shots: number;
  build: (visuals: MediaAsset[], audio?: MediaAsset) => Project;
}

const preset = (id: TextPresetId): Partial<Clip> => {
  const p = TEXT_PRESET_MAP[id];
  const out: Partial<Clip> = { ...p };
  delete (out as Record<string, unknown>).id;
  delete (out as Record<string, unknown>).label;
  delete (out as Record<string, unknown>).sample;
  return out;
};

const tracks = (): Track[] => [
  { id: 'track-text', type: 'text', name: 'النصوص', muted: false, hidden: false, locked: false },
  { id: 'track-text-2', type: 'text', name: 'نصوص 2', muted: false, hidden: false, locked: false },
  { id: 'track-overlay', type: 'video', name: 'فيديو إضافي', muted: false, hidden: false, locked: false },
  { id: 'track-main', type: 'video', name: 'الفيديو الرئيسي', muted: false, hidden: false, locked: false },
  { id: 'track-audio', type: 'audio', name: 'الصوت', muted: false, hidden: false, locked: false },
];

const baseProject = (name: string, aspect: AspectId): Project => ({
  id: uid('proj'),
  name,
  aspect,
  background: DEFAULT_BACKGROUND,
  background2: DEFAULT_BACKGROUND_2,
  fps: 30,
  tracks: tracks(),
  clips: [],
  updatedAt: Date.now(),
});

const visualAt = (visuals: MediaAsset[], i: number): MediaAsset | undefined =>
  visuals.length ? visuals[i % visuals.length] : undefined;

const addShot = (
  project: Project,
  visuals: MediaAsset[],
  index: number,
  start: number,
  duration: number,
  extra: Partial<Clip>,
): void => {
  const asset = visualAt(visuals, index);
  if (!asset) return;
  project.clips.push(
    makeClip('image', 'track-main', {
      mediaId: asset.id,
      name: asset.name,
      start,
      duration,
      ...extra,
    }),
  );
};

const addText = (
  project: Project,
  presetId: TextPresetId,
  text: string,
  opts: Partial<Clip> & { trackId?: string },
): void => {
  project.clips.push(
    makeClip('text', opts.trackId ?? 'track-text', {
      ...preset(presetId),
      text,
      name: `نص · ${text}`,
      ...opts,
    }),
  );
};

const addMusic = (project: Project, audio: MediaAsset | undefined, duration: number, volume = 0.85): void => {
  if (!audio) return;
  project.clips.push(
    makeClip('audio', 'track-audio', {
      mediaId: audio.id,
      name: audio.name,
      start: 0,
      duration: Math.min(duration, audio.duration || duration),
      volume,
      fadeIn: 0.6,
      fadeOut: 1.2,
    }),
  );
};

/* ------------------------------------------------------------------ */
/* Built-in templates                                                  */
/* ------------------------------------------------------------------ */

export const TEMPLATES: TemplateDef[] = [
  {
    id: 'reels-beat',
    name: 'ريلز على الإيقاع',
    desc: 'قطع سريع كل 1.8 ثانية مع نبض وتقريب بطيء وعناوين جريئة — مثالي لإنستغرام وتيك توك.',
    aspect: '9:16',
    badge: 'ترند',
    gradient: 'linear-gradient(135deg,#ff375f,#ff9f0a 55%,#bf5af2)',
    seconds: 9,
    shots: 5,
    build: (visuals, audio) => {
      const project = baseProject('قالب · ريلز على الإيقاع', '9:16');
      const shot = 1.8;
      const filters: Clip['filter'][] = ['vivid', 'warm', 'vivid', 'cool', 'vivid'];
      const anims: Clip['animIn'][] = ['zoomIn', 'pop', 'zoomIn', 'slideUp', 'zoomIn'];
      for (let i = 0; i < 5; i++) {
        addShot(project, visuals, i, i * shot, shot, {
          filter: filters[i],
          animIn: anims[i],
          animOut: 'fade',
          animDur: 0.28,
          transition: i === 0 ? 'none' : 'zoom',
          transitionDur: 0.25,
          effect: i % 2 === 1 ? 'pulse' : 'none',
          effectIntensity: 45,
          keyframes:
            i % 2 === 0
              ? [
                  {
                    id: uid('kf'),
                    t: 0,
                    x: 0.5,
                    y: 0.5,
                    scale: 1,
                    rotation: 0,
                    opacity: 1,
                    volume: 1,
                    ease: 'linear',
                  },
                  {
                    id: uid('kf'),
                    t: shot,
                    x: 0.5,
                    y: 0.5,
                    scale: 1.12,
                    rotation: 0,
                    opacity: 1,
                    volume: 1,
                    ease: 'linear',
                  },
                ]
              : [],
        });
      }
      addText(project, 'title', 'اصنع الترند 🔥', {
        start: 0.2,
        duration: 2.4,
        y: 0.42,
        fontSize: 104,
        strokeWidth: 4,
        strokeColor: '#000000',
      });
      const captions = ['خطوة أولى', 'خطوة ثانية', 'خطوة ثالثة', 'خطوة رابعة', 'النتيجة!'];
      captions.forEach((c, i) => {
        addText(project, 'caption', c, {
          start: i * shot + 0.25,
          duration: shot - 0.45,
          y: 0.8,
          fontSize: 46,
        });
      });
      project.clips.push(
        makeClip('sticker', 'track-overlay', {
          text: '⚡',
          name: 'ملصق ⚡',
          start: 0.7,
          duration: 1.6,
          x: 0.8,
          y: 0.24,
          fontSize: 130,
          animIn: 'bounce',
          animOut: 'fade',
          animDur: 0.45,
        }),
      );
      addMusic(project, audio, 9, 0.9);
      return project;
    },
  },
  {
    id: 'cinematic',
    name: 'عرض سينمائي',
    desc: 'لقطات هادئة 4 ثوانٍ، انتقالات تلاشي، تسريب ضوء وفلتر سينمائي مع عنوان وفاصل اقتباس.',
    aspect: '16:9',
    badge: 'سينما',
    gradient: 'linear-gradient(135deg,#0f2027,#2c5364 55%,#d98a4e)',
    seconds: 16,
    shots: 4,
    build: (visuals, audio) => {
      const project = baseProject('قالب · عرض سينمائي', '16:9');
      const shot = 4;
      const filters: Clip['filter'][] = ['cinematic', 'cool', 'warm', 'cinematic'];
      for (let i = 0; i < 4; i++) {
        addShot(project, visuals, i, i * shot, shot, {
          filter: filters[i],
          animIn: i === 0 ? 'fade' : 'zoomIn',
          animOut: 'fade',
          animDur: 0.7,
          transition: i === 0 ? 'none' : 'fade',
          transitionDur: 0.8,
          effect: i === 1 || i === 3 ? 'lightLeak' : 'none',
          effectIntensity: 40,
          keyframes: [
            {
              id: uid('kf'),
              t: 0,
              x: 0.5,
              y: 0.5,
              scale: i % 2 === 0 ? 1.06 : 1.12,
              rotation: 0,
              opacity: 1,
              volume: 1,
              ease: 'linear',
            },
            {
              id: uid('kf'),
              t: shot,
              x: 0.5,
              y: 0.5,
              scale: i % 2 === 0 ? 1.12 : 1.04,
              rotation: 0,
              opacity: 1,
              volume: 1,
              ease: 'linear',
            },
          ],
        });
      }
      addText(project, 'title', 'لحظات لا تُنسى', {
        start: 0.6,
        duration: 3.2,
        y: 0.42,
        fontSize: 108,
      });
      addText(project, 'subtitle', 'مونتاج سينمائي جاهز للتعديل', {
        start: 1.4,
        duration: 2.3,
        y: 0.64,
        fontSize: 40,
      });
      addText(project, 'quote', '«كل صورة تحكي حكاية»', {
        start: 8.4,
        duration: 3,
        y: 0.78,
        fontSize: 50,
        trackId: 'track-text-2',
      });
      project.clips.push(
        makeClip('sticker', 'track-overlay', {
          text: '✨',
          name: 'ملصق ✨',
          start: 0.9,
          duration: 2.6,
          x: 0.8,
          y: 0.26,
          fontSize: 120,
          animIn: 'pop',
          animOut: 'fade',
          animDur: 0.6,
        }),
      );
      addMusic(project, audio, 16, 0.8);
      return project;
    },
  },
  {
    id: 'tiktok-glitch',
    name: 'تيك توك جليتش',
    desc: 'قطع خاطف 1.4 ثانية، انتقالات وتأثيرات جليتش وانفصال ألوان ونص أبيض بحدّ أسود.',
    aspect: '9:16',
    badge: 'جليتش',
    gradient: 'linear-gradient(135deg,#0a84ff,#5e5ce6 45%,#ff375f)',
    seconds: 8.4,
    shots: 6,
    build: (visuals, audio) => {
      const project = baseProject('قالب · تيك توك جليتش', '9:16');
      const shot = 1.4;
      const filters: Clip['filter'][] = ['vivid', 'bw', 'cool', 'vivid', 'dramatic', 'vivid'];
      const effects: Clip['effect'][] = ['none', 'rgbSplit', 'glitch', 'vhs', 'rgbSplit', 'glitch'];
      for (let i = 0; i < 6; i++) {
        addShot(project, visuals, i, i * shot, shot, {
          filter: filters[i],
          animIn: 'zoomIn',
          animOut: 'fade',
          animDur: 0.2,
          transition: i === 0 ? 'none' : i % 2 === 0 ? 'glitch' : 'whipLeft',
          transitionDur: 0.3,
          effect: effects[i],
          effectIntensity: 55,
        });
      }
      addText(project, 'title', 'لا يفوتك!', {
        start: 0.15,
        duration: 2.2,
        y: 0.4,
        fontSize: 118,
        bold: true,
        strokeWidth: 5,
        strokeColor: '#000000',
      });
      const lines = ['شاهد للنهاية', 'معلومة سريعة', 'جرّبها الآن'];
      lines.forEach((t, i) => {
        addText(project, 'caption', t, {
          start: i * 2.8 + 0.3,
          duration: 2.2,
          y: 0.8,
          fontSize: 54,
          bgColor: '#ff375f',
          bgOpacity: 0.92,
          bold: true,
        });
      });
      project.clips.push(
        makeClip('sticker', 'track-overlay', {
          text: '🎬',
          name: 'ملصق 🎬',
          start: 0.5,
          duration: 1.5,
          x: 0.8,
          y: 0.22,
          fontSize: 130,
          animIn: 'spin',
          animOut: 'fade',
          animDur: 0.4,
        }),
      );
      addMusic(project, audio, 8.4, 0.95);
      return project;
    },
  },
  {
    id: 'memories',
    name: 'ذكريات',
    desc: 'ألوان دافئة وحبيبات فيلم وانتقالات ناعمة مع اقتباس وتاريخ — للذكريات والسفر.',
    aspect: '4:5',
    badge: 'دافئ',
    gradient: 'linear-gradient(135deg,#3e2723,#a1887f 55%,#ffcc80)',
    seconds: 12.8,
    shots: 4,
    build: (visuals, audio) => {
      const project = baseProject('قالب · ذكريات', '4:5');
      const shot = 3.2;
      const filters: Clip['filter'][] = ['vintage', 'warm', 'fade', 'vintage'];
      for (let i = 0; i < 4; i++) {
        addShot(project, visuals, i, i * shot, shot, {
          filter: filters[i],
          animIn: 'fade',
          animOut: 'fade',
          animDur: 0.6,
          transition: i === 0 ? 'none' : 'fade',
          transitionDur: 0.7,
          effect: i % 2 === 0 ? 'grain' : 'flicker',
          effectIntensity: 45,
        });
      }
      addText(project, 'quote', 'ذكرياتٌ لا تشيخ', {
        start: 0.5,
        duration: 2.8,
        y: 0.3,
        fontSize: 76,
      });
      addText(project, 'minimal', 'صيف 2026', {
        start: 8.6,
        duration: 2.6,
        y: 0.84,
        fontSize: 40,
      });
      project.clips.push(
        makeClip('sticker', 'track-overlay', {
          text: '📷',
          name: 'ملصق 📷',
          start: 1,
          duration: 2.4,
          x: 0.79,
          y: 0.2,
          fontSize: 110,
          animIn: 'pop',
          animOut: 'fade',
          animDur: 0.5,
        }),
      );
      addMusic(project, audio, 12.8, 0.75);
      return project;
    },
  },
  {
    id: 'promo',
    name: 'إعلان سريع',
    desc: 'مربع 1:1 بثلاث لقطات وانتقالات دائرية ونص سفلي احترافي — للمتاجر والإعلانات.',
    aspect: '1:1',
    badge: 'إعلان',
    gradient: 'linear-gradient(135deg,#0a84ff,#30d158 60%,#ffd60a)',
    seconds: 7.8,
    shots: 3,
    build: (visuals, audio) => {
      const project = baseProject('قالب · إعلان سريع', '1:1');
      const shot = 2.6;
      for (let i = 0; i < 3; i++) {
        addShot(project, visuals, i, i * shot, shot, {
          filter: i === 1 ? 'vivid' : 'cinematic',
          animIn: i === 0 ? 'fade' : 'zoomIn',
          animOut: 'fade',
          animDur: 0.4,
          transition: i === 0 ? 'none' : i === 1 ? 'iris' : 'slideUp',
          transitionDur: 0.45,
          effect: i === 1 ? 'lightLeak' : 'none',
          effectIntensity: 35,
        });
      }
      addText(project, 'lower_third', 'عرض خاص', {
        start: 0.4,
        duration: 2.2,
        y: 0.82,
        x: 0.5,
        fontSize: 56,
      });
      addText(project, 'title', 'خصم 50%', {
        start: 2.8,
        duration: 2.2,
        y: 0.38,
        fontSize: 112,
        color: '#ffd60a',
      });
      addText(project, 'caption', 'اطلب الآن', {
        start: 5.2,
        duration: 2.2,
        y: 0.78,
        fontSize: 50,
        bgColor: '#0a84ff',
        bgOpacity: 0.95,
        bold: true,
      });
      project.clips.push(
        makeClip('sticker', 'track-overlay', {
          text: '🛍️',
          name: 'ملصق 🛍️',
          start: 2.9,
          duration: 2,
          x: 0.78,
          y: 0.2,
          fontSize: 120,
          animIn: 'pop',
          animOut: 'fade',
          animDur: 0.45,
        }),
      );
      addMusic(project, audio, 7.8, 0.8);
      return project;
    },
  },
];

export const getTemplate = (id: string): TemplateDef | undefined => TEMPLATES.find((t) => t.id === id);

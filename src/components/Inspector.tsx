import { useEffect, useState, type CSSProperties } from 'react';
import {
  AlignCenter,
  AlignLeft,
  AlignRight,
  Bold,
  Clock,
  Copy,
  Film,
  Image as ImageIcon,
  Italic,
  Lightbulb,
  Lock,
  Music,
  Palette,
  RotateCcw,
  SlidersHorizontal,
  Sparkles,
  Sticker,
  Trash2,
  Type,
  Volume2,
  Wand2,
  X,
} from 'lucide-react';
import { useEditorStore } from '../store';
import {
  ANIMATIONS,
  ASPECT_LIST,
  ASPECTS,
  BACKGROUND_PRESETS,
  FILTERS,
  FONTS,
} from '../lib/constants';
import { maxClipDuration } from '../lib/timeline';
import { formatTime } from '../lib/utils';
import type { Clip } from '../types';
import { ColorField, NumberField, RangeField, Toggle } from './ui';

const TYPE_LABEL: Record<Clip['type'], string> = {
  video: 'فيديو',
  image: 'صورة',
  text: 'نص',
  sticker: 'ملصق',
  audio: 'صوت',
};

const TYPE_ICON: Record<Clip['type'], typeof Film> = {
  video: Film,
  image: ImageIcon,
  text: Type,
  sticker: Sticker,
  audio: Music,
};

const TEXT_COLORS = ['#ffffff', '#ffd60a', '#ff9f0a', '#ff375f', '#bf5af2', '#64d2ff', '#30d158', '#000000'];

const signed = (v: number): string => (v > 0 ? `+${Math.round(v)}` : `${Math.round(v)}`);

export default function Inspector() {
  const selectedId = useEditorStore((s) => s.selectedClipId);
  const clips = useEditorStore((s) => s.project.clips);
  const clip = selectedId ? clips.find((c) => c.id === selectedId) ?? null : null;
  const selectClip = useEditorStore((s) => s.selectClip);

  return (
    <aside className="panel inspector-panel">
      <div className="inspector-head">
        <div className="inspector-head-title">
          <SlidersHorizontal size={16} />
          <span>{clip ? 'خصائص المقطع' : 'إعدادات المشروع'}</span>
        </div>
        {clip && (
          <button className="icon-btn small" onClick={() => selectClip(null)} title="إلغاء التحديد (Esc)" aria-label="إلغاء التحديد">
            <X size={15} />
          </button>
        )}
      </div>
      <div className="inspector-body">
        {clip ? <ClipInspector key={clip.id} clip={clip} /> : <ProjectInspector />}
      </div>
    </aside>
  );
}

/* ------------------------------------------------------------------ */
/* Project inspector                                                   */
/* ------------------------------------------------------------------ */

function ProjectInspector() {
  const project = useEditorStore((s) => s.project);
  const setProjectSettings = useEditorStore((s) => s.setProjectSettings);
  const pushHistory = useEditorStore((s) => s.pushHistory);
  const [nameDraft, setNameDraft] = useState(project.name);

  useEffect(() => {
    setNameDraft(project.name);
  }, [project.name]);

  const commitName = () => {
    const v = nameDraft.trim();
    if (v && v !== project.name) setProjectSettings({ name: v });
    else setNameDraft(project.name);
  };

  const duration = project.clips.reduce((m, c) => Math.max(m, c.start + c.duration), 0);
  const textTracks = project.tracks.filter((t) => t.type === 'text').length;
  const videoTracks = project.tracks.filter((t) => t.type === 'video').length;

  return (
    <div className="insp-empty">
      <div className="insp-hero">
        <div className="insp-hero-icon">
          <Sparkles size={18} />
        </div>
        <div>
          <b>لوحة التحكم بالمشروع</b>
          <span>اختر أي مقطع من التايملاين لتعديل خصائصه، أو اضبط إعدادات المشروع العامة من هنا.</span>
        </div>
      </div>

      <div className="insp-section">
        <div className="insp-title">اسم المشروع</div>
        <input
          className="text-input"
          value={nameDraft}
          spellCheck={false}
          onChange={(e) => setNameDraft(e.target.value)}
          onBlur={commitName}
          onKeyDown={(e) => {
            if (e.key === 'Enter') (e.target as HTMLInputElement).blur();
          }}
        />
      </div>

      <div className="insp-section">
        <div className="insp-title">أبعاد الفيديو</div>
        <div className="aspect-grid">
          {ASPECT_LIST.map((a) => {
            const dims: Record<string, CSSProperties> = {
              '16:9': { width: 28, height: 16 },
              '9:16': { width: 16, height: 28 },
              '1:1': { width: 24, height: 24 },
              '4:5': { width: 21, height: 26 },
            };
            return (
              <button
                key={a.id}
                className={`aspect-card ${project.aspect === a.id ? 'active' : ''}`}
                onClick={() => setProjectSettings({ aspect: a.id })}
                title={`${a.label} — ${a.hint}`}
              >
                <span className="aspect-rect">
                  <i style={dims[a.id]} />
                </span>
                <b>{a.label}</b>
                <span>{a.hint.split(' · ')[0]}</span>
              </button>
            );
          })}
        </div>
      </div>

      <div className="insp-section">
        <div className="insp-title">
          خلفية المشروع
          <button
            className="reset-link"
            onClick={() =>
              setProjectSettings({ background: '#050507', background2: '#12131c' })
            }
          >
            افتراضي
          </button>
        </div>
        <div className="swatch-row" style={{ marginBottom: 10 }}>
          {BACKGROUND_PRESETS.map((b) => (
            <button
              key={b.id}
              className={`swatch big ${project.background === b.from && project.background2 === b.to ? 'active' : ''}`}
              style={{ background: `linear-gradient(${b.angle}deg, ${b.from}, ${b.to})` }}
              title={b.label}
              onClick={() => setProjectSettings({ background: b.from, background2: b.to })}
              aria-label={`خلفية ${b.label}`}
            />
          ))}
        </div>
        <div className="field-row two">
          <div className="field">
            <label>اللون الأول</label>
            <ColorField
              value={project.background}
              onBegin={pushHistory}
              onChange={(hex) => setProjectSettings({ background: hex }, { history: false })}
            />
          </div>
          <div className="field">
            <label>اللون الثاني</label>
            <ColorField
              value={project.background2}
              onBegin={pushHistory}
              onChange={(hex) => setProjectSettings({ background2: hex }, { history: false })}
            />
          </div>
        </div>
      </div>

      <div className="insp-section">
        <div className="insp-title">معدل الإطارات (FPS)</div>
        <div className="segmented">
          {[24, 25, 30, 50, 60].map((fps) => (
            <button
              key={fps}
              className={project.fps === fps ? 'active' : ''}
              onClick={() => setProjectSettings({ fps })}
            >
              {fps}
            </button>
          ))}
        </div>
      </div>

      <div className="insp-section">
        <div className="insp-title">نظرة عامة</div>
        <div className="project-stats">
          <div className="stat-card">
            <b>{formatTime(duration, false)}</b>
            <span>المدة</span>
          </div>
          <div className="stat-card">
            <b>{project.clips.length}</b>
            <span>المقاطع</span>
          </div>
          <div className="stat-card">
            <b>{project.tracks.length}</b>
            <span>المسارات</span>
          </div>
        </div>
        <div className="project-stats" style={{ marginTop: 7 }}>
          <div className="stat-card">
            <b>{videoTracks}</b>
            <span>مسارات الفيديو</span>
          </div>
          <div className="stat-card">
            <b>{textTracks}</b>
            <span>مسارات النصوص</span>
          </div>
          <div className="stat-card">
            <b>{project.aspect}</b>
            <span>الأبعاد</span>
          </div>
        </div>
      </div>

      <div className="insp-tip">
        <Lightbulb size={14} />
        <span>
          انقر على أي مقطع في التايملاين لفتح خصائصه: الفلاتر، الحركة، الصوت، النص والموضع. ويمكنك سحب المقاطع وتغيير
          حدودها مباشرة من التايملاين.
        </span>
      </div>
    </div>
  );
}

/* ------------------------------------------------------------------ */
/* Clip inspector                                                      */
/* ------------------------------------------------------------------ */

function ClipInspector({ clip }: { clip: Clip }) {
  const project = useEditorStore((s) => s.project);
  const media = useEditorStore((s) => s.media);
  const updateClip = useEditorStore((s) => s.updateClip);
  const pushHistory = useEditorStore((s) => s.pushHistory);
  const duplicateClip = useEditorStore((s) => s.duplicateClip);
  const deleteClip = useEditorStore((s) => s.deleteClip);
  const selectClip = useEditorStore((s) => s.selectClip);
  const notify = useEditorStore((s) => s.notify);

  const track = project.tracks.find((t) => t.id === clip.trackId);
  const asset = clip.mediaId ? media.find((m) => m.id === clip.mediaId) : undefined;
  const locked = !!track?.locked;
  const Icon = TYPE_ICON[clip.type];
  const isVisual = clip.type === 'video' || clip.type === 'image' || clip.type === 'sticker';
  const isMediaVisual = clip.type === 'video' || clip.type === 'image';
  const isText = clip.type === 'text';
  const isSticker = clip.type === 'sticker';
  const hasAudio = clip.type === 'video' || clip.type === 'audio';

  const update = (patch: Partial<Clip>, live = false) => {
    updateClip(clip.id, patch, { history: !live });
  };

  const maxDuration =
    clip.type === 'image' || clip.type === 'text' || clip.type === 'sticker'
      ? 3600
      : Math.max(0.1, maxClipDuration(clip, asset));

  const defaultAnimOut = isSticker || isText ? 'fade' : 'none';

  const filtersDirty =
    clip.filter !== 'none' ||
    clip.brightness !== 0 ||
    clip.contrast !== 0 ||
    clip.saturation !== 0 ||
    clip.temperature !== 0 ||
    clip.vignette !== 0 ||
    clip.blur !== 0;

  return (
    <div>
      <div className="clip-head-card">
        <div className={`clip-type-icon ${clip.type}`}>{isSticker ? clip.text : <Icon size={17} />}</div>
        <div className="clip-head-info">
          <div className="clip-head-name" title={clip.name}>
            {clip.name}
          </div>
          <div className="clip-head-meta">
            {TYPE_LABEL[clip.type]} · {track?.name ?? 'مسار محذوف'}
            {locked && (
              <span className="lock">
                <Lock size={10} /> مقفل
              </span>
            )}
          </div>
        </div>
      </div>

      {locked && (
        <div className="insp-tip" style={{ marginBottom: 10, background: 'rgba(255,159,10,.08)' }}>
          <Lock size={14} />
          <span>هذا المسار مقفل. افتح القفل من رأس المسار في التايملاين لتتمكن من التعديل.</span>
        </div>
      )}

      <fieldset className="insp-fieldset" disabled={locked}>
        {/* Timing */}
        <div className="insp-section">
          <div className="insp-title">
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
              <Clock size={12} /> التوقيت
            </span>
          </div>
          <div className="field-row two">
            <NumberField
              label="البداية"
              value={clip.start}
              min={0}
              max={3600}
              step={0.1}
              suffix="ث"
              onCommit={(v) => update({ start: v })}
            />
            <NumberField
              label="المدة"
              value={clip.duration}
              min={0.1}
              max={Math.max(0.1, maxDuration)}
              step={0.1}
              suffix="ث"
              onCommit={(v) => update({ duration: v })}
            />
          </div>
          {asset && (clip.type === 'video' || clip.type === 'audio') && (
            <div style={{ marginTop: 7, fontSize: 10, color: 'var(--muted-2)', direction: 'ltr', textAlign: 'right' }}>
              {formatTime(clip.sourceStart)} → {formatTime(clip.sourceStart + clip.duration * clip.speed)}
              <span style={{ color: 'var(--muted-2)' }}> · {asset.name}</span>
            </div>
          )}
          {clip.type === 'video' && (
            <>
              <RangeField
                label="سرعة التشغيل"
                value={clip.speed}
                min={0.25}
                max={3}
                step={0.05}
                format={(v) => `${v.toFixed(2)}×`}
                onBegin={pushHistory}
                onChange={(v) => update({ speed: v }, true)}
              />
              <div className="segmented" style={{ marginTop: 4 }}>
                {[0.5, 1, 1.5, 2].map((sp) => (
                  <button
                    key={sp}
                    className={Math.abs(clip.speed - sp) < 0.026 ? 'active' : ''}
                    onClick={() => update({ speed: sp })}
                  >
                    {sp}×
                  </button>
                ))}
              </div>
            </>
          )}
        </div>

        {/* Text content */}
        {isText && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Type size={12} /> النص
              </span>
            </div>
            <textarea
              className="textarea"
              value={clip.text}
              placeholder="اكتب النص هنا…"
              spellCheck={false}
              rows={3}
              onFocus={() => pushHistory()}
              onChange={(e) => update({ text: e.target.value }, true)}
            />
          </div>
        )}

        {isSticker && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Sticker size={12} /> الملصق
              </span>
            </div>
            <div className="field">
              <label>الرمز التعبيري</label>
              <input
                className="text-input"
                value={clip.text}
                style={{ fontSize: 20, height: 42, textAlign: 'center' }}
                onFocus={() => pushHistory()}
                onChange={(e) => update({ text: e.target.value }, true)}
              />
            </div>
          </div>
        )}

        {/* Typography */}
        {isText && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Palette size={12} /> الخط والألوان
              </span>
            </div>
            <div className="field" style={{ marginBottom: 10 }}>
              <label>الخط</label>
              <select
                className="select-input"
                value={clip.fontFamily}
                onChange={(e) => update({ fontFamily: e.target.value })}
              >
                {FONTS.map((f) => (
                  <option key={f.id} value={f.id}>
                    {f.label}
                  </option>
                ))}
              </select>
            </div>
            <RangeField
              label="حجم الخط"
              value={clip.fontSize}
              min={16}
              max={220}
              step={1}
              format={(v) => `${Math.round(v)}px`}
              onBegin={pushHistory}
              onChange={(v) => update({ fontSize: v }, true)}
            />
            <div className="field" style={{ marginBottom: 8 }}>
              <label>لون النص</label>
              <div className="swatch-row" style={{ marginBottom: 7 }}>
                {TEXT_COLORS.map((c) => (
                  <button
                    key={c}
                    className={`swatch ${clip.color.toLowerCase() === c ? 'active' : ''}`}
                    style={{ background: c }}
                    onClick={() => update({ color: c })}
                    aria-label={`لون ${c}`}
                  />
                ))}
              </div>
              <ColorField
                value={clip.color}
                onBegin={pushHistory}
                onChange={(hex) => update({ color: hex }, true)}
              />
            </div>
            <div className="field-row two" style={{ marginBottom: 9 }}>
              <div className="field">
                <span className="field-label">النمط</span>
                <div className="segmented">
                  <button className={clip.bold ? 'active' : ''} onClick={() => update({ bold: !clip.bold })} title="عريض">
                    <Bold size={13} />
                  </button>
                  <button className={clip.italic ? 'active' : ''} onClick={() => update({ italic: !clip.italic })} title="مائل">
                    <Italic size={13} />
                  </button>
                </div>
              </div>
              <div className="field">
                <span className="field-label">المحاذاة</span>
                <div className="segmented">
                  <button className={clip.align === 'right' ? 'active' : ''} onClick={() => update({ align: 'right' })} title="يمين">
                    <AlignRight size={13} />
                  </button>
                  <button className={clip.align === 'center' ? 'active' : ''} onClick={() => update({ align: 'center' })} title="وسط">
                    <AlignCenter size={13} />
                  </button>
                  <button className={clip.align === 'left' ? 'active' : ''} onClick={() => update({ align: 'left' })} title="يسار">
                    <AlignLeft size={13} />
                  </button>
                </div>
              </div>
            </div>
            <RangeField
              label="تباعد الأحرف"
              value={clip.letterSpacing}
              min={-10}
              max={30}
              step={0.5}
              format={(v) => `${v > 0 ? '+' : ''}${v}px`}
              onBegin={pushHistory}
              onChange={(v) => update({ letterSpacing: v }, true)}
            />
            <RangeField
              label="ارتفاع السطر"
              value={clip.lineHeight}
              min={0.9}
              max={2.2}
              step={0.05}
              format={(v) => v.toFixed(2)}
              onBegin={pushHistory}
              onChange={(v) => update({ lineHeight: v }, true)}
            />
            <RangeField
              label="أقصى عرض للنص"
              value={clip.maxWidth}
              min={0.2}
              max={1}
              step={0.01}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ maxWidth: v }, true)}
            />
            <div className="toggle-row">
              <span>ظل خلف النص</span>
              <Toggle checked={clip.shadow} onChange={(v) => update({ shadow: v, ...(v ? { glow: false } : {}) })} label="ظل النص" />
            </div>
            <div className="toggle-row">
              <span>توهج نيون</span>
              <Toggle checked={clip.glow} onChange={(v) => update({ glow: v, ...(v ? { shadow: true } : {}) })} label="توهج النص" />
            </div>
          </div>
        )}

        {/* Text box / outline */}
        {isText && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Palette size={12} /> الصندوق والإطار
              </span>
            </div>
            <div className="toggle-row" style={{ marginBottom: 8 }}>
              <span>خلفية خلف النص</span>
              <Toggle checked={clip.bgEnabled} onChange={(v) => update({ bgEnabled: v })} label="خلفية النص" />
            </div>
            {clip.bgEnabled && (
              <div style={{ marginBottom: 9 }}>
                <div className="swatch-row" style={{ marginBottom: 7 }}>
                  {['#000000', '#ffffff', '#0a84ff', '#5e5ce6', '#ff375f', '#ff9f0a', '#30d158', '#1c1c1e'].map((c) => (
                    <button
                      key={c}
                      className={`swatch ${clip.bgColor.toLowerCase() === c ? 'active' : ''}`}
                      style={{ background: c }}
                      onClick={() => update({ bgColor: c })}
                      aria-label={`خلفية ${c}`}
                    />
                  ))}
                </div>
                <ColorField
                  value={clip.bgColor}
                  onBegin={pushHistory}
                  onChange={(hex) => update({ bgColor: hex }, true)}
                />
                <div style={{ height: 8 }} />
                <RangeField
                  label="شفافية الخلفية"
                  value={clip.bgOpacity}
                  min={0}
                  max={1}
                  step={0.01}
                  format={(v) => `${Math.round(v * 100)}%`}
                  onBegin={pushHistory}
                  onChange={(v) => update({ bgOpacity: v }, true)}
                />
                <div className="field-row three">
                  <RangeField
                    label="حشوة أفقية"
                    value={clip.padX}
                    min={0}
                    max={90}
                    step={1}
                    format={(v) => `${Math.round(v)}`}
                    onBegin={pushHistory}
                    onChange={(v) => update({ padX: v }, true)}
                  />
                  <RangeField
                    label="حشوة رأسية"
                    value={clip.padY}
                    min={0}
                    max={70}
                    step={1}
                    format={(v) => `${Math.round(v)}`}
                    onBegin={pushHistory}
                    onChange={(v) => update({ padY: v }, true)}
                  />
                  <RangeField
                    label="الاستدارة"
                    value={clip.radius}
                    min={0}
                    max={90}
                    step={1}
                    format={(v) => `${Math.round(v)}`}
                    onBegin={pushHistory}
                    onChange={(v) => update({ radius: v }, true)}
                  />
                </div>
              </div>
            )}
            <div className="toggle-row" style={{ marginBottom: clip.strokeWidth > 0 ? 8 : 0 }}>
              <span>حدّ حول النص</span>
              <Toggle
                checked={clip.strokeWidth > 0}
                onChange={(v) => update({ strokeWidth: v ? clip.strokeWidth || 3 : 0 })}
                label="حد النص"
              />
            </div>
            {clip.strokeWidth > 0 && (
              <>
                <div style={{ marginBottom: 8 }}>
                  <ColorField
                    value={clip.strokeColor}
                    onBegin={pushHistory}
                    onChange={(hex) => update({ strokeColor: hex }, true)}
                  />
                </div>
                <RangeField
                  label="سماكة الحد"
                  value={clip.strokeWidth}
                  min={0.5}
                  max={12}
                  step={0.5}
                  format={(v) => `${v}px`}
                  onBegin={pushHistory}
                  onChange={(v) => update({ strokeWidth: v }, true)}
                />
              </>
            )}
          </div>
        )}

        {/* Transform */}
        {(isVisual || isText) && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <SlidersHorizontal size={12} /> {isText || isSticker ? 'الموضع والحجم' : 'المظهر والموضع'}
              </span>
              <button
                className="reset-link"
                onClick={() =>
                  update({
                    x: 0.5,
                    y: 0.5,
                    scale: 1,
                    rotation: 0,
                    opacity: 1,
                    ...(isMediaVisual ? { fit: 'cover' as const } : {}),
                  })
                }
              >
                <RotateCcw size={10} style={{ verticalAlign: -1, marginInlineEnd: 3 }} />
                إعادة ضبط
              </button>
            </div>
            {isMediaVisual && (
              <div className="field" style={{ marginBottom: 9 }}>
                <span className="field-label">ملء الإطار</span>
                <div className="segmented">
                  <button className={clip.fit === 'cover' ? 'active' : ''} onClick={() => update({ fit: 'cover' })}>
                    تعبئة الإطار (Cover)
                  </button>
                  <button className={clip.fit === 'contain' ? 'active' : ''} onClick={() => update({ fit: 'contain' })}>
                    احتواء كامل (Contain)
                  </button>
                </div>
              </div>
            )}
            {isSticker && (
              <RangeField
                label="حجم الملصق"
                value={clip.fontSize}
                min={40}
                max={420}
                step={2}
                format={(v) => `${Math.round(v)}px`}
                onBegin={pushHistory}
                onChange={(v) => update({ fontSize: v }, true)}
              />
            )}
            <RangeField
              label="الحجم"
              value={clip.scale}
              min={0.2}
              max={3}
              step={0.01}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ scale: v }, true)}
            />
            <RangeField
              label="الموضع الأفقي"
              value={clip.x}
              min={-0.2}
              max={1.2}
              step={0.005}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ x: v }, true)}
            />
            <RangeField
              label="الموضع العمودي"
              value={clip.y}
              min={-0.2}
              max={1.2}
              step={0.005}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ y: v }, true)}
            />
            <RangeField
              label="الدوران"
              value={clip.rotation}
              min={-180}
              max={180}
              step={1}
              format={(v) => `${Math.round(v)}°`}
              onBegin={pushHistory}
              onChange={(v) => update({ rotation: v }, true)}
            />
            <RangeField
              label="الشفافية"
              value={clip.opacity}
              min={0}
              max={1}
              step={0.01}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ opacity: v }, true)}
            />
          </div>
        )}

        {/* Filters */}
        {isMediaVisual && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Wand2 size={12} /> الفلاتر والألوان
              </span>
              {filtersDirty && (
                <button
                  className="reset-link"
                  onClick={() =>
                    update({
                      filter: 'none',
                      brightness: 0,
                      contrast: 0,
                      saturation: 0,
                      temperature: 0,
                      vignette: 0,
                      blur: 0,
                    })
                  }
                >
                  <RotateCcw size={10} style={{ verticalAlign: -1, marginInlineEnd: 3 }} />
                  إعادة ضبط
                </button>
              )}
            </div>
            <div className="filter-grid">
              {FILTERS.map((f) => (
                <button
                  key={f.id}
                  className={`filter-item ${clip.filter === f.id ? 'active' : ''}`}
                  onClick={() => update({ filter: f.id })}
                  title={f.label}
                >
                  <span className="filter-swatch" style={{ background: f.swatch }} />
                  <span>{f.label}</span>
                </button>
              ))}
            </div>
            <RangeField
              label="السطوع"
              value={clip.brightness}
              min={-100}
              max={100}
              step={1}
              format={signed}
              onBegin={pushHistory}
              onChange={(v) => update({ brightness: v }, true)}
            />
            <RangeField
              label="التباين"
              value={clip.contrast}
              min={-100}
              max={100}
              step={1}
              format={signed}
              onBegin={pushHistory}
              onChange={(v) => update({ contrast: v }, true)}
            />
            <RangeField
              label="التشبّع"
              value={clip.saturation}
              min={-100}
              max={100}
              step={1}
              format={signed}
              onBegin={pushHistory}
              onChange={(v) => update({ saturation: v }, true)}
            />
            <RangeField
              label="حرارة اللون"
              value={clip.temperature}
              min={-100}
              max={100}
              step={1}
              format={signed}
              onBegin={pushHistory}
              onChange={(v) => update({ temperature: v }, true)}
            />
            <RangeField
              label="التظليل الحافّي (Vignette)"
              value={clip.vignette}
              min={0}
              max={100}
              step={1}
              format={(v) => `${Math.round(v)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ vignette: v }, true)}
            />
            <RangeField
              label="الضبابية"
              value={clip.blur}
              min={0}
              max={20}
              step={0.5}
              format={(v) => `${v}px`}
              onBegin={pushHistory}
              onChange={(v) => update({ blur: v }, true)}
            />
          </div>
        )}

        {/* Audio */}
        {hasAudio && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Volume2 size={12} /> الصوت
              </span>
            </div>
            <div className="toggle-row" style={{ marginBottom: 6 }}>
              <span>كتم صوت المقطع</span>
              <Toggle checked={clip.muted} onChange={(v) => update({ muted: v })} label="كتم الصوت" />
            </div>
            <RangeField
              label="مستوى الصوت"
              value={clip.volume}
              min={0}
              max={2}
              step={0.01}
              format={(v) => `${Math.round(v * 100)}%`}
              onBegin={pushHistory}
              onChange={(v) => update({ volume: v }, true)}
            />
            <RangeField
              label="تلاشي الدخول"
              value={clip.fadeIn}
              min={0}
              max={Math.min(5, clip.duration)}
              step={0.05}
              format={(v) => `${v.toFixed(2)} ث`}
              onBegin={pushHistory}
              onChange={(v) => update({ fadeIn: v }, true)}
            />
            <RangeField
              label="تلاشي الخروج"
              value={clip.fadeOut}
              min={0}
              max={Math.min(5, clip.duration)}
              step={0.05}
              format={(v) => `${v.toFixed(2)} ث`}
              onBegin={pushHistory}
              onChange={(v) => update({ fadeOut: v }, true)}
            />
          </div>
        )}

        {/* Animation */}
        {(isVisual || isText) && (
          <div className="insp-section">
            <div className="insp-title">
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 5 }}>
                <Sparkles size={12} /> الحركة والانتقالات
              </span>
              {(clip.animIn !== 'none' || clip.animOut !== defaultAnimOut) && (
                <button
                  className="reset-link"
                  onClick={() => update({ animIn: 'none', animOut: 'none' })}
                >
                  مسح
                </button>
              )}
            </div>
            <div className="field-row two" style={{ marginBottom: 9 }}>
              <div className="field">
                <label>حركة الدخول</label>
                <select
                  className="select-input"
                  value={clip.animIn}
                  onChange={(e) => update({ animIn: e.target.value as Clip['animIn'] })}
                >
                  {ANIMATIONS.map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.label}
                    </option>
                  ))}
                </select>
              </div>
              <div className="field">
                <label>حركة الخروج</label>
                <select
                  className="select-input"
                  value={clip.animOut}
                  onChange={(e) => update({ animOut: e.target.value as Clip['animOut'] })}
                >
                  {ANIMATIONS.map((a) => (
                    <option key={a.id} value={a.id}>
                      {a.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>
            <RangeField
              label="مدة الحركة"
              value={clip.animDur}
              min={0.1}
              max={2}
              step={0.05}
              format={(v) => `${v.toFixed(2)} ث`}
              onBegin={pushHistory}
              onChange={(v) => update({ animDur: v }, true)}
            />
          </div>
        )}
      </fieldset>

      <div className="insp-actions">
        <button
          className="btn btn-soft"
          disabled={locked}
          onClick={() => {
            const c = duplicateClip(clip.id);
            if (c) notify('تم تكرار المقطع بعد نهايته.', 'success');
          }}
        >
          <Copy size={14} />
          تكرار
        </button>
        <button
          className="btn btn-danger"
          disabled={locked}
          onClick={() => {
            deleteClip(clip.id);
            selectClip(null);
          }}
        >
          <Trash2 size={14} />
          حذف
        </button>
      </div>
    </div>
  );
}

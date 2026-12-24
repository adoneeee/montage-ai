import { useCallback, useEffect, useRef, useState, type CSSProperties, type DragEvent } from 'react';
import {
  CloudUpload,
  Film,
  Image as ImageIcon,
  Lightbulb,
  LoaderCircle,
  Music,
  Plus,
  Sparkles,
  Sticker,
  Trash2,
  Type,
  LayoutGrid,
} from 'lucide-react';
import { useEditorStore } from '../store';
import { engine } from '../lib/engine';
import { importMediaFile } from '../lib/media';
import {
  BACKGROUND_ASSETS,
  STICKERS,
  TEXT_PRESETS,
  fontCss,
  type TextPreset,
} from '../lib/constants';
import type { MediaAsset, PanelTab } from '../types';
import { formatShortTime, withAlpha } from '../lib/utils';

const TABS: { id: PanelTab; label: string; icon: typeof Film }[] = [
  { id: 'media', label: 'الوسائط', icon: LayoutGrid },
  { id: 'text', label: 'النصوص', icon: Type },
  { id: 'stickers', label: 'الملصقات', icon: Sticker },
  { id: 'backgrounds', label: 'الخلفيات', icon: ImageIcon },
];

const PRESET_PREVIEW_SIZE: Record<string, number> = {
  title: 27,
  subtitle: 17,
  caption: 15,
  neon: 25,
  minimal: 18,
  lower_third: 17,
  quote: 19,
};

const presetSampleStyle = (p: TextPreset): CSSProperties => ({
  fontFamily: fontCss(p.fontFamily ?? 'plex'),
  fontSize: PRESET_PREVIEW_SIZE[p.id] ?? 18,
  fontWeight: p.bold ? 700 : 500,
  fontStyle: p.italic ? 'italic' : 'normal',
  color: p.color ?? '#ffffff',
  background: p.bgEnabled ? withAlpha(p.bgColor ?? '#000000', p.bgOpacity ?? 0.65) : 'transparent',
  borderRadius: p.bgEnabled ? 10 : 0,
  padding: p.bgEnabled ? '4px 11px' : '2px 8px',
  textShadow: p.glow
    ? `0 0 12px ${p.color ?? '#fff'}, 0 0 22px ${p.color ?? '#fff'}`
    : p.shadow
      ? '0 2px 10px rgba(0,0,0,.7)'
      : 'none',
  letterSpacing: p.letterSpacing ? `${Math.min(5, p.letterSpacing)}px` : undefined,
});

export default function MediaPanel() {
  const tab = useEditorStore((s) => s.panelTab);
  const setTab = useEditorStore((s) => s.setPanelTab);
  const media = useEditorStore((s) => s.media);
  const clipsCount = useEditorStore((s) => s.project.clips.length);
  const addMedia = useEditorStore((s) => s.addMedia);
  const removeMedia = useEditorStore((s) => s.removeMedia);
  const addMediaToTimeline = useEditorStore((s) => s.addMediaToTimeline);
  const addTextClip = useEditorStore((s) => s.addTextClip);
  const addStickerClip = useEditorStore((s) => s.addStickerClip);
  const addBackgroundAsset = useEditorStore((s) => s.addBackgroundAsset);
  const loadDemoProject = useEditorStore((s) => s.loadDemoProject);
  const demoLoading = useEditorStore((s) => s.demoLoading);
  const notify = useEditorStore((s) => s.notify);
  const pushHistory = useEditorStore((s) => s.pushHistory);
  const selectClip = useEditorStore((s) => s.selectClip);

  const inputRef = useRef<HTMLInputElement>(null);
  const [dragOver, setDragOver] = useState(false);
  const [importing, setImporting] = useState(false);
  const [busyBg, setBusyBg] = useState<string | null>(null);

  const pickFiles = useCallback(() => inputRef.current?.click(), []);

  useEffect(() => {
    const handler = () => pickFiles();
    window.addEventListener('montage:pick-media', handler);
    return () => window.removeEventListener('montage:pick-media', handler);
  }, [pickFiles]);

  const handleFiles = useCallback(
    async (files: FileList | File[]) => {
      const list = Array.from(files);
      if (!list.length || importing) return;
      setImporting(true);
      const assets: MediaAsset[] = [];
      const errors: string[] = [];
      for (const file of list) {
        try {
          const asset = await importMediaFile(file);
          assets.push(asset);
        } catch (err) {
          errors.push(err instanceof Error ? err.message : file.name);
        }
      }
      if (assets.length) {
        addMedia(assets);
        notify(
          `تم استيراد ${assets.length} ${assets.length === 1 ? 'ملف' : 'ملفات'} إلى المكتبة. اضغط + لإضافتها إلى التايملاين.`,
          'success',
        );
      }
      if (errors.length) notify(`تعذّر استيراد ${errors.length} ملف: ${errors[0]}`, 'error');
      setImporting(false);
    },
    [addMedia, importing, notify],
  );

  const onDrop = (e: DragEvent) => {
    e.preventDefault();
    setDragOver(false);
    if (e.dataTransfer.files?.length) void handleFiles(e.dataTransfer.files);
  };

  const handleAddAsset = (asset: MediaAsset) => {
    const clip = addMediaToTimeline(asset.id, { select: true });
    if (clip) {
      engine.seek(clip.start);
      notify(`أُضيف «${asset.name}» إلى التايملاين.`, 'success');
    } else {
      notify('تعذّرت الإضافة — قد يكون المسار مقفلاً.', 'error');
    }
  };

  const handleAddAll = () => {
    if (!media.length) return;
    const st = useEditorStore.getState();
    pushHistory();
    let last = null as ReturnType<typeof addMediaToTimeline>;
    for (const asset of media) {
      const c = st.addMediaToTimeline(asset.id, { select: false, history: false });
      if (c) last = c;
    }
    if (last) {
      selectClip(last.id);
      engine.seek(last.start);
      notify('تمت إضافة كل الوسائط إلى التايملاين.', 'success');
    }
  };

  const handleRemove = (asset: MediaAsset) => {
    const used = useEditorStore.getState().project.clips.some((c) => c.mediaId === asset.id);
    if (used) {
      const ok = window.confirm(`«${asset.name}» مستخدمة في التايملاين. حذفها سيحذف مقاطعها أيضاً. هل تريد المتابعة؟`);
      if (!ok) return;
    }
    removeMedia(asset.id);
    notify('تم حذف الوسائط من المكتبة.', 'info');
  };

  const handleDemo = async () => {
    const st = useEditorStore.getState();
    if (st.media.length > 0 || st.project.clips.length > 0) {
      const ok = window.confirm('تحميل المشروع التجريبي سيستبدل المشروع الحالي ووسائطه. هل تريد المتابعة؟');
      if (!ok) return;
    }
    engine.pause();
    const ok = await loadDemoProject();
    if (ok) engine.seek(1.2);
  };

  const handleAddText = (preset: TextPreset) => {
    const st = useEditorStore.getState();
    const clip = addTextClip({
      preset: preset.id,
      text: preset.sample,
      start: st.playhead,
      duration: preset.id === 'caption' ? 2.5 : 3,
      select: true,
    });
    if (clip) engine.seek(clip.start);
  };

  const handleAddSticker = (emoji: string) => {
    const st = useEditorStore.getState();
    const clip = addStickerClip(emoji, { start: st.playhead, duration: 2.5, select: true });
    if (clip) engine.seek(clip.start);
  };

  const handleAddBackground = async (id: string) => {
    if (busyBg) return;
    setBusyBg(id);
    const st = useEditorStore.getState();
    const clip = await addBackgroundAsset(id, { start: st.playhead, duration: 4 });
    setBusyBg(null);
    if (clip) {
      engine.seek(clip.start);
      notify('أُضيفت الخلفية إلى التايملاين.', 'success');
    }
  };

  return (
    <aside className="panel media-panel">
      <input
        ref={inputRef}
        type="file"
        multiple
        accept="video/*,image/*,audio/*"
        style={{ display: 'none' }}
        onChange={(e) => {
          if (e.target.files) void handleFiles(e.target.files);
          e.target.value = '';
        }}
      />
      <div className="panel-tabs" role="tablist" aria-label="مكتبة المحتوى">
        {TABS.map((t) => {
          const Icon = t.icon;
          return (
            <button
              key={t.id}
              role="tab"
              aria-selected={tab === t.id}
              className={`panel-tab ${tab === t.id ? 'active' : ''}`}
              onClick={() => setTab(t.id)}
            >
              <Icon size={17} />
              <span>{t.label}</span>
            </button>
          );
        })}
      </div>

      <div
        className="panel-body"
        onDragOver={(e) => {
          e.preventDefault();
          if (!dragOver) setDragOver(true);
        }}
        onDragLeave={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget as Node)) setDragOver(false);
        }}
        onDrop={onDrop}
      >
        {tab === 'media' && (
          <>
            {media.length === 0 ? (
              <div className={`dropzone large ${dragOver ? 'drag-over' : ''}`}>
                <div className="dz-icon">
                  <CloudUpload size={26} />
                </div>
                <div className="dz-title">ابدأ بصناعة شيء جميل</div>
                <div className="dz-sub">
                  اسحب الفيديو والصور والصوت إلى هنا، أو استوردها من جهازك. كل المعالجة تتم داخل متصفحك.
                </div>
                <div className="dz-actions">
                  <button className="btn btn-primary" onClick={pickFiles} disabled={importing}>
                    {importing ? <LoaderCircle size={14} className="spin" /> : <Plus size={15} />}
                    {importing ? 'جارٍ الاستيراد…' : 'اختيار ملفات'}
                  </button>
                  <button className="btn btn-ghost" onClick={handleDemo} disabled={demoLoading}>
                    {demoLoading ? <LoaderCircle size={14} className="spin" /> : <Sparkles size={14} />}
                    {demoLoading ? 'جارٍ التجهيز…' : 'مشروع تجريبي'}
                  </button>
                </div>
                <div className="dz-formats">MP4 · MOV · WEBM · MP3 · WAV · JPG · PNG</div>
              </div>
            ) : (
              <>
                <div className={`dropzone ${dragOver ? 'drag-over' : ''}`}>
                  <div className="dz-icon" style={{ width: 36, height: 36, borderRadius: 11 }}>
                    <CloudUpload size={19} />
                  </div>
                  <div className="dz-title" style={{ fontSize: 12.5 }}>
                    أضف المزيد من الوسائط
                  </div>
                  <div className="dz-sub" style={{ fontSize: 10.5 }}>
                    اسحب الملفات هنا أو استوردها من جهازك
                  </div>
                  <div className="dz-actions">
                    <button className="btn btn-primary btn-sm" onClick={pickFiles} disabled={importing}>
                      {importing ? <LoaderCircle size={12} className="spin" /> : <Plus size={13} />}
                      {importing ? 'جارٍ الاستيراد…' : 'استيراد'}
                    </button>
                    {clipsCount === 0 && (
                      <button className="btn btn-ghost btn-sm" onClick={handleDemo} disabled={demoLoading}>
                        {demoLoading ? <LoaderCircle size={12} className="spin" /> : <Sparkles size={12} />}
                        مشروع تجريبي
                      </button>
                    )}
                  </div>
                </div>
                <div className="media-section-label">
                  <span>
                    مكتبة الوسائط · <b>{media.length}</b>
                  </span>
                  <button className="reset-link" onClick={handleAddAll} title="إضافة كل الوسائط إلى التايملاين">
                    إضافة الكل
                  </button>
                </div>
                <div className="media-grid">
                  {media.map((asset, idx) => (
                    <div
                      className="media-card"
                      key={asset.id}
                      style={{ animationDelay: `${Math.min(idx, 8) * 35}ms` }}
                    >
                      <div
                        className="media-thumb"
                        onDoubleClick={() => handleAddAsset(asset)}
                        title="انقر مرتين للإضافة إلى التايملاين"
                      >
                        {asset.thumb ? (
                          <img src={asset.thumb} alt={asset.name} draggable={false} />
                        ) : (
                          <div className={`media-thumb-placeholder ${asset.type === 'audio' ? 'audio' : ''}`}>
                            {asset.type === 'audio' ? <Music size={30} /> : <Film size={30} />}
                          </div>
                        )}
                        <span className="media-badge">
                          {asset.type === 'video' ? (
                            <Film size={10} />
                          ) : asset.type === 'image' ? (
                            <ImageIcon size={10} />
                          ) : (
                            <Music size={10} />
                          )}
                          {asset.type === 'video' ? 'فيديو' : asset.type === 'image' ? 'صورة' : 'صوت'}
                        </span>
                        {asset.type !== 'image' && (
                          <span className="media-dur">{formatShortTime(asset.duration)}</span>
                        )}
                        <button
                          className="media-add-btn"
                          onClick={(e) => {
                            e.stopPropagation();
                            handleAddAsset(asset);
                          }}
                          title="إضافة إلى التايملاين"
                          aria-label={`إضافة ${asset.name} إلى التايملاين`}
                        >
                          <Plus size={16} strokeWidth={2.6} />
                        </button>
                        <button
                          className="media-del-btn"
                          onClick={(e) => {
                            e.stopPropagation();
                            handleRemove(asset);
                          }}
                          title="حذف من المكتبة"
                          aria-label={`حذف ${asset.name}`}
                        >
                          <Trash2 size={12} />
                        </button>
                      </div>
                      <div className="media-info">
                        <div className="media-name" title={asset.name}>
                          {asset.name}
                        </div>
                        <div className="media-meta">
                          {asset.width > 0 && asset.height > 0 ? (
                            <span style={{ direction: 'ltr' }}>
                              {asset.width}×{asset.height}
                            </span>
                          ) : (
                            <span>ملف صوتي</span>
                          )}
                          {asset.isDemo && <span style={{ color: '#8f8ad8' }}>· تجريبي</span>}
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              </>
            )}
          </>
        )}

        {tab === 'text' && (
          <>
            <div className="tab-hint">
              <Lightbulb size={14} />
              <span>انقر على أي نمط لإضافته عند مؤشر المعاينة، ثم عدّله من لوحة الخصائص (النص، الخط، اللون، الحركة).</span>
            </div>
            <div className="text-presets">
              {TEXT_PRESETS.map((preset) => (
                <button
                  key={preset.id}
                  className={`text-preset-card tp-${preset.id}`}
                  onClick={() => handleAddText(preset)}
                  title={`إضافة ${preset.label}`}
                >
                  <span className="tp-sample" style={presetSampleStyle(preset)}>
                    {preset.sample}
                  </span>
                  <span className="tp-label">
                    <Plus size={11} />
                    {preset.label}
                  </span>
                </button>
              ))}
            </div>
          </>
        )}

        {tab === 'stickers' && (
          <>
            <div className="tab-hint">
              <Lightbulb size={14} />
              <span>ملصقات متحركة تُضاف فوق الفيديو. انقر لإضافتها عند المؤشر — مناسبة للعناوين والمزاج واللمسات السريعة.</span>
            </div>
            <div className="sticker-grid">
              {STICKERS.map((s) => (
                <button
                  key={s.emoji}
                  className="sticker-btn"
                  onClick={() => handleAddSticker(s.emoji)}
                  title={`إضافة ${s.label}`}
                  aria-label={`إضافة ملصق ${s.label}`}
                >
                  {s.emoji}
                </button>
              ))}
            </div>
          </>
        )}

        {tab === 'backgrounds' && (
          <>
            <div className="tab-hint">
              <Lightbulb size={14} />
              <span>خلفيات متدرجة جاهزة للعناوين والفواصل. انقر لإضافتها كمقطع مدته 4 ثوانٍ، ثم أضف النص فوقها.</span>
            </div>
            <div className="bg-grid">
              {BACKGROUND_ASSETS.map((b) => (
                <button
                  key={b.id}
                  className="bg-card"
                  style={{ background: `linear-gradient(${b.angle}deg, ${b.from}, ${b.to})` }}
                  onClick={() => void handleAddBackground(b.id)}
                  title={`إضافة خلفية ${b.label}`}
                >
                  <span className="bg-add">
                    {busyBg === b.id ? <LoaderCircle size={13} className="spin" /> : <Plus size={14} />}
                  </span>
                  <span>{b.label}</span>
                </button>
              ))}
            </div>
          </>
        )}
      </div>

      <div className="panel-footnote">
        <Sparkles size={12} />
        <span>كل الملفات تبقى على جهازك — لا يتم رفع أي فيديو إلى الإنترنت.</span>
      </div>
    </aside>
  );
}

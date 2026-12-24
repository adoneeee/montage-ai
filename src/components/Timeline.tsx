import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type PointerEvent as ReactPointerEvent,
  type RefObject,
} from 'react';
import {
  Copy,
  Eye,
  EyeOff,
  Film,
  Image as ImageIcon,
  Layers,
  Lock,
  LockOpen,
  Maximize,
  Music,
  Plus,
  Scissors,
  Sparkles,
  Trash2,
  Type,
  Volume2,
  VolumeX,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { useEditorStore } from '../store';
import { engine } from '../lib/engine';
import { ANIMATIONS, FONTS } from '../lib/constants';
import { projectDuration, trackCanHost } from '../lib/timeline';
import { clamp, formatTime, round } from '../lib/utils';
import type { Clip, Project, Track } from '../types';

const ROW_H = 54;
const RULER_H = 27;
const HEADER_W = 138;
const RULER_STEPS = [0.1, 0.25, 0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300];

const TRACK_COLOR: Record<Track['type'], string> = {
  video: '#0a84ff',
  text: '#bf5af2',
  audio: '#30d158',
};

const TRACK_ICON: Record<Track['type'], typeof Film> = {
  video: Film,
  text: Type,
  audio: Music,
};

const CLIP_ICON: Record<Clip['type'], typeof Film> = {
  video: Film,
  image: ImageIcon,
  text: Type,
  sticker: Sparkles,
  audio: Music,
};

const fallbackPeaks = (seed: number): number[] =>
  Array.from({ length: 72 }, (_, i) => {
    const v = Math.abs(Math.sin(i * 0.55 + seed) * 0.55 + Math.sin(i * 0.21 + seed * 2) * 0.3 + Math.sin(i * 1.3) * 0.15);
    return clamp(v, 0.12, 1);
  });

function Waveform({ peaks, seed }: { peaks?: number[]; seed: number }) {
  const data = peaks && peaks.length > 4 ? peaks : fallbackPeaks(seed);
  const bars = 84;
  return (
    <svg className="clip-wave" viewBox="0 0 200 100" preserveAspectRatio="none" aria-hidden="true">
      {Array.from({ length: bars }, (_, i) => {
        const p = data[Math.min(data.length - 1, Math.floor((i / bars) * data.length))] ?? 0.3;
        const h = Math.max(6, p * 82);
        return (
          <rect
            key={i}
            x={i * (200 / bars) + 0.7}
            y={50 - h / 2}
            width={Math.max(0.9, (200 / bars) * 0.52)}
            height={h}
            rx={0.8}
            fill="rgba(255,255,255,0.6)"
          />
        );
      })}
    </svg>
  );
}

interface ClipViewProps {
  clip: Clip;
  selected: boolean;
  dragging: boolean;
  zoom: number;
  thumb?: string;
  peaks?: number[];
  onPointerDown: (e: ReactPointerEvent<HTMLDivElement>, clip: Clip) => void;
  onTrimPointerDown: (e: ReactPointerEvent<HTMLDivElement>, clip: Clip, edge: 'start' | 'end') => void;
}

function ClipView({ clip, selected, dragging, zoom, thumb, peaks, onPointerDown, onTrimPointerDown }: ClipViewProps) {
  const left = clip.start * zoom;
  const width = Math.max(10, clip.duration * zoom);
  const Icon = CLIP_ICON[clip.type];
  const hasAnim = clip.animIn !== 'none' || clip.animOut !== 'none';
  const label =
    clip.type === 'text'
      ? clip.text.replace(/\s+/g, ' ').trim() || clip.name
      : clip.type === 'sticker'
        ? `ملصق ${clip.text}`
        : clip.name;
  return (
    <div
      className={`tl-clip type-${clip.type} ${selected ? 'selected' : ''} ${dragging ? 'dragging' : ''}`}
      style={{ left, width }}
      data-clip-id={clip.id}
      onPointerDown={(e) => onPointerDown(e, clip)}
      title={`${clip.name} · ${formatTime(clip.start)} → ${formatTime(clip.start + clip.duration)}`}
    >
      {(clip.type === 'video' || clip.type === 'image') && thumb && (
        <img className="clip-thumb" src={thumb} alt="" draggable={false} />
      )}
      {(clip.type === 'video' || clip.type === 'image') && !thumb && (
        <div className="clip-thumb-fallback">
          <Icon size={17} />
        </div>
      )}
      {clip.type === 'audio' && <Waveform peaks={peaks} seed={clip.start + clip.duration} />}
      {clip.type !== 'audio' && <div className="clip-shade" />}
      {clip.type === 'sticker' && <span className="clip-emoji">{clip.text}</span>}
      {clip.type === 'video' && (
        <span className="clip-type-glyph">
          <Film size={11} />
        </span>
      )}
      <div className="clip-label">
        {clip.type !== 'sticker' && <Icon size={11} />}
        <span>{label}</span>
      </div>
      {hasAnim && (
        <span className="clip-anim-badge" title="يحتوي حركة دخول/خروج">
          <Sparkles size={9} />
        </span>
      )}
      <div className="clip-handle left" onPointerDown={(e) => onTrimPointerDown(e, clip, 'start')} title="اسحب لقص البداية" />
      <div className="clip-handle right" onPointerDown={(e) => onTrimPointerDown(e, clip, 'end')} title="اسحب لقص النهاية" />
    </div>
  );
}

function PlayheadLine({ scrollRef }: { scrollRef: RefObject<HTMLDivElement | null> }) {
  const playhead = useEditorStore((s) => s.playhead);
  const zoom = useEditorStore((s) => s.zoom);
  const isPlaying = useEditorStore((s) => s.isPlaying);
  useEffect(() => {
    if (!isPlaying) return;
    const el = scrollRef.current;
    if (!el) return;
    const x = playhead * zoom;
    if (x > el.scrollLeft + el.clientWidth - 70) {
      el.scrollLeft = Math.max(0, x - el.clientWidth * 0.35);
    } else if (x < el.scrollLeft) {
      el.scrollLeft = Math.max(0, x - 50);
    }
  }, [playhead, zoom, isPlaying, scrollRef]);
  return <div className="tl-playhead" style={{ left: playhead * zoom }} />;
}

function RulerCap() {
  const playhead = useEditorStore((s) => s.playhead);
  const zoom = useEditorStore((s) => s.zoom);
  return <div className="tl-ruler-cap" style={{ left: playhead * zoom }} />;
}

export default function Timeline() {
  const project = useEditorStore((s) => s.project);
  const media = useEditorStore((s) => s.media);
  const zoom = useEditorStore((s) => s.zoom);
  const selectedClipId = useEditorStore((s) => s.selectedClipId);
  const setZoom = useEditorStore((s) => s.setZoom);
  const selectClip = useEditorStore((s) => s.selectClip);
  const splitClipAt = useEditorStore((s) => s.splitClipAt);
  const duplicateClip = useEditorStore((s) => s.duplicateClip);
  const deleteSelected = useEditorStore((s) => s.deleteSelected);
  const updateTrack = useEditorStore((s) => s.updateTrack);
  const addTrack = useEditorStore((s) => s.addTrack);
  const pushHistory = useEditorStore((s) => s.pushHistory);
  const notify = useEditorStore((s) => s.notify);

  const scrollRef = useRef<HTMLDivElement>(null);
  const rulerClipRef = useRef<HTMLDivElement>(null);
  const addMenuRef = useRef<HTMLDivElement>(null);
  const [scrollLeft, setScrollLeft] = useState(0);
  const [viewportW, setViewportW] = useState(900);
  const [dragClipId, setDragClipId] = useState<string | null>(null);
  const [addMenuOpen, setAddMenuOpen] = useState(false);

  const duration = projectDuration(project);
  const contentWidth = Math.max(viewportW, 60 + Math.max(duration, 4) * zoom + 220);
  const mediaMap = useMemo(() => new Map(media.map((m) => [m.id, m])), [media]);

  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    const measure = () => setViewportW(el.clientWidth);
    measure();
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  useEffect(() => {
    if (!addMenuOpen) return;
    const handler = (e: PointerEvent) => {
      if (!addMenuRef.current?.contains(e.target as Node)) setAddMenuOpen(false);
    };
    document.addEventListener('pointerdown', handler);
    return () => document.removeEventListener('pointerdown', handler);
  }, [addMenuOpen]);

  const majorStep = useMemo(() => RULER_STEPS.find((s) => s * zoom >= 62) ?? 300, [zoom]);
  const minorStep = majorStep / 5;
  const tickCount = Math.ceil(contentWidth / zoom / minorStep);
  const ticks = useMemo(() => {
    const arr: { x: number; major: boolean; label: string }[] = [];
    for (let i = 0; i <= tickCount; i++) {
      const t = i * minorStep;
      const major = i % 5 === 0;
      arr.push({
        x: t * zoom,
        major,
        label: major ? (majorStep < 1 ? `${t.toFixed(1)}s` : formatTime(t, false)) : '',
      });
    }
    return arr;
  }, [tickCount, minorStep, majorStep, zoom]);

  const timeFromClientX = useCallback(
    (clientX: number): number => {
      const el = scrollRef.current;
      if (!el) return 0;
      const rect = el.getBoundingClientRect();
      const x = clientX - rect.left + el.scrollLeft;
      return clamp(x / zoom, 0, Math.max(0, projectDuration(useEditorStore.getState().project)));
    },
    [zoom],
  );

  const snapTime = useCallback(
    (
      desired: number,
      clipDuration: number,
      excludeId: string,
      currentProject: Project,
    ): number => {
      const threshold = 8 / zoom;
      const edges: number[] = [0, useEditorStore.getState().playhead];
      for (const c of currentProject.clips) {
        if (c.id === excludeId) continue;
        edges.push(c.start, c.start + c.duration);
      }
      let best = desired;
      let bestDiff = threshold;
      for (const edge of edges) {
        const dStart = Math.abs(desired - edge);
        if (dStart < bestDiff) {
          bestDiff = dStart;
          best = edge;
        }
        const dEnd = Math.abs(desired + clipDuration - edge);
        if (dEnd < bestDiff) {
          bestDiff = dEnd;
          best = edge - clipDuration;
        }
      }
      return Math.max(0, round(best, 3));
    },
    [zoom],
  );

  const handleClipPointerDown = useCallback(
    (e: ReactPointerEvent<HTMLDivElement>, clip: Clip) => {
      if (e.button !== 0) return;
      e.stopPropagation();
      selectClip(clip.id);
      const st0 = useEditorStore.getState();
      const track = st0.project.tracks.find((t) => t.id === clip.trackId);
      if (track?.locked) {
        notify('هذا المسار مقفل. افتح القفل من رأس المسار لتحريك المقاطع.', 'info');
        return;
      }
      const startX = e.clientX;
      let baseStart = clip.start;
      let baseX = e.clientX;
      const clipId = clip.id;
      const clipDur = clip.duration;
      let moved = false;
      let pushed = false;
      setDragClipId(clipId);
      const tryMagneticReorder = (st: ReturnType<typeof useEditorStore.getState>, trackId: string, desired: number): number | null => {
        const track = st.project.tracks.find((t) => t.id === trackId);
        if (!track || track.locked) return null;
        const trackClips = st.project.clips
          .filter((c) => c.trackId === trackId)
          .sort((a, b) => a.start - b.start);
        if (trackClips.length < 2) return null;
        // Only packed tracks reorder magnetically; gapped tracks use nearest free slot.
        let cursor = 0;
        for (const c of trackClips) {
          if (Math.abs(c.start - cursor) > 0.02) return null;
          cursor += c.duration;
        }
        const others = trackClips.filter((c) => c.id !== clipId);
        const center = desired + clipDur / 2;
        let idx = others.findIndex((c) => center < c.start + c.duration / 2);
        if (idx < 0) idx = others.length;
        const newOrder = [
          ...others.slice(0, idx).map((c) => c.id),
          clipId,
          ...others.slice(idx).map((c) => c.id),
        ];
        const oldOrder = trackClips.map((c) => c.id);
        if (newOrder.join('|') === oldOrder.join('|')) return null;
        const ok = st.reorderTrack(trackId, newOrder, { history: false });
        if (!ok) return null;
        return useEditorStore.getState().project.clips.find((c) => c.id === clipId)?.start ?? null;
      };
      const onMove = (ev: PointerEvent) => {
        if (!moved && Math.abs(ev.clientX - startX) < 3) return;
        if (!moved) {
          moved = true;
          if (!pushed) {
            pushHistory();
            pushed = true;
          }
        }
        const st = useEditorStore.getState();
        const cur = st.project.clips.find((c) => c.id === clipId);
        if (!cur) return;
        let targetTrackId = cur.trackId;
        const el = document.elementFromPoint(ev.clientX, ev.clientY);
        const rowEl = el?.closest('[data-track-id]') as HTMLElement | null;
        if (rowEl?.dataset.trackId) {
          const target = st.project.tracks.find((t) => t.id === rowEl.dataset.trackId);
          if (target && !target.locked && trackCanHost(target.type, cur.type)) targetTrackId = target.id;
        }
        const raw = Math.max(0, baseStart + (ev.clientX - baseX) / zoom);
        if (targetTrackId === cur.trackId) {
          const newStart = tryMagneticReorder(st, targetTrackId, raw);
          if (newStart !== null) {
            baseStart = newStart;
            baseX = ev.clientX;
            return;
          }
        }
        const desired = snapTime(raw, clipDur, clipId, st.project);
        st.moveClip(clipId, desired, targetTrackId, { history: false });
      };
      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        window.removeEventListener('pointercancel', onUp);
        setDragClipId(null);
      };
      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
      window.addEventListener('pointercancel', onUp);
    },
    [notify, pushHistory, selectClip, snapTime, zoom],
  );

  const handleTrimPointerDown = useCallback(
    (e: ReactPointerEvent<HTMLDivElement>, clip: Clip, edge: 'start' | 'end') => {
      if (e.button !== 0) return;
      e.stopPropagation();
      e.preventDefault();
      selectClip(clip.id);
      const st0 = useEditorStore.getState();
      const track = st0.project.tracks.find((t) => t.id === clip.trackId);
      if (track?.locked) {
        notify('هذا المسار مقفل.', 'info');
        return;
      }
      const startX = e.clientX;
      const origEdge = edge === 'start' ? clip.start : clip.start + clip.duration;
      const clipId = clip.id;
      let moved = false;
      let pushed = false;
      setDragClipId(clipId);
      const onMove = (ev: PointerEvent) => {
        const dx = ev.clientX - startX;
        if (!moved && Math.abs(dx) < 2) return;
        if (!moved) {
          moved = true;
          if (!pushed) {
            pushHistory();
            pushed = true;
          }
        }
        const st = useEditorStore.getState();
        const cur = st.project.clips.find((c) => c.id === clipId);
        if (!cur) return;
        let newTime = origEdge + dx / zoom;
        const threshold = 7 / zoom;
        let best = newTime;
        let bestDiff = threshold;
        const edges = [0, st.playhead];
        for (const c of st.project.clips) {
          if (c.id === clipId) continue;
          edges.push(c.start, c.start + c.duration);
        }
        for (const edgeT of edges) {
          const diff = Math.abs(newTime - edgeT);
          if (diff < bestDiff) {
            bestDiff = diff;
            best = edgeT;
          }
        }
        newTime = best;
        st.trimClip(clipId, edge, newTime, { history: false });
      };
      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        window.removeEventListener('pointercancel', onUp);
        setDragClipId(null);
      };
      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
      window.addEventListener('pointercancel', onUp);
    },
    [notify, pushHistory, selectClip, zoom],
  );

  const handleRulerPointerDown = (e: ReactPointerEvent<HTMLDivElement>) => {
    const el = rulerClipRef.current;
    if (!el) return;
    e.preventDefault();
    const rect = el.getBoundingClientRect();
    const baseScroll = scrollRef.current?.scrollLeft ?? 0;
    const dur = projectDuration(useEditorStore.getState().project);
    const seekAt = (clientX: number) => {
      const t = clamp((clientX - rect.left + baseScroll) / zoom, 0, Math.max(0, dur));
      engine.seek(t);
    };
    seekAt(e.clientX);
    const onMove = (ev: PointerEvent) => seekAt(ev.clientX);
    const onUp = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      window.removeEventListener('pointercancel', onUp);
    };
    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    window.addEventListener('pointercancel', onUp);
  };

  const handleRowPointerDown = (e: ReactPointerEvent<HTMLDivElement>, track: Track) => {
    if (e.button !== 0) return;
    if ((e.target as HTMLElement).closest('.tl-clip')) return;
    selectClip(null);
    const t = timeFromClientX(e.clientX);
    engine.seek(t);
    void track;
  };

  const handleSplit = () => {
    const st = useEditorStore.getState();
    const selected = st.selectedClipId;
    const selClip = selected ? st.project.clips.find((c) => c.id === selected) : null;
    const t = st.playhead;
    const spansSelected = selClip && t > selClip.start + 0.1 - 0.001 && t < selClip.start + selClip.duration - 0.1 + 0.001;
    const ids = splitClipAt(t, spansSelected ? selected : null);
    if (!ids.length) {
      notify('ضع مؤشر المعاينة داخل مقطع (وليس عند طرفه) ثم اضغط تقسيم.', 'info');
    } else {
      notify(ids.length === 1 ? 'تم تقسيم المقطع إلى جزأين.' : `تم تقسيم ${ids.length} مقاطع عند المؤشر.`, 'success');
    }
  };

  const handleDuplicate = () => {
    const st = useEditorStore.getState();
    if (!st.selectedClipId) {
      notify('حدد مقطعاً أولاً لتكراره.', 'info');
      return;
    }
    const c = duplicateClip(st.selectedClipId);
    if (c) notify('تم تكرار المقطع بعد نهايته.', 'success');
    else notify('تعذّر التكرار — قد يكون المسار مقفلاً.', 'error');
  };

  const handleZoomFit = () => {
    const vw = scrollRef.current?.clientWidth ?? 800;
    const target = clamp((vw - 56) / Math.max(duration, 5), 16, 320);
    setZoom(target);
    if (scrollRef.current) scrollRef.current.scrollLeft = 0;
    setScrollLeft(0);
  };

  const handleAddTrack = (type: Track['type']) => {
    const t = addTrack(type);
    setAddMenuOpen(false);
    if (t) notify(`تم إنشاء مسار «${t.name}».`, 'success');
  };

  const stepZoom = (dir: 1 | -1) => {
    const next = dir > 0 ? zoom * 1.25 : zoom / 1.25;
    setZoom(clamp(next, 16, 320));
  };

  return (
    <section className="timeline-panel">
      <div className="timeline-toolbar">
        <div className="tl-title">
          <Layers size={15} />
          التايملاين
          <span className="tl-dur-chip">{formatTime(duration)}</span>
        </div>
        <div className="tl-toolbar-spacer" />
        <div className="tl-tool-group">
          <button className="tl-tool-btn" onClick={handleSplit} title="تقسيم المقطع عند المؤشر (S)">
            <Scissors size={14} />
            <span>تقسيم</span>
          </button>
          <button className="tl-tool-btn" onClick={handleDuplicate} title="تكرار المقطع المحدد (Ctrl+D)">
            <Copy size={14} />
            <span>تكرار</span>
          </button>
          <button className="tl-tool-btn danger" onClick={() => deleteSelected()} title="حذف المقطع المحدد (Delete)">
            <Trash2 size={14} />
            <span>حذف</span>
          </button>
        </div>
        <div className="tl-tool-group" ref={addMenuRef}>
          <button className="tl-tool-btn" onClick={() => setAddMenuOpen((v) => !v)} title="إضافة مسار جديد">
            <Plus size={14} />
            <span>مسار</span>
          </button>
          {addMenuOpen && (
            <div className="tl-add-menu">
              <button onClick={() => handleAddTrack('video')}>
                <Film size={14} /> مسار فيديو إضافي
              </button>
              <button onClick={() => handleAddTrack('text')}>
                <Type size={14} /> مسار نصوص
              </button>
              <button onClick={() => handleAddTrack('audio')}>
                <Music size={14} /> مسار صوت
              </button>
            </div>
          )}
        </div>
        <div className="tl-tool-group tl-zoom">
          <button className="tl-tool-btn" onClick={() => stepZoom(-1)} title="تصغير التايملاين" aria-label="تصغير">
            <ZoomOut size={14} />
          </button>
          <input
            className="range"
            type="range"
            min={16}
            max={320}
            step={1}
            value={zoom}
            style={{ '--fill': `${((zoom - 16) / (320 - 16)) * 100}%` } as CSSProperties}
            onChange={(e) => setZoom(Number(e.target.value))}
            aria-label="تكبير التايملاين"
          />
          <button className="tl-tool-btn" onClick={() => stepZoom(1)} title="تكبير التايملاين" aria-label="تكبير">
            <ZoomIn size={14} />
          </button>
          <button className="tl-tool-btn" onClick={handleZoomFit} title="ملاءمة المشروع في العرض" aria-label="ملاءمة">
            <Maximize size={14} />
          </button>
        </div>
      </div>

      <div className="timeline-body">
        <div className="tl-ruler-row">
          <div className="tl-corner" style={{ width: HEADER_W, flexBasis: HEADER_W }}>
            <Layers size={11} />
            المسارات
          </div>
          <div className="tl-ruler-clip" ref={rulerClipRef} onPointerDown={handleRulerPointerDown}>
            <div
              className="tl-ruler-inner"
              style={{ width: contentWidth, transform: `translateX(${-scrollLeft}px)` }}
            >
              <svg className="tl-ruler-svg" width={contentWidth} height={RULER_H} aria-hidden="true">
                {ticks.map((t, i) => (
                  <g key={i}>
                    <line
                      x1={t.x}
                      x2={t.x}
                      y1={t.major ? 16 : 21}
                      y2={RULER_H}
                      stroke={t.major ? 'rgba(255,255,255,0.3)' : 'rgba(255,255,255,0.13)'}
                      strokeWidth={1}
                    />
                    {t.major && (
                      <text
                        x={t.x + 5}
                        y={11}
                        fill="rgba(255,255,255,0.5)"
                        fontSize={9}
                        fontWeight={500}
                        style={{ direction: 'ltr', fontVariantNumeric: 'tabular-nums' }}
                      >
                        {t.label}
                      </text>
                    )}
                  </g>
                ))}
              </svg>
              <RulerCap />
            </div>
          </div>
        </div>

        <div className="tl-tracks-viewport">
          <div className="tl-headers" style={{ width: HEADER_W, flexBasis: HEADER_W }}>
            {project.tracks.map((track) => {
              const Icon = TRACK_ICON[track.type];
              const count = project.clips.filter((c) => c.trackId === track.id).length;
              return (
                <div
                  className="tl-header"
                  key={track.id}
                  style={{ '--track-color': TRACK_COLOR[track.type] } as CSSProperties}
                  title={track.name}
                >
                  <span className="tl-head-icon">
                    <Icon size={14} />
                  </span>
                  <div className="tl-head-info">
                    <div className="tl-head-name">{track.name}</div>
                    <div className="tl-head-count">
                      {count === 0 ? 'فارغ' : `${count} ${count === 1 ? 'مقطع' : 'مقاطع'}`}
                    </div>
                  </div>
                  <div className="tl-head-btns">
                    {track.type !== 'text' && (
                      <button
                        className={`tl-head-btn ${track.muted ? 'on' : ''}`}
                        onClick={() => updateTrack(track.id, { muted: !track.muted })}
                        title={track.muted ? 'إلغاء كتم المسار' : 'كتم صوت المسار'}
                        aria-label="كتم المسار"
                      >
                        {track.muted ? <VolumeX size={12} /> : <Volume2 size={12} />}
                      </button>
                    )}
                    {track.type !== 'audio' && (
                      <button
                        className={`tl-head-btn ${track.hidden ? 'on' : ''}`}
                        onClick={() => updateTrack(track.id, { hidden: !track.hidden })}
                        title={track.hidden ? 'إظهار المسار في المعاينة' : 'إخفاء المسار من المعاينة'}
                        aria-label="إخفاء المسار"
                      >
                        {track.hidden ? <EyeOff size={12} /> : <Eye size={12} />}
                      </button>
                    )}
                    <button
                      className={`tl-head-btn ${track.locked ? 'lock-on' : ''}`}
                      onClick={() => updateTrack(track.id, { locked: !track.locked })}
                      title={track.locked ? 'فتح قفل المسار' : 'قفل المسار'}
                      aria-label="قفل المسار"
                    >
                      {track.locked ? <Lock size={12} /> : <LockOpen size={12} />}
                    </button>
                  </div>
                </div>
              );
            })}
          </div>

          <div
            className="tl-scroll"
            ref={scrollRef}
            onScroll={(e) => setScrollLeft(e.currentTarget.scrollLeft)}
          >
            <div className="tl-content" style={{ width: contentWidth }}>
              {project.tracks.map((track) => {
                const clips = project.clips
                  .filter((c) => c.trackId === track.id)
                  .sort((a, b) => a.start - b.start);
                return (
                  <div
                    className={`tl-row ${track.locked ? 'locked' : ''}`}
                    key={track.id}
                    data-track-id={track.id}
                    data-track-type={track.type}
                    onPointerDown={(e) => handleRowPointerDown(e, track)}
                  >
                    {clips.length === 0 && (
                      <span className="tl-row-empty-hint">
                        {track.type === 'text'
                          ? 'أضف نصاً من تبويب النصوص'
                          : track.type === 'audio'
                            ? 'أضف موسيقى أو تسجيلاً صوتياً'
                            : 'أضف مقاطع فيديو أو صوراً'}
                      </span>
                    )}
                    {clips.map((clip) => {
                      const asset = clip.mediaId ? mediaMap.get(clip.mediaId) : undefined;
                      return (
                        <ClipView
                          key={clip.id}
                          clip={clip}
                          selected={clip.id === selectedClipId}
                          dragging={dragClipId === clip.id}
                          zoom={zoom}
                          thumb={asset?.thumb}
                          peaks={asset?.peaks}
                          onPointerDown={handleClipPointerDown}
                          onTrimPointerDown={handleTrimPointerDown}
                        />
                      );
                    })}
                  </div>
                );
              })}
              <PlayheadLine scrollRef={scrollRef} />
            </div>
          </div>
        </div>

        {project.clips.length === 0 && (
          <div className="tl-empty-overlay">
            <div className="tl-empty-card">
              <Sparkles size={15} />
              <span>
                <b>التايملاين فارغ</b> — أضف مقاطع من المكتبة، أو اطلب من المساعد الذكي تجهيز المونتاج.
              </span>
            </div>
          </div>
        )}
      </div>
    </section>
  );
}

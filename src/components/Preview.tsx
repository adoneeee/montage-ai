import { useEffect, useMemo, useRef, useState } from 'react';
import { CloudUpload, LoaderCircle, Pause, Play, SkipBack, Sparkles, MonitorPlay } from 'lucide-react';
import { useEditorStore } from '../store';
import { engine } from '../lib/engine';
import { ASPECTS } from '../lib/constants';
import { formatTime } from '../lib/utils';

function Timecode({ duration }: { duration: number }) {
  const playhead = useEditorStore((s) => s.playhead);
  return (
    <div className="timecode">
      <span>{formatTime(playhead)}</span>
      <span className="sep">/</span>
      <span className="total">{formatTime(duration)}</span>
    </div>
  );
}

export default function Preview() {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const stageRef = useRef<HTMLDivElement>(null);
  const isPlaying = useEditorStore((s) => s.isPlaying);
  const project = useEditorStore((s) => s.project);
  const clipsCount = useEditorStore((s) => s.project.clips.length);
  const demoLoading = useEditorStore((s) => s.demoLoading);
  const loadDemoProject = useEditorStore((s) => s.loadDemoProject);
  const [stage, setStage] = useState({ w: 720, h: 420 });

  const duration = useMemo(
    () => project.clips.reduce((m, c) => Math.max(m, c.start + c.duration), 0),
    [project.clips],
  );

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    engine.attach(canvas);
    return () => engine.detach(canvas);
  }, []);

  useEffect(() => {
    const el = stageRef.current;
    if (!el) return;
    const measure = () => {
      const rect = el.getBoundingClientRect();
      setStage({ w: rect.width, h: rect.height });
    };
    measure();
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const info = ASPECTS[project.aspect] ?? ASPECTS['16:9'];
  const ratio = info.ratio;
  const maxW = Math.max(120, stage.w - 36);
  const maxH = Math.max(100, stage.h - 20);
  let boxW = maxW;
  let boxH = boxW / ratio;
  if (boxH > maxH) {
    boxH = maxH;
    boxW = boxH * ratio;
  }
  boxW = Math.max(80, Math.floor(boxW));
  boxH = Math.max(80, Math.floor(boxH));

  const empty = clipsCount === 0;

  const handleDemo = async () => {
    engine.pause();
    const ok = await loadDemoProject();
    if (ok) engine.seek(1.2);
  };

  return (
    <main className={`panel preview-panel ${isPlaying ? 'playing' : ''}`}>
      <div className="preview-head">
        <span className="preview-head-title">
          <MonitorPlay size={14} />
          المعاينة الحية
        </span>
        <div className="preview-head-badges">
          <span className="preview-badge">
            <i
              style={{
                width: 6,
                height: 6,
                borderRadius: '50%',
                background: isPlaying ? '#30d158' : '#6e6e78',
                boxShadow: isPlaying ? '0 0 8px rgba(48,209,88,.8)' : 'none',
              }}
            />
            {isPlaying ? 'قيد التشغيل' : 'جاهز'}
          </span>
          <span className="preview-badge">{info.id}</span>
          <span className="preview-badge" dir="ltr" style={{ unicodeBidi: 'isolate' }}>{info.preview[0]}×{info.preview[1]}</span>
        </div>
      </div>

      <div className="preview-stage" ref={stageRef}>
        <div className="preview-stage-inner">
          <div
            className="stage-canvas-wrap"
            style={{ width: boxW, height: boxH, aspectRatio: `${info.ratio}` }}
          >
            <canvas
              ref={canvasRef}
              className="preview-canvas"
              width={info.preview[0]}
              height={info.preview[1]}
              style={{ width: '100%', height: '100%' }}
            />
          </div>
        </div>

        {empty && (
          <div className="preview-empty">
            <div className="preview-empty-card">
              <div className="preview-empty-orb">
                <Sparkles size={26} />
              </div>
              <h2>استوديو المونتاج الذكي</h2>
              <p>
                استورد مقاطعك أو ابدأ بمشروع تجريبي جاهز، ثم اطلب من المساعد الذكي صناعة المونتاج بالكامل — هو يتحكم
                بالتايملاين والفيديو والصوت والنصوص.
              </p>
              <div className="preview-empty-actions">
                <button
                  className="btn btn-primary btn-lg btn-block"
                  onClick={() => window.dispatchEvent(new CustomEvent('montage:pick-media'))}
                  disabled={demoLoading}
                >
                  <CloudUpload size={17} />
                  استيراد وسائط
                </button>
                <button className="btn btn-ghost btn-lg btn-block" onClick={handleDemo} disabled={demoLoading}>
                  {demoLoading ? <LoaderCircle size={16} className="spin" /> : <Sparkles size={16} />}
                  {demoLoading ? 'جارٍ تجهيز المشروع…' : 'تجربة مشروع جاهز'}
                </button>
              </div>
            </div>
          </div>
        )}
      </div>

      <div className="preview-controls">
        <button
          className="icon-btn"
          onClick={() => engine.seek(0)}
          disabled={empty}
          title="العودة إلى البداية"
          aria-label="العودة إلى البداية"
        >
          <SkipBack size={16} />
        </button>
        <button
          className={`play-btn ${isPlaying ? 'playing' : ''}`}
          onClick={() => engine.toggle()}
          disabled={empty}
          title={isPlaying ? 'إيقاف مؤقت (Space)' : 'تشغيل (Space)'}
          aria-label={isPlaying ? 'إيقاف مؤقت' : 'تشغيل'}
        >
          {isPlaying ? <Pause size={18} fill="currentColor" /> : <Play size={18} fill="currentColor" style={{ marginLeft: -1 }} />}
        </button>
        <Timecode duration={duration} />
        <div className="preview-controls-spacer" />
        <div className="preview-shortcuts">
          <span className="kbd">Space</span> تشغيل
          <span style={{ opacity: 0.35 }}>·</span>
          <span className="kbd">S</span> تقسيم
          <span style={{ opacity: 0.35 }}>·</span>
          <span className="kbd">Del</span> حذف
        </div>
      </div>
    </main>
  );
}

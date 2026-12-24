import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Check,
  CircleAlert,
  Download,
  Film,
  LoaderCircle,
  Plus,
  Sparkles,
  X,
} from 'lucide-react';
import { useEditorStore } from '../store';
import { engine, getSupportedFormats, type SupportedFormat } from '../lib/engine';
import { ASPECTS } from '../lib/constants';
import { importMediaFile } from '../lib/media';
import { isAndroidApp, saveBlobToAndroid } from '../lib/android';
import { formatTime, isAbortError, sanitizeFilename, triggerDownload } from '../lib/utils';
import type { ExportOptions, ExportResult } from '../types';

type Status = 'idle' | 'exporting' | 'done' | 'error';

const BITRATES: Record<'720' | '1080', Record<30 | 60, number>> = {
  '720': { 30: 6_000_000, 60: 8_000_000 },
  '1080': { 30: 10_000_000, 60: 14_000_000 },
};

export default function ExportModal() {
  const project = useEditorStore((s) => s.project);
  const setExportOpen = useEditorStore((s) => s.setExportOpen);
  const addMedia = useEditorStore((s) => s.addMedia);
  const notify = useEditorStore((s) => s.notify);

  const duration = useMemo(
    () => project.clips.reduce((m, c) => Math.max(m, c.start + c.duration), 0),
    [project.clips],
  );
  const info = ASPECTS[project.aspect] ?? ASPECTS['16:9'];
  const formats = useMemo<SupportedFormat[]>(() => {
    const all = getSupportedFormats();
    const mp4 = all.find((f) => f.format === 'mp4');
    const webm = all.find((f) => f.format === 'webm');
    return [mp4, webm].filter(Boolean) as SupportedFormat[];
  }, []);
  const [formatMime, setFormatMime] = useState<string>(formats[0]?.mimeType ?? '');
  const [quality, setQuality] = useState<'720' | '1080'>('1080');
  const [fps, setFps] = useState<30 | 60>(project.fps === 60 ? 60 : 30);
  const [fileName, setFileName] = useState(project.name || 'montage');
  const [status, setStatus] = useState<Status>('idle');
  const [progress, setProgress] = useState(0);
  const [result, setResult] = useState<ExportResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [added, setAdded] = useState(false);
  const [adding, setAdding] = useState(false);
  const abortRef = useRef<AbortController | null>(null);
  const resultRef = useRef<ExportResult | null>(null);
  const addedRef = useRef(false);

  resultRef.current = result;
  addedRef.current = added;

  const selectedFormat = formats.find((f) => f.mimeType === formatMime) ?? formats[0];
  const [w, h] = info.export[quality];
  const bitrate = BITRATES[quality][fps];
  const exporting = status === 'exporting';

  const cleanupResult = () => {
    if (resultRef.current && !addedRef.current) {
      URL.revokeObjectURL(resultRef.current.url);
    }
  };

  const close = () => {
    if (abortRef.current) abortRef.current.abort();
    cleanupResult();
    setExportOpen(false);
  };

  useEffect(() => {
    return () => {
      if (abortRef.current) abortRef.current.abort();
      if (resultRef.current && !addedRef.current) URL.revokeObjectURL(resultRef.current.url);
    };
  }, []);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !exporting) close();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  const startExport = async () => {
    if (exporting || !selectedFormat) return;
    if (resultRef.current && !addedRef.current) URL.revokeObjectURL(resultRef.current.url);
    setResult(null);
    setError(null);
    setAdded(false);
    setProgress(0);
    setStatus('exporting');
    const controller = new AbortController();
    abortRef.current = controller;
    const opts: ExportOptions = {
      width: w,
      height: h,
      fps,
      mimeType: selectedFormat.mimeType,
      bitrate,
      qualityLabel: `${quality}p`,
      format: selectedFormat.format,
    };
    try {
      const res = await engine.exportVideo(opts, (p) => setProgress(p), controller.signal);
      setResult(res);
      setStatus('done');
      setProgress(1);
    } catch (err) {
      if (isAbortError(err)) {
        setStatus('idle');
        setProgress(0);
        notify('تم إلغاء التصدير.', 'info');
      } else {
        setStatus('error');
        setError(err instanceof Error ? err.message : 'تعذّر تصدير الفيديو. جرّب صيغة أخرى أو دقة أقل.');
      }
    } finally {
      abortRef.current = null;
    }
  };

  const handleDownload = async () => {
    if (!result) return;
    const name = `${sanitizeFilename(fileName)}.${result.format}`;
    if (isAndroidApp()) {
      notify('جارٍ حفظ الفيديو في مجلد التنزيلات…', 'info');
      const saved = await saveBlobToAndroid(result.blob, name);
      notify(saved.message, saved.ok ? 'success' : 'error');
      return;
    }
    triggerDownload(result.url, name);
    notify('بدأ تحميل الفيديو.', 'success');
  };

  const handleAddToLibrary = async () => {
    if (!result || added || adding) return;
    setAdding(true);
    try {
      const name = `${sanitizeFilename(fileName)}.${result.format}`;
      const file = new File([result.blob], name, { type: result.blob.type || 'video/mp4' });
      const asset = await importMediaFile(file);
      addMedia([asset]);
      setAdded(true);
      notify('تمت إضافة الفيديو المُصدَّر إلى مكتبة الوسائط.', 'success');
    } catch {
      notify('تعذّرت إضافة الفيديو إلى المكتبة.', 'error');
    } finally {
      setAdding(false);
    }
  };

  return (
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget && !exporting) close();
      }}
    >
      <div className="modal narrow" role="dialog" aria-modal="true" aria-label="تصدير الفيديو">
        <div className="modal-head">
          <div className="modal-head-icon">
            <Film size={19} />
          </div>
          <div className="modal-head-info">
            <h2>تصدير الفيديو</h2>
            <p>احفظ مشروعك كملف فيديو جاهز للمشاركة — تتم العملية بالكامل داخل متصفحك.</p>
          </div>
          <button className="modal-close" onClick={close} aria-label="إغلاق">
            <X size={16} />
          </button>
        </div>

        {status === 'done' && result ? (
          <div className="export-result">
            <div className="export-result-icon">
              <Check size={27} strokeWidth={2.8} />
            </div>
            <h3>الفيديو جاهز! 🎉</h3>
            <p>
              <span dir="ltr" style={{ unicodeBidi: 'isolate' }}>{result.width}×{result.height}</span> · {formatTime(result.duration, false)} ·{' '}
              {(result.size / (1024 * 1024)).toFixed(1)} ميجابايت · {result.format.toUpperCase()}
            </p>
            <video className="export-preview" src={result.url} controls playsInline />
            <div className="export-result-actions">
              <button className="btn btn-ai btn-lg" onClick={() => void handleDownload()}>
                <Download size={16} />
                تحميل الفيديو
              </button>
              <button className="btn btn-soft btn-lg" onClick={() => void handleAddToLibrary()} disabled={added || adding}>
                {adding ? <LoaderCircle size={15} className="spin" /> : added ? <Check size={15} /> : <Plus size={15} />}
                {added ? 'أُضيف للمكتبة' : adding ? 'جارٍ الإضافة…' : 'إضافة إلى الوسائط'}
              </button>
            </div>
            <div style={{ marginTop: 10 }}>
              <button className="reset-link" onClick={() => void startExport()} style={{ color: '#7cc4ff', fontSize: 11 }}>
                تصدير مرة أخرى
              </button>
            </div>
          </div>
        ) : (
          <>
            <div className="export-summary">
              <div className="export-summary-item">
                <b>{info.id}</b>
                <span>الأبعاد</span>
              </div>
              <div className="export-summary-item">
                <b>{formatTime(duration, false)}</b>
                <span>مدة الفيديو</span>
              </div>
              <div className="export-summary-item">
                <b dir="ltr" style={{ unicodeBidi: 'isolate' }}>{w}×{h}</b>
                <span>الدقة</span>
              </div>
              <div className="export-summary-item">
                <b>{fps} fps</b>
                <span>معدل الإطارات</span>
              </div>
            </div>

            {exporting ? (
              <div className="export-progress">
                <div className="export-progress-head">
                  <b>{Math.round(progress * 100)}%</b>
                  <span>جارٍ التصدير… {formatTime(progress * duration, false)} / {formatTime(duration, false)}</span>
                </div>
                <div className="progress-track">
                  <div className="progress-fill" style={{ width: `${Math.max(2, progress * 100)}%` }} />
                </div>
                <div className="export-progress-note">
                  التصدير يتم بالوقت الفعلي (Real-time) لأن الفيديو يُسجَّل مباشرة من محرك المعاينة. أبقِ هذه النافذة
                  مفتوحة ولا تنتقل إلى تبويب آخر حتى يكتمل.
                </div>
                <div className="modal-actions">
                  <button className="btn btn-danger" onClick={() => abortRef.current?.abort()}>
                    <X size={14} />
                    إلغاء التصدير
                  </button>
                  <div className="spacer" />
                </div>
              </div>
            ) : (
              <>
                {formats.length === 0 && (
                  <div className="export-error">
                    <CircleAlert size={16} />
                    <span>متصفحك لا يدعم تسجيل الفيديو (MediaRecorder). جرّب Chrome أو Edge أو Firefox الحديث.</span>
                  </div>
                )}
                {status === 'error' && error && (
                  <div className="export-error">
                    <CircleAlert size={16} />
                    <span>{error}</span>
                  </div>
                )}

                <div className="modal-field">
                  <label>
                    <span>اسم الملف</span>
                  </label>
                  <div className="filename-wrap">
                    <input
                      className="text-input ltr"
                      value={fileName}
                      onChange={(e) => setFileName(e.target.value)}
                      placeholder="اسم الفيديو"
                      spellCheck={false}
                    />
                    <span className="filename-ext">.{selectedFormat?.format ?? 'mp4'}</span>
                  </div>
                </div>

                <div className="format-grid">
                  {formats.map((f) => {
                    const active = selectedFormat?.mimeType === f.mimeType;
                    const isMp4 = f.format === 'mp4';
                    return (
                      <button
                        key={f.mimeType}
                        className={`format-card ${active ? 'active' : ''}`}
                        onClick={() => setFormatMime(f.mimeType)}
                      >
                        <span className="format-card-icon">
                          <Film size={16} />
                        </span>
                        <div>
                          <b>{isMp4 ? 'MP4' : 'WebM'}</b>
                          <span>{isMp4 ? 'الأكثر توافقاً مع المنصات' : 'حجم أصغر · دعم واسع للمتصفحات'}</span>
                        </div>
                      </button>
                    );
                  })}
                </div>
                {formats.length > 0 && !formats.some((f) => f.format === 'mp4') && (
                  <div className="modal-note warn" style={{ marginBottom: 12 }}>
                    <CircleAlert size={15} />
                    <span>تسجيل MP4 غير مدعوم في هذا المتصفح حالياً، لذا سيتم التصدير بصيغة WebM عالية الجودة.</span>
                  </div>
                )}

                <div className="export-options-row">
                  <div>
                    <label>الدقة</label>
                    <div className="segmented">
                      <button className={quality === '1080' ? 'active' : ''} onClick={() => setQuality('1080')}>
                        1080p · Full HD
                      </button>
                      <button className={quality === '720' ? 'active' : ''} onClick={() => setQuality('720')}>
                        720p · HD
                      </button>
                    </div>
                  </div>
                  <div style={{ maxWidth: 130 }}>
                    <label>الإطارات</label>
                    <div className="segmented">
                      <button className={fps === 30 ? 'active' : ''} onClick={() => setFps(30)}>
                        30
                      </button>
                      <button className={fps === 60 ? 'active' : ''} onClick={() => setFps(60)}>
                        60
                      </button>
                    </div>
                  </div>
                </div>

                <div className="modal-note">
                  <Sparkles size={15} />
                  <span>
                    جودة عالية (~{Math.round(bitrate / 1_000_000)} Mbps) · يشمل جميع المسارات والنصوص والفلاتر والحركات
                    والصوت المدمج. مدة التصدير تعادل مدة الفيديو تقريباً.
                  </span>
                </div>

                <div className="modal-actions">
                  <button className="btn btn-ghost" onClick={close}>
                    إلغاء
                  </button>
                  <div className="spacer" />
                  <button className="btn btn-ai btn-lg" onClick={() => void startExport()} disabled={!selectedFormat || duration <= 0}>
                    <Download size={16} />
                    ابدأ التصدير
                  </button>
                </div>
              </>
            )}
          </>
        )}
      </div>
    </div>
  );
}

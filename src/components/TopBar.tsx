import { useEffect, useRef, useState } from 'react';
import {
  Download,
  FilePlus2,
  Redo2,
  SlidersHorizontal,
  Sparkles,
  Undo2,
} from 'lucide-react';
import { useEditorStore } from '../store';
import { engine } from '../lib/engine';
import { isAiConfigured } from '../lib/ai';
import { ASPECTS } from '../lib/constants';
import { formatTime } from '../lib/utils';

interface TopBarProps {
  onOpenInspector: () => void;
}

export default function TopBar({ onOpenInspector }: TopBarProps) {
  const project = useEditorStore((s) => s.project);
  const past = useEditorStore((s) => s.past);
  const future = useEditorStore((s) => s.future);
  const aiOpen = useEditorStore((s) => s.aiOpen);
  const aiConfig = useEditorStore((s) => s.aiConfig);
  const setAiOpen = useEditorStore((s) => s.setAiOpen);
  const setExportOpen = useEditorStore((s) => s.setExportOpen);
  const setProjectSettings = useEditorStore((s) => s.setProjectSettings);
  const undo = useEditorStore((s) => s.undo);
  const redo = useEditorStore((s) => s.redo);
  const newProject = useEditorStore((s) => s.newProject);
  const notify = useEditorStore((s) => s.notify);
  const clipsCount = useEditorStore((s) => s.project.clips.length);

  const [nameDraft, setNameDraft] = useState(project.name);
  const nameFocused = useRef(false);

  useEffect(() => {
    if (!nameFocused.current) setNameDraft(project.name);
  }, [project.name]);

  const commitName = () => {
    nameFocused.current = false;
    const v = nameDraft.trim();
    if (v && v !== project.name) setProjectSettings({ name: v });
    else setNameDraft(project.name);
  };

  const handleUndo = () => {
    engine.pause();
    undo();
  };
  const handleRedo = () => {
    engine.pause();
    redo();
  };
  const handleNew = () => {
    const hasWork = project.clips.length > 0 || useEditorStore.getState().media.length > 0;
    if (hasWork && !window.confirm('بدء مشروع جديد سيؤدي إلى مسح المشروع الحالي ووسائطه. هل تريد المتابعة؟')) return;
    engine.pause();
    newProject();
    engine.seek(0);
    notify('تم إنشاء مشروع جديد فارغ.', 'success');
  };

  const aspect = ASPECTS[project.aspect] ?? ASPECTS['16:9'];
  const duration = project.clips.reduce((m, c) => Math.max(m, c.start + c.duration), 0);
  const configured = isAiConfigured(aiConfig);

  return (
    <header className="topbar">
      <div className="brand" title="Montage AI">
        <div className="brand-mark">
          <Sparkles size={17} strokeWidth={2.2} />
        </div>
        <span className="brand-name">Montage</span>
        <span className="brand-ai">AI</span>
      </div>
      <div className="top-divider" />
      <input
        className="project-name-input"
        value={nameDraft}
        aria-label="اسم المشروع"
        spellCheck={false}
        onChange={(e) => setNameDraft(e.target.value)}
        onFocus={(e) => {
          nameFocused.current = true;
          e.target.select();
        }}
        onBlur={commitName}
        onKeyDown={(e) => {
          if (e.key === 'Enter') (e.target as HTMLInputElement).blur();
          if (e.key === 'Escape') {
            setNameDraft(project.name);
            nameFocused.current = false;
            (e.target as HTMLInputElement).blur();
          }
        }}
      />
      <span className="top-chip" title="أبعاد المشروع ومدة التايملاين">
        <i className="dot" />
        {aspect.id}
        <span style={{ opacity: 0.45 }}>·</span>
        {formatTime(duration)}
      </span>

      <div className="top-spacer" />

      <div className="top-actions">
        <button
          className="icon-btn mobile-only"
          onClick={onOpenInspector}
          title="فتح لوحة الخصائص"
          aria-label="الخصائص"
        >
          <SlidersHorizontal size={17} />
        </button>
        <button
          className="icon-btn"
          onClick={handleUndo}
          disabled={!past.length}
          title="تراجع (Ctrl+Z)"
          aria-label="تراجع"
        >
          <Undo2 size={17} />
        </button>
        <button
          className="icon-btn"
          onClick={handleRedo}
          disabled={!future.length}
          title="إعادة (Ctrl+Shift+Z)"
          aria-label="إعادة"
        >
          <Redo2 size={17} />
        </button>
        <button className="icon-btn" onClick={handleNew} title="مشروع جديد" aria-label="مشروع جديد">
          <FilePlus2 size={17} />
        </button>

        <button
          className={`ai-btn ${aiOpen ? 'active' : ''}`}
          onClick={() => setAiOpen(!aiOpen)}
          title="المساعد الذكي — يتحكم بالتايملاين والفيديو والنص والصوت"
        >
          <Sparkles size={16} />
          <span className="ai-btn-label">المساعد الذكي</span>
          <i className={`ai-dot ${configured ? '' : 'off'}`} />
        </button>

        <button
          className="export-btn"
          onClick={() => setExportOpen(true)}
          disabled={clipsCount === 0}
          title={clipsCount === 0 ? 'أضف مقاطع أولاً' : 'تصدير الفيديو'}
        >
          <Download size={15} strokeWidth={2.4} />
          <span>تصدير</span>
        </button>
      </div>
    </header>
  );
}

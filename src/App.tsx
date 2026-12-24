import { useEffect, useState } from 'react';
import { Sparkles } from 'lucide-react';
import TopBar from './components/TopBar';
import MediaPanel from './components/MediaPanel';
import Preview from './components/Preview';
import Inspector from './components/Inspector';
import Timeline from './components/Timeline';
import AIPanel from './components/AIPanel';
import SettingsModal from './components/SettingsModal';
import ExportModal from './components/ExportModal';
import Toasts from './components/Toasts';
import { useEditorStore } from './store';
import { engine } from './lib/engine';
import { stopAiTurn } from './lib/ai';
import { projectDuration } from './lib/timeline';

export default function App() {
  const hydrated = useEditorStore((s) => s.hydrated);
  const aiOpen = useEditorStore((s) => s.aiOpen);
  const settingsOpen = useEditorStore((s) => s.settingsOpen);
  const exportOpen = useEditorStore((s) => s.exportOpen);
  const [inspectorOpen, setInspectorOpen] = useState(false);

  useEffect(() => {
    engine.init();
    void useEditorStore.getState().hydrate();
    const fonts = (document as Document & { fonts?: FontFaceSet }).fonts;
    if (fonts?.ready) {
      void fonts.ready.then(() => engine.renderCurrent());
      void Promise.all([
        fonts.load('700 64px "IBM Plex Sans Arabic"'),
        fonts.load('500 40px "Cairo"'),
        fonts.load('400 40px "Tajawal"'),
        fonts.load('400 40px "Amiri"'),
      ])
        .then(() => engine.renderCurrent())
        .catch(() => undefined);
    }
  }, []);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const st = useEditorStore.getState();
      if (st.settingsOpen || st.exportOpen) return;
      const target = e.target as HTMLElement | null;
      const tag = target?.tagName;
      const typing = tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || !!target?.isContentEditable;
      const mod = e.ctrlKey || e.metaKey;
      const key = e.key.toLowerCase();

      if (mod && key === 'z') {
        if (typing) return;
        e.preventDefault();
        engine.pause();
        if (e.shiftKey) st.redo();
        else st.undo();
        return;
      }
      if (mod && key === 'y') {
        if (typing) return;
        e.preventDefault();
        engine.pause();
        st.redo();
        return;
      }
      if (typing) return;

      if (e.code === 'Space') {
        e.preventDefault();
        engine.toggle();
      } else if (e.key === 'Delete' || e.key === 'Backspace') {
        e.preventDefault();
        if (st.selectedClipId) st.deleteSelected();
      } else if (key === 's' && !mod) {
        e.preventDefault();
        const selected = st.selectedClipId;
        const selClip = selected ? st.project.clips.find((c) => c.id === selected) : null;
        const t = st.playhead;
        const spans = selClip && t > selClip.start + 0.1 - 0.001 && t < selClip.start + selClip.duration - 0.1 + 0.001;
        const ids = st.splitClipAt(t, spans ? selected : null);
        if (!ids.length) st.notify('ضع مؤشر المعاينة داخل مقطع (وليس عند طرفه) ثم اضغط S للتقسيم.', 'info');
        else st.notify('تم تقسيم المقطع.', 'success');
      } else if (mod && key === 'd') {
        e.preventDefault();
        if (st.selectedClipId) {
          const c = st.duplicateClip(st.selectedClipId);
          if (c) st.notify('تم تكرار المقطع.', 'success');
        }
      } else if (e.key === 'Escape') {
        if (st.aiOpen) {
          if (st.aiBusy) stopAiTurn();
          else st.setAiOpen(false);
        } else if (inspectorOpen) {
          setInspectorOpen(false);
        } else {
          st.selectClip(null);
        }
      } else if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
        if (st.project.clips.length === 0) return;
        e.preventDefault();
        const step = e.shiftKey ? 1 : 0.1;
        engine.seek(st.playhead + (e.key === 'ArrowRight' ? step : -step));
      } else if (e.key === 'Home') {
        if (st.project.clips.length) {
          e.preventDefault();
          engine.seek(0);
        }
      } else if (e.key === 'End') {
        if (st.project.clips.length) {
          e.preventDefault();
          engine.seek(projectDuration(st.project));
        }
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [inspectorOpen]);

  // زر الرجوع في أندرويد: يغلق النوافذ واللوحات المفتوحة أولاً، وإلا يخرج من التطبيق
  useEffect(() => {
    window.__androidBack = () => {
      const st = useEditorStore.getState();
      if (st.settingsOpen) {
        st.setSettingsOpen(false);
        return true;
      }
      if (st.exportOpen) {
        st.setExportOpen(false);
        return true;
      }
      if (st.aiOpen) {
        if (st.aiBusy) stopAiTurn();
        else st.setAiOpen(false);
        return true;
      }
      if (inspectorOpen) {
        setInspectorOpen(false);
        return true;
      }
      if (st.selectedClipId) {
        st.selectClip(null);
        return true;
      }
      return false;
    };
    window.__androidPause = () => {
      try {
        engine.pause();
      } catch {
        /* ignore */
      }
    };
    return () => {
      delete window.__androidBack;
      delete window.__androidPause;
    };
  }, [inspectorOpen]);

  if (!hydrated) {
    return (
      <div className="boot-screen">
        <div className="boot-logo">
          <Sparkles size={30} />
        </div>
        <div className="boot-text">جارٍ تجهيز استوديو المونتاج…</div>
      </div>
    );
  }

  return (
    <div className={`app ${aiOpen ? 'ai-open' : ''} ${inspectorOpen ? 'inspector-open' : ''}`}>
      <TopBar onOpenInspector={() => setInspectorOpen((v) => !v)} />
      <div className="workspace">
        <MediaPanel />
        <Preview />
        <Inspector />
      </div>
      <Timeline />
      {aiOpen && <AIPanel />}
      {settingsOpen && <SettingsModal />}
      {exportOpen && <ExportModal />}
      <Toasts />
    </div>
  );
}

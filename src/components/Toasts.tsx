import { CircleAlert, CircleCheck, Info, X } from 'lucide-react';
import { useEditorStore } from '../store';

export default function Toasts() {
  const toasts = useEditorStore((s) => s.toasts);
  const dismissToast = useEditorStore((s) => s.dismissToast);
  if (!toasts.length) return null;
  return (
    <div className="toasts" aria-live="polite">
      {toasts.map((t) => (
        <div key={t.id} className={`toast ${t.tone}`}>
          {t.tone === 'success' ? <CircleCheck size={16} /> : t.tone === 'error' ? <CircleAlert size={16} /> : <Info size={16} />}
          <span>{t.message}</span>
          <button onClick={() => dismissToast(t.id)} aria-label="إغلاق التنبيه">
            <X size={12} />
          </button>
        </div>
      ))}
    </div>
  );
}

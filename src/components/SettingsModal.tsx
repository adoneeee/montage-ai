import { useEffect, useMemo, useState } from 'react';
import {
  CircleAlert,
  CircleCheck,
  Eye,
  EyeOff,
  KeyRound,
  Link2,
  LoaderCircle,
  Settings2,
  ShieldCheck,
  X,
} from 'lucide-react';
import { useEditorStore } from '../store';
import {
  DEFAULT_AI_CONFIG,
  PROVIDER_PRESETS,
  TTS_VOICES,
} from '../lib/constants';
import { providerNeedsKey, testAiConnection } from '../lib/ai';
import type { AiConfig, AiProviderId } from '../types';

const KEY_LINKS: Record<AiProviderId, string> = {
  openai: 'https://platform.openai.com/api-keys',
  gemini: 'https://aistudio.google.com/apikey',
  openrouter: 'https://openrouter.ai/keys',
  groq: 'https://console.groq.com/keys',
  deepseek: 'https://platform.deepseek.com/api_keys',
  ollama: '',
  custom: '',
};

export default function SettingsModal() {
  const aiConfig = useEditorStore((s) => s.aiConfig);
  const setAiConfig = useEditorStore((s) => s.setAiConfig);
  const setSettingsOpen = useEditorStore((s) => s.setSettingsOpen);
  const notify = useEditorStore((s) => s.notify);

  const [draft, setDraft] = useState<AiConfig>({ ...aiConfig });
  const [showKey, setShowKey] = useState(false);
  const [testing, setTesting] = useState(false);
  const [testResult, setTestResult] = useState<{ ok: boolean; message: string } | null>(null);

  const close = () => setSettingsOpen(false);
  const preset = useMemo(
    () => PROVIDER_PRESETS.find((p) => p.id === draft.provider) ?? PROVIDER_PRESETS[0],
    [draft.provider],
  );

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && !testing) close();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  const patch = (p: Partial<AiConfig>) => {
    setDraft((d) => ({ ...d, ...p }));
    setTestResult(null);
  };

  const chooseProvider = (id: AiProviderId) => {
    const p = PROVIDER_PRESETS.find((x) => x.id === id);
    if (!p) return;
    setDraft((d) => ({
      ...d,
      provider: id,
      baseUrl: p.baseUrl,
      model: p.defaultModel,
      ...(id === 'openai' || id === 'custom'
        ? { transcriptionModel: d.transcriptionModel || DEFAULT_AI_CONFIG.transcriptionModel }
        : {}),
    }));
    setTestResult(null);
  };

  const validate = (cfg: AiConfig): string | null => {
    if (!cfg.baseUrl.trim()) return 'رابط الـ API مطلوب (Base URL).';
    if (!/^https?:\/\//i.test(cfg.baseUrl.trim())) return 'رابط الـ API يجب أن يبدأ بـ http:// أو https://.';
    if (!cfg.model.trim()) return 'اسم النموذج (Model) مطلوب.';
    if (providerNeedsKey(cfg) && !cfg.apiKey.trim()) return 'مفتاح API مطلوب لهذا المزوّد.';
    return null;
  };

  const handleTest = async () => {
    const err = validate(draft);
    if (err) {
      setTestResult({ ok: false, message: err });
      return;
    }
    setTesting(true);
    setTestResult(null);
    const res = await testAiConnection({
      ...draft,
      baseUrl: draft.baseUrl.trim().replace(/\/+$/, ''),
      model: draft.model.trim(),
      apiKey: draft.apiKey.trim(),
    });
    setTesting(false);
    setTestResult(res);
  };

  const handleSave = () => {
    const err = validate(draft);
    if (err) {
      setTestResult({ ok: false, message: err });
      return;
    }
    setAiConfig({
      ...draft,
      baseUrl: draft.baseUrl.trim().replace(/\/+$/, ''),
      model: draft.model.trim(),
      apiKey: draft.apiKey.trim(),
      transcriptionModel: draft.transcriptionModel.trim() || 'whisper-1',
      ttsModel: draft.ttsModel.trim() || 'gpt-4o-mini-tts',
    });
    notify('تم حفظ إعدادات الذكاء الاصطناعي. المساعد جاهز للعمل.', 'success');
    close();
  };

  const link = KEY_LINKS[draft.provider];

  return (
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget && !testing) close();
      }}
    >
      <div className="modal" role="dialog" aria-modal="true" aria-label="إعدادات الذكاء الاصطناعي">
        <div className="modal-head">
          <div className="modal-head-icon">
            <Settings2 size={19} />
          </div>
          <div className="modal-head-info">
            <h2>إعدادات الذكاء الاصطناعي</h2>
            <p>اربط مفتاح API خارجي لتشغيل المساعد الذكي بصلاحيات كاملة على المشروع.</p>
          </div>
          <button className="modal-close" onClick={close} disabled={testing} aria-label="إغلاق">
            <X size={16} />
          </button>
        </div>

        <div className="modal-section">
          <div className="modal-section-title">اختر المزوّد</div>
          <div className="provider-grid">
            {PROVIDER_PRESETS.map((p) => (
              <button
                key={p.id}
                className={`provider-card ${draft.provider === p.id ? 'active' : ''}`}
                onClick={() => chooseProvider(p.id)}
              >
                <b>{p.name}</b>
                <span>{p.hint}</span>
              </button>
            ))}
          </div>
        </div>

        <div className="modal-field">
          <label>
            <span>رابط الـ API (Base URL)</span>
            <em>متوافق مع OpenAI</em>
          </label>
          <input
            className="text-input ltr"
            value={draft.baseUrl}
            placeholder="https://api.openai.com/v1"
            spellCheck={false}
            autoComplete="off"
            onChange={(e) => patch({ baseUrl: e.target.value })}
          />
        </div>

        <div className="modal-field">
          <label>
            <span>مفتاح API</span>
            {link && (
              <a
                href={link}
                target="_blank"
                rel="noreferrer noopener"
                style={{ color: '#7cc4ff', fontSize: 10, display: 'inline-flex', alignItems: 'center', gap: 4, textDecoration: 'none' }}
              >
                <Link2 size={11} /> احصل على مفتاح
              </a>
            )}
          </label>
          <div className="key-input-wrap">
            <input
              className="text-input ltr"
              type={showKey ? 'text' : 'password'}
              value={draft.apiKey}
              placeholder={providerNeedsKey(draft) ? 'sk-…' : 'غير مطلوب للمزوّد المحلي'}
              spellCheck={false}
              autoComplete="off"
              onChange={(e) => patch({ apiKey: e.target.value })}
            />
            <button className="key-toggle" onClick={() => setShowKey((v) => !v)} title={showKey ? 'إخفاء المفتاح' : 'إظهار المفتاح'} type="button">
              {showKey ? <EyeOff size={15} /> : <Eye size={15} />}
            </button>
          </div>
        </div>

        <div className="modal-field">
          <label>
            <span>اسم النموذج (Model)</span>
            <em>يجب أن يدعم استدعاء الأدوات</em>
          </label>
          <input
            className="text-input ltr"
            value={draft.model}
            list="montage-model-list"
            placeholder="gpt-4o-mini"
            spellCheck={false}
            autoComplete="off"
            onChange={(e) => patch({ model: e.target.value })}
          />
          <datalist id="montage-model-list">
            {preset.models.map((m) => (
              <option key={m} value={m} />
            ))}
          </datalist>
        </div>

        <div className="modal-section" style={{ marginTop: 4 }}>
          <div className="modal-section-title">خيارات متقدمة · النسخ التلقائي والتعليق الصوتي (اختياري)</div>
          <div className="modal-row">
            <div className="modal-field" style={{ marginBottom: 0 }}>
              <label>
                <span>نموذج النسخ</span>
                <em>Whisper</em>
              </label>
              <input
                className="text-input ltr"
                value={draft.transcriptionModel}
                placeholder="whisper-1"
                spellCheck={false}
                onChange={(e) => patch({ transcriptionModel: e.target.value })}
              />
            </div>
            <div className="modal-field" style={{ marginBottom: 0 }}>
              <label>
                <span>نموذج الصوت</span>
                <em>TTS</em>
              </label>
              <input
                className="text-input ltr"
                value={draft.ttsModel}
                placeholder="gpt-4o-mini-tts"
                spellCheck={false}
                onChange={(e) => patch({ ttsModel: e.target.value })}
              />
            </div>
            <div className="modal-field" style={{ marginBottom: 0, maxWidth: 110 }}>
              <label>
                <span>الصوت</span>
                <em>Voice</em>
              </label>
              <select
                className="select-input ltr"
                value={draft.voice}
                onChange={(e) => patch({ voice: e.target.value })}
              >
                {TTS_VOICES.map((v) => (
                  <option key={v} value={v}>
                    {v}
                  </option>
                ))}
              </select>
            </div>
          </div>
        </div>

        {testResult && (
          <div className={`test-result ${testResult.ok ? 'ok' : 'fail'}`} style={{ marginTop: 12 }}>
            {testResult.ok ? <CircleCheck size={15} /> : <CircleAlert size={15} />}
            <span>{testResult.message}</span>
          </div>
        )}

        <div className="modal-note" style={{ marginTop: 12, marginBottom: 8 }}>
          <ShieldCheck size={15} />
          <span>
            مفتاحك يُحفظ في متصفحك فقط (localStorage) ولا يمرّ عبر أي خادم وسيط — الطلبات تذهب مباشرة من جهازك إلى
            المزوّد الذي تختاره. إذا ظهر خطأ اتصال، فقد يمنع المزوّد طلبات المتصفح (CORS)؛ جرّب مزوّداً آخر مثل OpenAI
            أو OpenRouter أو Gemini.
          </span>
        </div>

        <div className="modal-actions">
          <button className="btn btn-soft" onClick={() => void handleTest()} disabled={testing}>
            {testing ? <LoaderCircle size={14} className="spin" /> : <KeyRound size={14} />}
            {testing ? 'جارٍ الاختبار…' : 'اختبار الاتصال'}
          </button>
          <div className="spacer" />
          <button className="btn btn-ghost" onClick={close} disabled={testing}>
            إلغاء
          </button>
          <button className="btn btn-ai" onClick={handleSave} disabled={testing}>
            حفظ الإعدادات
          </button>
        </div>
      </div>
    </div>
  );
}

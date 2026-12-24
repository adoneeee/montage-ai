import { useEffect, useRef, useState } from 'react';
import {
  ArrowUp,
  AudioLines,
  Captions,
  Check,
  CircleAlert,
  CornerDownLeft,
  KeyRound,
  LoaderCircle,
  Palette,
  Settings2,
  ShieldCheck,
  Sparkles,
  Square,
  Trash2,
  Wand2,
  X,
} from 'lucide-react';
import { useEditorStore } from '../store';
import { engine } from '../lib/engine';
import { isAiConfigured, runAiTurn, stopAiTurn } from '../lib/ai';
import { PROVIDER_PRESETS } from '../lib/constants';
import type { ChatMessage, ToolAction } from '../types';

const PROVIDER_NAME = (id: string): string => PROVIDER_PRESETS.find((p) => p.id === id)?.name ?? 'مزوّد مخصص';

interface Suggestion {
  icon: typeof Sparkles;
  text: string;
  prompt?: string;
  action?: 'demo';
}

function ActionRow({ action }: { action: ToolAction }) {
  return (
    <div
      className={`ai-action ${action.status}`}
      title={action.status === 'error' ? action.summary : undefined}
    >
      <span className="ai-action-icon">
        {action.status === 'running' ? (
          <LoaderCircle size={12} />
        ) : action.status === 'done' ? (
          <Check size={12} strokeWidth={2.6} />
        ) : (
          <CircleAlert size={12} />
        )}
      </span>
      <div className="ai-action-body">
        <div className="ai-action-label">{action.label}</div>
        {action.summary && <div className="ai-action-summary">{action.summary}</div>}
      </div>
    </div>
  );
}

function MessageView({ message, busy }: { message: ChatMessage; busy: boolean }) {
  if (message.role === 'user') {
    return (
      <div className="ai-msg user">
        <div className="ai-bubble">{message.content}</div>
      </div>
    );
  }
  const actions = message.actions ?? [];
  const pending = busy && !message.content && !message.error;
  if (!pending && !message.content && actions.length === 0) return null;
  return (
    <div className="ai-msg assistant">
      {actions.length > 0 && (
        <div className="ai-actions">
          {actions.map((a) => (
            <ActionRow key={a.id} action={a} />
          ))}
        </div>
      )}
      {message.content ? (
        <div className={`ai-bubble ${message.error ? 'error' : ''}`}>{message.content}</div>
      ) : pending ? (
        <div className="ai-msg-head">
          <span className="ai-orb small">
            <Sparkles size={12} />
          </span>
          <div className="ai-typing">
            <span className="dot" />
            <span className="dot" />
            <span className="dot" />
            <span style={{ marginInlineStart: 3 }}>
              {actions.length ? 'يواصل التنفيذ…' : 'يفكّر ويخطّط للمونتاج…'}
            </span>
          </div>
        </div>
      ) : null}
    </div>
  );
}

export default function AIPanel() {
  const aiConfig = useEditorStore((s) => s.aiConfig);
  const aiMessages = useEditorStore((s) => s.aiMessages);
  const aiBusy = useEditorStore((s) => s.aiBusy);
  const aiActivity = useEditorStore((s) => s.aiActivity);
  const mediaCount = useEditorStore((s) => s.media.length);
  const clipsCount = useEditorStore((s) => s.project.clips.length);
  const setAiOpen = useEditorStore((s) => s.setAiOpen);
  const setSettingsOpen = useEditorStore((s) => s.setSettingsOpen);
  const clearAiChat = useEditorStore((s) => s.clearAiChat);
  const loadDemoProject = useEditorStore((s) => s.loadDemoProject);
  const demoLoading = useEditorStore((s) => s.demoLoading);
  const notify = useEditorStore((s) => s.notify);

  const [input, setInput] = useState('');
  const listRef = useRef<HTMLDivElement>(null);
  const taRef = useRef<HTMLTextAreaElement>(null);
  const configured = isAiConfigured(aiConfig);

  useEffect(() => {
    const el = listRef.current;
    if (!el) return;
    el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
  }, [aiMessages, aiActivity, aiBusy]);

  useEffect(() => {
    const ta = taRef.current;
    if (!ta) return;
    ta.style.height = 'auto';
    ta.style.height = `${Math.min(120, Math.max(24, ta.scrollHeight))}px`;
  }, [input]);

  const send = (text?: string) => {
    const value = (text ?? input).trim();
    if (!value || aiBusy) return;
    if (!configured) {
      setSettingsOpen(true);
      notify('أضف مفتاح API واسم النموذج أولاً لتشغيل المساعد الذكي.', 'info');
      return;
    }
    if (text === undefined) setInput('');
    void runAiTurn(value);
  };

  const handleSuggestion = async (s: Suggestion) => {
    if (s.action === 'demo') {
      engine.pause();
      const ok = await loadDemoProject();
      if (ok) engine.seek(1.2);
      return;
    }
    if (s.prompt) send(s.prompt);
  };

  const suggestions: Suggestion[] = mediaCount === 0
    ? [
        {
          icon: Sparkles,
          text: 'حمّل المشروع التجريبي الجاهز لتجربة المساعد الذكي على مشروع حقيقي',
          action: 'demo',
        },
        {
          icon: Wand2,
          text: 'ما الذي يمكنك فعله بالضبط في هذا المحرر؟',
          prompt: 'اشرح لي بإيجاز ما الذي يمكنك فعله بالضبط في هذا المحرر، وكيف تساعدني في المونتاج؟',
        },
      ]
    : [
        {
          icon: Wand2,
          text: 'اصنع لي مونتاجاً سينمائياً قصيراً من المقاطع الموجودة',
          prompt:
            'اصنع لي مونتاجاً سينمائياً متكاملاً من الوسائط الموجودة: رتّب اللقطات بإيقاع جميل، أضف عنواناً افتتاحياً وعنواناً ختامياً، طبّق فلتراً متناسقاً وحركات ناعمة، واضبط الموسيقى. اجعل المدة مناسبة واذكر لي ملخص ما فعلته.',
        },
        {
          icon: Captions,
          text: 'أضف عنواناً افتتاحياً وترجمة ختامية أنيقة',
          prompt: 'أضف عنواناً افتتاحياً قوياً في أول 3 ثوانٍ، وعنواناً ختامياً أنيقاً في آخر 3 ثوانٍ مع حركات مناسبة.',
        },
        {
          icon: Palette,
          text: 'طبّق فلتراً سينمائياً وحركات انتقال ناعمة على كل اللقطات',
          prompt: 'طبّق فلتر cinematic مع تعديلات لونية ناعمة على جميع اللقطات، وأضف حركة دخول وخروج مناسبة لكل لقطة.',
        },
        {
          icon: AudioLines,
          text: 'اضبط الصوت: اخفض الموسيقى وأضف تلاشياً في البداية والنهاية',
          prompt: 'اضبط صوت الموسيقى: اجعله بمستوى مناسب مع تلاشي دخول وخروج ناعمين، وتأكد أن صوت الفيديوهات غير مزعج.',
        },
      ];

  const statusText = configured
    ? `${PROVIDER_NAME(aiConfig.provider)} · ${aiConfig.model}`
    : 'لم يتم إعداد المزوّد بعد — أضف مفتاح API';

  return (
    <aside className="ai-panel" aria-label="المساعد الذكي">
      <div className="ai-head">
        <div className={`ai-orb ${aiBusy ? 'busy' : ''}`}>
          <Sparkles size={19} />
        </div>
        <div className="ai-head-info">
          <div className="ai-head-title">
            المساعد الذكي
            <span className="ai-perm-pill" title="صلاحيات كاملة على التايملاين والفيديو والصوت والنصوص">
              <ShieldCheck size={10} />
              تحكم كامل
            </span>
          </div>
          <div className="ai-head-sub">يتحكم بالمسارات · الفيديو · النصوص · الصوت</div>
        </div>
        <button
          className="icon-btn small"
          onClick={clearAiChat}
          disabled={aiBusy || aiMessages.length === 0}
          title="محادثة جديدة"
          aria-label="محادثة جديدة"
        >
          <Trash2 size={14} />
        </button>
        <button
          className="icon-btn small"
          onClick={() => setSettingsOpen(true)}
          title="إعدادات الذكاء الاصطناعي"
          aria-label="الإعدادات"
        >
          <Settings2 size={15} />
        </button>
        <button
          className="icon-btn small"
          onClick={() => setAiOpen(false)}
          title="إغلاق"
          aria-label="إغلاق"
        >
          <X size={16} />
        </button>
      </div>

      <div className="ai-status">
        <span className="ai-status-left">
          <i className={`ai-status-dot ${configured ? '' : 'off'}`} />
          {statusText}
        </span>
        <button onClick={() => setSettingsOpen(true)}>{configured ? 'تغيير' : 'إعداد'}</button>
      </div>

      <div className="ai-messages" ref={listRef}>
        {aiMessages.length === 0 && (
          <div className="ai-welcome">
            <div className="ai-orb large">
              <Sparkles size={28} />
            </div>
            <h3>مرحباً، أنا مخرجك الذكي</h3>
            <p>
              اكتب ما تريد صناعته وسأتعامل مع التايملاين والفيديو والصوت والنصوص والفلاتر نيابةً عنك — خطوة بخطوة،
              مع إمكانية التراجع عن كل شيء.
            </p>
            {!configured && (
              <div className="ai-setup-card">
                <b>أضف مفتاح API للبدء</b>
                <p>
                  استخدم مفتاحك من OpenAI أو Gemini أو OpenRouter أو Groq أو DeepSeek أو أي خدمة متوافقة. يُحفظ
                  المفتاح في متصفحك فقط.
                </p>
                <button className="btn btn-ai btn-block" onClick={() => setSettingsOpen(true)}>
                  <KeyRound size={15} />
                  إعداد مفتاح API
                </button>
              </div>
            )}
            <div className="ai-suggestions" style={{ marginTop: configured ? 0 : 14 }}>
              {suggestions.map((s) => {
                const Icon = s.icon;
                return (
                  <button
                    key={s.text}
                    className="ai-suggestion"
                    onClick={() => void handleSuggestion(s)}
                    disabled={s.action === 'demo' && demoLoading}
                  >
                    {s.action === 'demo' && demoLoading ? <LoaderCircle size={15} className="spin" /> : <Icon size={15} />}
                    <span>{s.text}</span>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        {aiMessages.map((m) => (
          <MessageView key={m.id} message={m} busy={aiBusy} />
        ))}
      </div>

      <div className="ai-composer">
        <div className="ai-input-wrap">
          <textarea
            ref={taRef}
            className="ai-textarea"
            rows={1}
            value={input}
            placeholder={configured ? 'اطلب أي شيء… مثال: اصنع مونتاجاً سينمائياً قصيراً' : 'أضف مفتاح API أولاً ثم اكتب طلبك…'}
            onChange={(e) => setInput(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                if (!aiBusy) send();
              }
            }}
            aria-label="رسالة إلى المساعد الذكي"
          />
          {aiBusy ? (
            <button className="ai-send-btn stop" onClick={() => stopAiTurn()} title="إيقاف التنفيذ" aria-label="إيقاف">
              <Square size={13} fill="currentColor" />
            </button>
          ) : (
            <button
              className="ai-send-btn"
              onClick={() => send()}
              disabled={!input.trim()}
              title="إرسال (Enter)"
              aria-label="إرسال"
            >
              <ArrowUp size={17} strokeWidth={2.4} />
            </button>
          )}
        </div>
        <div className="ai-composer-foot">
          <span>
            <CornerDownLeft size={11} />
            Enter للإرسال · Shift+Enter لسطر جديد
          </span>
          <span>
            <ShieldCheck size={11} />
            المفتاح محفوظ محلياً
          </span>
        </div>
      </div>
    </aside>
  );
}

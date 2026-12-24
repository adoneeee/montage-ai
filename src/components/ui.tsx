import { useEffect, useState, type CSSProperties } from 'react';
import { clamp, round } from '../lib/utils';

interface RangeFieldProps {
  label: string;
  value: number;
  min: number;
  max: number;
  step?: number;
  format?: (v: number) => string;
  onBegin: () => void;
  onChange: (v: number) => void;
  disabled?: boolean;
}

export function RangeField({
  label,
  value,
  min,
  max,
  step = 0.01,
  format,
  onBegin,
  onChange,
  disabled,
}: RangeFieldProps) {
  const safe = clamp(value, min, max);
  const pct = max === min ? 0 : ((safe - min) / (max - min)) * 100;
  return (
    <div className="range-field">
      <div className="range-head">
        <label>{label}</label>
        <span className="range-value">{format ? format(safe) : round(safe, 2)}</span>
      </div>
      <input
        className="range"
        type="range"
        min={min}
        max={max}
        step={step}
        value={safe}
        disabled={disabled}
        style={{ '--fill': `${pct}%` } as CSSProperties}
        onPointerDown={onBegin}
        onKeyDown={(e) => {
          if (!e.repeat && ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End', 'PageUp', 'PageDown'].includes(e.key)) {
            onBegin();
          }
        }}
        onChange={(e) => onChange(Number(e.target.value))}
      />
    </div>
  );
}

interface NumberFieldProps {
  label: string;
  value: number;
  min?: number;
  max?: number;
  step?: number;
  suffix?: string;
  onCommit: (v: number) => void;
  disabled?: boolean;
  digits?: number;
}

const fmtNum = (v: number, digits: number): string => {
  const r = round(v, digits);
  return Number.isInteger(r) ? String(r) : String(r);
};

export function NumberField({
  label,
  value,
  min = -Infinity,
  max = Infinity,
  step = 0.1,
  suffix,
  onCommit,
  disabled,
  digits = 2,
}: NumberFieldProps) {
  const [draft, setDraft] = useState(fmtNum(value, digits));
  const [focused, setFocused] = useState(false);
  useEffect(() => {
    if (!focused) setDraft(fmtNum(value, digits));
  }, [value, focused, digits]);
  const commit = () => {
    const n = Number(draft);
    if (Number.isFinite(n)) {
      const c = clamp(n, min, max);
      if (Math.abs(c - value) > 0.0005) onCommit(round(c, 3));
      setDraft(fmtNum(c, digits));
    } else {
      setDraft(fmtNum(value, digits));
    }
  };
  return (
    <div className="field">
      <label>{label}</label>
      <div className="input-suffix">
        <input
          className="num-input"
          type="number"
          inputMode="decimal"
          step={step}
          value={draft}
          disabled={disabled}
          onFocus={(e) => {
            setFocused(true);
            e.target.select();
          }}
          onChange={(e) => setDraft(e.target.value)}
          onBlur={() => {
            setFocused(false);
            commit();
          }}
          onKeyDown={(e) => {
            if (e.key === 'Enter') (e.target as HTMLInputElement).blur();
            if (e.key === 'Escape') {
              setDraft(fmtNum(value, digits));
              setFocused(false);
              (e.target as HTMLInputElement).blur();
            }
          }}
        />
        {suffix && <span>{suffix}</span>}
      </div>
    </div>
  );
}

interface ColorFieldProps {
  value: string;
  onBegin: () => void;
  onChange: (hex: string) => void;
  disabled?: boolean;
}

const HEX_RE = /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/;

export function ColorField({ value, onBegin, onChange, disabled }: ColorFieldProps) {
  const [draft, setDraft] = useState(value);
  const [focused, setFocused] = useState(false);
  useEffect(() => {
    if (!focused) setDraft(value);
  }, [value, focused]);
  const commit = () => {
    const v = draft.trim();
    if (HEX_RE.test(v)) onChange(v);
    else setDraft(value);
  };
  return (
    <div className="color-field">
      <input
        type="color"
        className="color-well"
        value={/^#[0-9a-fA-F]{6}$/.test(value) ? value : '#ffffff'}
        disabled={disabled}
        onPointerDown={onBegin}
        onChange={(e) => onChange(e.target.value)}
        aria-label="اختيار اللون"
      />
      <input
        className="color-hex"
        value={draft}
        disabled={disabled}
        spellCheck={false}
        onFocus={() => setFocused(true)}
        onChange={(e) => setDraft(e.target.value)}
        onBlur={() => {
          setFocused(false);
          commit();
        }}
        onKeyDown={(e) => {
          if (e.key === 'Enter') (e.target as HTMLInputElement).blur();
        }}
      />
    </div>
  );
}

interface ToggleProps {
  checked: boolean;
  onChange: (v: boolean) => void;
  disabled?: boolean;
  label?: string;
}

export function Toggle({ checked, onChange, disabled, label }: ToggleProps) {
  return (
    <button
      type="button"
      className={`switch ${checked ? 'on' : ''}`}
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
    />
  );
}

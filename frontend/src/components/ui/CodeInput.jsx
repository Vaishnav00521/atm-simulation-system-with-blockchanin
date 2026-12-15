import { useState } from 'react';

/**
 * A six-digit code, drawn as six boxes. Underneath is one ordinary field: typing fills the boxes
 * in turn, a pasted or autofilled code fills them all, and screen readers meet a single input.
 * The digits stay masked.
 */
const CodeInput = ({ id, value, onChange, length = 6, label, autoFocus = false, invalid = false, className = '' }) => {
  const [focused, setFocused] = useState(false);
  const digits = value.split('');
  return (
    <div className={`relative ${invalid ? 'nudge' : ''} ${className}`}>
      <input
        id={id}
        type="password"
        inputMode="numeric"
        autoComplete="one-time-code"
        pattern="[0-9]*"
        maxLength={length}
        aria-label={id ? undefined : label}
        value={value}
        autoFocus={autoFocus}
        onFocus={() => setFocused(true)}
        onBlur={() => setFocused(false)}
        onChange={(event) => onChange(event.target.value.replace(/\D/g, '').slice(0, length))}
        className="absolute inset-0 z-10 h-full w-full cursor-text bg-transparent text-transparent caret-transparent outline-none selection:bg-transparent"
        style={{ letterSpacing: '2.4em', paddingLeft: '1.2em', fontSize: '1rem' }}
      />
      <div aria-hidden="true" className="grid gap-2" style={{ gridTemplateColumns: `repeat(${length}, minmax(0, 1fr))` }}>
        {Array.from({ length }, (_, index) => {
          const current = focused && (index === digits.length || (digits.length === length && index === length - 1));
          return (
            <span
              key={index}
              className={`flex h-14 items-center justify-center rounded-input border text-2xl transition-all duration-quick ${
                invalid ? 'border-garnet/60'
                  : current ? 'border-gold bg-gold/5 shadow-[0_0_0_3px_rgba(216,183,110,0.18)]'
                    : digits[index] ? 'border-gold/40 bg-white/[0.04]' : 'border-line-strong bg-noir/70'}`}
            >
              {digits[index] ? <span className="h-2.5 w-2.5 rounded-full bg-gold-light" /> : current ? <span className="h-6 w-px animate-pulse bg-gold" /> : null}
            </span>
          );
        })}
      </div>
    </div>
  );
};

export default CodeInput;

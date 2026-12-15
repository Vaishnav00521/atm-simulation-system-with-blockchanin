import { CircleAlert, Inbox, Languages } from 'lucide-react';
import { getLanguage, money, t } from '../i18n';
import { useChangeCount, useReveal, useRollOnce, useTilt } from './hooks';

/** Switches between English and Hindi. The other language's name is drawn in the system font. */
export const LanguageButton = ({ onLanguage }) => {
  const other = getLanguage() === 'en' ? 'hi' : 'en';
  return (
    <button type="button" className="link lang" onClick={() => onLanguage(other)}>
      <Languages aria-hidden="true" />
      <span className="label native-script" lang={other}>{other === 'hi' ? 'हिन्दी' : 'English'}</span>
    </button>
  );
};

/** While loading: grey placeholders, with the word for screen readers. An error replaces them. */
export const Loading = ({ error, rows = 3 }) => (error
  ? <p className="error" role="alert">{error}</p>
  : (
    <div className="skeleton-stack" aria-busy="true">
      <span className="sr-only">{t('loading')}</span>
      {Array.from({ length: rows }, (_, i) => <div key={i} className={`skeleton${i === 0 ? ' block' : ''}`} />)}
    </div>
  ));

export const Errors = ({ message }) => message && <p className="error nudge" role="alert">{message}</p>;

/** A status pill with a dot. When the status changes on screen (to Paid, say), it flips over. */
export function Badge({ status }) {
  const changes = useChangeCount(status);
  return <span key={changes} className={`badge ${status}${changes ? ' flip' : ''}`}>{t(status)}</span>;
}

export function Field({ label, hint, ...props }) {
  return (
    <label>
      {label}
      <input {...props} />
      {hint && <span className="field-hint">{hint}</span>}
    </label>
  );
}

export function Select({ label, options, ...props }) {
  return (
    <label>
      {label}
      <select {...props}>
        {options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
      </select>
    </label>
  );
}

/**
 * The 6-digit code as six boxes. One real input (labelled, filled by the phone's one-time-code
 * suggestion or by typing) lies invisibly over the boxes that draw it.
 */
export function CodeInput({ label, value, onChange, ...props }) {
  const digits = value.split('');
  return (
    <label>
      {label}
      <span className="code-input">
        <input
          inputMode="numeric" autoComplete="one-time-code" maxLength={6} pattern="[0-9]*"
          value={value} onChange={(e) => onChange(e.target.value.replace(/\D/g, '').slice(0, 6))} {...props}
        />
        <span className="code-boxes" aria-hidden="true">
          {Array.from({ length: 6 }, (_, i) => (
            <span key={i} className={`code-box${digits[i] ? ' filled' : ''}${i === Math.min(digits.length, 5) ? ' current' : ''}`}>{digits[i] ?? ''}</span>
          ))}
        </span>
      </span>
    </label>
  );
}

/** An amount that rolls up once when the page opens, then always shows the server's exact value. */
export function RollingAmount({ value, ...props }) {
  const shown = useRollOnce(value);
  return <b {...props}>{shown === null ? money(value) : money(Math.round(shown))}</b>;
}

/** A surface that tilts toward the pointer (desktop only), with a glare. */
export function Tilt({ as: Tag = 'div', className = '', children, ...props }) {
  const ref = useTilt();
  return (
    <Tag ref={ref} className={className} {...props}>
      {children}
      <span className="glare" aria-hidden="true" />
    </Tag>
  );
}

/** Rises into place the first time it scrolls into view. */
export function Reveal({ as: Tag = 'div', delay = 0, style, children, ...props }) {
  const ref = useReveal();
  return <Tag ref={ref} style={{ ...style, '--delay': `${Math.min(delay, 8) * 30}ms` }} {...props}>{children}</Tag>;
}

export const PageHeader = ({ eyebrow, title, children }) => (
  <div className="page-head">
    <div>
      {eyebrow && <span className="eyebrow">{eyebrow}</span>}
      <h1>{title}</h1>
    </div>
    {children && <div className="row">{children}</div>}
  </div>
);

export const EmptyState = ({ icon: Icon = Inbox, children }) => (
  <div className="empty">
    <div className="icon-badge" aria-hidden="true"><Icon /></div>
    {children}
  </div>
);

export const Notice = ({ children, ...props }) => (
  <p className="notice" {...props}><CircleAlert aria-hidden="true" /><span>{children}</span></p>
);

/** Initials for a name: "Mehta Industries" becomes "MI". */
export const initials = (name = '') => name.trim().split(/\s+/).slice(0, 2).map((word) => [...word][0] ?? '').join('').toUpperCase();

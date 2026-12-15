import { useId } from 'react';

/**
 * A labelled text field. `icon` sits at the start; `trailing` (a button, for example) at the end.
 * The label is visible unless `hideLabel`, when it is still read out.
 */
const Input = ({ label, hideLabel = false, hint, error, icon: Icon, trailing, id, className = '', inputClassName = '', ...rest }) => {
  const own = useId();
  const fieldId = id || own;
  const hintId = hint ? `${fieldId}-hint` : undefined;
  return (
    <div className={className}>
      <label htmlFor={fieldId} className={hideLabel ? 'sr-only' : 'field-label'}>{label}</label>
      <div className="group relative">
        {Icon && (
          <Icon size={18} strokeWidth={1.75} aria-hidden="true" className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-ivory-3 transition-colors group-focus-within:text-gold" />
        )}
        <input
          id={fieldId}
          aria-describedby={hintId}
          aria-invalid={error ? true : undefined}
          className={`field ${Icon ? 'pl-11' : ''} ${trailing ? 'pr-12' : ''} ${error ? 'nudge border-garnet' : ''} ${inputClassName}`}
          {...rest}
        />
        {trailing && <div className="absolute inset-y-0 right-1 flex items-center">{trailing}</div>}
      </div>
      {hint && <p id={hintId} className="mt-1.5 text-xs text-ivory-3">{hint}</p>}
    </div>
  );
};

export default Input;

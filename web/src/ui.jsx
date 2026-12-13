import { useCallback, useEffect, useState } from 'react';
import { api } from './api';
import { t } from './i18n';

/** Loads a GET endpoint; reload() fetches it again. */
export function useLoad(path) {
  const [state, setState] = useState({ path, data: null, error: null });
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let current = true;
    api(path).then(
      (data) => current && setState({ path, data, error: null }),
      (error) => current && setState({ path, data: null, error: error.message }),
    );
    return () => { current = false; };
  }, [path, version]);
  const reload = useCallback(() => setVersion((v) => v + 1), []);
  const stale = state.path !== path;
  return { data: stale ? null : state.data, error: stale ? null : state.error, reload };
}

/** Runs one action at a time and keeps its error to show. */
export function useAction() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const run = async (action) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };
  return { busy, error, run };
}

export const Loading = ({ error }) => (error
  ? <p className="error" role="alert">{error}</p>
  : <p className="muted">{t('loading')}</p>);

export const Errors = ({ message }) => message && <p className="error" role="alert">{message}</p>;

export const Badge = ({ status }) => <span className={`badge ${status}`}>{t(status)}</span>;

export function Field({ label, ...props }) {
  return (
    <label>
      {label}
      <input {...props} />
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

export const formValues = (form) => Object.fromEntries(new FormData(form));

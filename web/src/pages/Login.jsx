import { useState } from 'react';
import { api, setToken } from '../api';
import { t } from '../i18n';
import { Errors, Field, useAction } from '../ui';

export default function Login({ onSignedIn }) {
  const [phone, setPhone] = useState('');
  const [sent, setSent] = useState(null);
  const [code, setCode] = useState('');
  const { busy, error, run } = useAction();

  const requestCode = (event) => {
    event.preventDefault();
    run(async () => setSent(await api('/api/auth/code', { method: 'POST', body: { phone } })));
  };
  const verify = (event) => {
    event.preventDefault();
    run(async () => {
      const data = await api('/api/auth/verify', { method: 'POST', body: { phone, code } });
      setToken(data.accessToken);
      onSignedIn(data);
    });
  };

  return (
    <main>
      <h1>{t('tagline')}</h1>
      <div className="card">
        {!sent ? (
          <form onSubmit={requestCode}>
            <Field label={t('mobile')} type="tel" inputMode="numeric" autoComplete="tel" required value={phone} onChange={(e) => setPhone(e.target.value)} />
            <button disabled={busy}>{t('sendCode')}</button>
          </form>
        ) : (
          <form onSubmit={verify}>
            {sent.devCode && <p className="notice">{t('devCode')} <b data-testid="dev-code">{sent.devCode}</b></p>}
            <Field label={t('code')} inputMode="numeric" autoComplete="one-time-code" maxLength={6} required value={code} onChange={(e) => setCode(e.target.value)} />
            <div className="row">
              <button disabled={busy}>{t('signIn')}</button>
              <button type="button" className="secondary" onClick={() => { setSent(null); setCode(''); }}>{t('back')}</button>
            </div>
          </form>
        )}
        <Errors message={error} />
      </div>
    </main>
  );
}

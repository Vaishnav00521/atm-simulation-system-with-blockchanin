import { useState } from 'react';
import { ArrowRight, Smartphone } from 'lucide-react';
import { api, setToken } from '../api';
import { t } from '../i18n';
import { CodeInput, Errors, Field, useAction } from '../ui';

/** Sign-in: the mobile number, then the 6-digit code. Each step turns in like a page. */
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
    <div>
      <div className="card-head">
        <h2>{t('signIn')}</h2>
        <span className="icon-badge" aria-hidden="true"><Smartphone /></span>
      </div>
      {!sent ? (
        <form onSubmit={requestCode} key="phone" className="step-in">
          <p className="muted">{t('signInLead')}</p>
          <Field label={t('mobile')} type="tel" inputMode="numeric" autoComplete="tel" required value={phone} onChange={(e) => setPhone(e.target.value)} />
          <button disabled={busy}>{t('sendCode')}<ArrowRight aria-hidden="true" /></button>
        </form>
      ) : (
        <form onSubmit={verify} key="code" className="step-in">
          <p className="muted">{t('codeFor')} <b className="numerals">{phone}</b></p>
          {sent.devCode && <p className="notice">{t('devCode')} <b data-testid="dev-code">{sent.devCode}</b></p>}
          <CodeInput label={t('code')} required value={code} onChange={setCode} autoFocus />
          <div className="row">
            <button disabled={busy}>{t('signIn')}</button>
            <button type="button" className="secondary" onClick={() => { setSent(null); setCode(''); }}>{t('back')}</button>
          </div>
        </form>
      )}
      <Errors message={error} />
    </div>
  );
}

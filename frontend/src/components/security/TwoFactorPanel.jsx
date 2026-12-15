import { useCallback, useEffect, useState } from 'react';
import { Lock } from 'lucide-react';
import api from '../../api/axiosClient';
import { updateSession } from '../../api/session';
import RecoveryCodes from './RecoveryCodes';
import TotpSetupModal from './TotpSetupModal';

const inputClass = 'field';

/** Turning the authenticator app on and off, and replacing recovery codes. */
const TwoFactorPanel = () => {
  const [status, setStatus] = useState(null);
  const [setupOpen, setSetupOpen] = useState(false);
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [codes, setCodes] = useState(null);
  const [message, setMessage] = useState('');

  const load = useCallback(() => api.get('/api/totp/status')
    .then(({ data }) => {
      setStatus(data);
      updateSession({ totpEnabled: data.enabled });
    })
    .catch(() => setMessage('Could not load the two-factor status.')), []);

  useEffect(() => {
    load();
  }, [load]);

  const act = async (action) => {
    setMessage('');
    setCodes(null);
    try {
      if (action === 'disable') {
        await api.post('/api/totp/disable', { password, code });
        setMessage('Two-factor authentication is off.');
      } else {
        const { data } = await api.post('/api/totp/recovery-codes', { password, code });
        setCodes(data.recoveryCodes);
      }
      setPassword('');
      setCode('');
      await load();
    } catch (err) {
      setMessage(err.response?.data?.message || 'The request failed.');
    }
  };

  return (
    <div id="security-2fa" tabIndex={-1} className="scroll-mt-6 space-y-4 rounded-card border border-line bg-noir/60 p-5 outline-none">
      <div className="flex flex-col sm:flex-row sm:justify-between sm:items-center gap-4">
        <div>
          <h3 className="flex items-center gap-2 font-medium text-ivory"><Lock aria-hidden="true" className="text-gold" size={18} /> Authenticator App (2FA)</h3>
          <p className="mt-1 text-sm text-ivory-2">
            {status?.enabled
              ? `On. ${status.recoveryCodesLeft} recovery codes left.`
              : 'Use an authenticator app to generate one-time codes.'}
          </p>
        </div>
        {status && !status.enabled && (
          <button type="button" onClick={() => setSetupOpen(true)} className="btn btn-gold">
            Set up
          </button>
        )}
      </div>

      {status?.enabled && (
        <div className="space-y-3">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <input type="password" autoComplete="current-password" aria-label="Password" placeholder="Password" value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} />
            <input type="password" autoComplete="one-time-code" aria-label="Authenticator or recovery code" placeholder="Authenticator code" value={code} onChange={(e) => setCode(e.target.value)} className={inputClass} />
          </div>
          <div className="flex flex-wrap gap-3">
            <button type="button" disabled={!password || !code} onClick={() => act('disable')} className="btn btn-danger">
              Turn off 2FA
            </button>
            <button type="button" disabled={!password || !code} onClick={() => act('codes')} className="btn btn-glass">
              New recovery codes
            </button>
          </div>
        </div>
      )}

      {message && <p role="status" className="text-sm text-ivory-2">{message}</p>}
      {codes && <RecoveryCodes codes={codes} />}

      <TotpSetupModal isOpen={setupOpen} onClose={() => setSetupOpen(false)} onComplete={load} />
    </div>
  );
};

export default TwoFactorPanel;

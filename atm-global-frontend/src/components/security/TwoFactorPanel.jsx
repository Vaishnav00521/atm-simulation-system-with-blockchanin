import { useCallback, useEffect, useState } from 'react';
import { Lock } from 'lucide-react';
import api from '../../api/axiosClient';
import { updateSession } from '../../api/session';
import RecoveryCodes from '../RecoveryCodes';
import TotpSetupModal from '../TotpSetupModal';

const inputClass = 'w-full bg-zinc-950 border border-zinc-700 rounded-xl px-4 py-3 text-white text-sm focus:outline-none focus:border-emerald-500';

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
    <div className="bg-black border border-zinc-800 p-5 rounded-2xl space-y-4">
      <div className="flex flex-col sm:flex-row sm:justify-between sm:items-center gap-4">
        <div>
          <h4 className="text-white font-bold flex items-center gap-2"><Lock className="text-emerald-500" size={18} /> Authenticator App (2FA)</h4>
          <p className="text-sm text-zinc-500 mt-1">
            {status?.enabled
              ? `On. ${status.recoveryCodesLeft} recovery codes left.`
              : 'Use an authenticator app to generate one-time codes.'}
          </p>
        </div>
        {status && !status.enabled && (
          <button type="button" onClick={() => setSetupOpen(true)} className="bg-emerald-600/10 text-emerald-500 border border-emerald-500/20 hover:bg-emerald-600 hover:text-white px-4 py-2 rounded-lg text-sm font-bold">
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
            <button type="button" disabled={!password || !code} onClick={() => act('disable')} className="bg-red-500/10 text-red-400 border border-red-500/20 disabled:opacity-50 px-4 py-2 rounded-lg text-sm font-bold">
              Turn off 2FA
            </button>
            <button type="button" disabled={!password || !code} onClick={() => act('codes')} className="bg-zinc-900 text-white border border-zinc-800 disabled:opacity-50 px-4 py-2 rounded-lg text-sm font-bold">
              New recovery codes
            </button>
          </div>
        </div>
      )}

      {message && <p role="status" className="text-sm text-zinc-300">{message}</p>}
      {codes && <RecoveryCodes codes={codes} />}

      <TotpSetupModal isOpen={setupOpen} onClose={() => setSetupOpen(false)} onComplete={load} />
    </div>
  );
};

export default TwoFactorPanel;

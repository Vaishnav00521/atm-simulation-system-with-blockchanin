import { useCallback, useEffect, useState } from 'react';
import { Fingerprint, Trash2 } from 'lucide-react';
import api from '../../api/axiosClient';
import { useWebAuthn } from '../../hooks/useWebAuthn';
import { approvalHeader, useApproval } from '../../hooks/useApproval';

const inputClass = 'flex-1 min-w-0 bg-zinc-950 border border-zinc-700 rounded-xl px-4 py-3 text-white text-sm focus:outline-none focus:border-emerald-500';

/** The user's passkeys. Adding or removing one asks for the password. */
const PasskeyPanel = () => {
  const { isSupported, loading, error, registerPasskey } = useWebAuthn();
  const [passkeys, setPasskeys] = useState([]);
  const [password, setPassword] = useState('');
  const [label, setLabel] = useState('');
  const [message, setMessage] = useState('');
  const { withApproval, dialog } = useApproval();

  const load = useCallback(() => api.get('/api/auth/webauthn/credentials')
    .then(({ data }) => setPasskeys(data))
    .catch(() => setMessage('Could not load your passkeys.')), []);

  useEffect(() => {
    load();
  }, [load]);

  const add = async () => {
    setMessage('');
    if (await registerPasskey(password, label, withApproval)) {
      setPassword('');
      setLabel('');
      setMessage('Passkey added.');
      await load();
    }
  };

  const remove = async (id) => {
    setMessage('');
    try {
      await withApproval({ type: 'CHANGE_SECURITY' }, (approvalId) =>
        api.post(`/api/auth/webauthn/credentials/${id}/remove`, { password }, approvalHeader(approvalId)));
      setPassword('');
      await load();
    } catch (err) {
      if (!err.cancelled) setMessage(err.response?.data?.message || 'Could not remove the passkey.');
    }
  };

  return (
    <div className="bg-black border border-zinc-800 p-5 rounded-2xl space-y-4">
      <div>
        <h4 className="text-white font-bold flex items-center gap-2"><Fingerprint className="text-emerald-500" size={18} /> Passkeys</h4>
        <p className="text-sm text-zinc-500 mt-1">Sign in without a password, and approve withdrawals and transfers, with Touch ID, Windows Hello or a security key.</p>
      </div>

      {passkeys.length > 0 && (
        <ul className="space-y-2">
          {passkeys.map((passkey) => (
            <li key={passkey.id} className="flex justify-between items-center gap-3 bg-zinc-950 border border-zinc-800 rounded-xl px-4 py-3">
              <div className="min-w-0">
                <p className="text-sm font-bold text-white truncate">{passkey.label}</p>
                <p className="text-xs text-zinc-500">Added {new Date(passkey.createdAt).toLocaleDateString()}</p>
              </div>
              <button type="button" onClick={() => remove(passkey.id)} disabled={!password} title={password ? 'Remove' : 'Enter your password to remove'} aria-label={`Remove ${passkey.label}`} className="text-red-400 disabled:opacity-40 p-2">
                <Trash2 size={16} />
              </button>
            </li>
          ))}
        </ul>
      )}

      {isSupported ? (
        <div className="flex flex-col sm:flex-row gap-3">
          <input type="password" autoComplete="current-password" aria-label="Password" placeholder="Password" value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} />
          <input type="text" aria-label="Passkey name" placeholder="Name, e.g. Work laptop" maxLength={100} value={label} onChange={(e) => setLabel(e.target.value)} className={inputClass} />
          <button type="button" onClick={add} disabled={loading || !password} className="bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-4 py-2 rounded-lg text-sm font-bold">
            {loading ? 'Waiting...' : 'Add passkey'}
          </button>
        </div>
      ) : (
        <p className="text-sm text-zinc-500">This browser does not support passkeys.</p>
      )}

      {dialog}
      {(error || message) && <p role="status" className="text-sm text-zinc-300">{error || message}</p>}
    </div>
  );
};

export default PasskeyPanel;

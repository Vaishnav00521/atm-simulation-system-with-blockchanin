import { useCallback, useEffect, useState } from 'react';
import { Fingerprint, Trash2 } from 'lucide-react';
import api from '../../api/axiosClient';
import { useWebAuthn } from '../../hooks/useWebAuthn';
import { approvalHeader, useApproval } from '../../hooks/useApproval';

const inputClass = 'field min-w-0 flex-1';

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
    <div id="security-passkeys" tabIndex={-1} className="scroll-mt-6 space-y-4 rounded-card border border-line bg-noir/60 p-5 outline-none">
      <div>
        <h3 className="flex items-center gap-2 font-medium text-ivory"><Fingerprint aria-hidden="true" className="text-gold" size={18} /> Passkeys</h3>
        <p className="mt-1 text-sm text-ivory-2">Sign in without a password, and approve withdrawals and transfers, with Touch ID, Windows Hello or a security key.</p>
      </div>

      {passkeys.length > 0 && (
        <ul className="space-y-2">
          {passkeys.map((passkey) => (
            <li key={passkey.id} className="flex items-center justify-between gap-3 rounded-xl border border-line bg-white/[0.03] px-4 py-3">
              <div className="min-w-0">
                <p className="truncate text-sm font-medium text-ivory">{passkey.label}</p>
                <p className="text-xs text-ivory-3">Added {new Date(passkey.createdAt).toLocaleDateString()}</p>
              </div>
              <button type="button" onClick={() => remove(passkey.id)} disabled={!password} title={password ? 'Remove' : 'Enter your password to remove'} aria-label={`Remove ${passkey.label}`} className="btn btn-danger btn-icon btn-sm">
                <Trash2 size={16} aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      )}

      {isSupported ? (
        <div className="flex flex-col sm:flex-row gap-3">
          <input type="password" autoComplete="current-password" aria-label="Password" placeholder="Password" value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} />
          <input type="text" aria-label="Passkey name" placeholder="Name, e.g. Work laptop" maxLength={100} value={label} onChange={(e) => setLabel(e.target.value)} className={inputClass} />
          <button type="button" onClick={add} disabled={loading || !password} className="btn btn-gold">
            {loading ? 'Waiting...' : 'Add passkey'}
          </button>
        </div>
      ) : (
        <p className="text-sm text-ivory-2">This browser does not support passkeys.</p>
      )}

      {dialog}
      {(error || message) && <p role="status" className="text-sm text-ivory-2">{error || message}</p>}
    </div>
  );
};

export default PasskeyPanel;

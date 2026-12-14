import React, { useState } from 'react';
import { createPortal } from 'react-dom';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { Fingerprint, ShieldCheck } from 'lucide-react';
import api from '../../api/axiosClient';
import { errorMessage } from '../../api/errors';
import { useWebAuthn } from '../../hooks/useWebAuthn';
import { formatAmount } from '../../lib/format';

const TITLES = {
  WITHDRAW: 'Approve withdrawal',
  TRANSFER: 'Approve transfer',
  CHANGE_SECURITY: 'Approve security change',
};

/**
 * Asks for the passkey or an authenticator code, for exactly the terms shown. The server
 * answers with an approval that covers those terms once.
 */
const ApprovalDialog = ({ terms, onApproved, onCancel }) => {
  const methods = useQuery({
    queryKey: ['approval-methods'],
    queryFn: async () => (await api.get('/api/approvals/methods')).data,
    staleTime: 0,
  });
  const passkey = useWebAuthn();
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const withPasskey = async () => {
    setError('');
    const approvalId = await passkey.approveWithPasskey(terms);
    if (approvalId) onApproved(approvalId);
  };

  const withCode = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      const { data } = await api.post('/api/approvals/totp', { ...terms, code });
      onApproved(data.approvalId);
    } catch (problem) {
      setError(errorMessage(problem));
      setCode('');
      setBusy(false);
    }
  };

  // Kept to this dialog: it may be open over another that also listens for Escape
  const onKeyDown = (event) => {
    if (event.key !== 'Escape') return;
    event.stopPropagation();
    onCancel();
  };

  const rows = [
    ['Amount', terms.amount && formatAmount(terms.amount)],
    ['To', terms.recipient],
    ['Repeats', terms.cronExpression && 'Yes, on the schedule you chose'],
  ].filter(([, value]) => value);

  return createPortal(
    <div className="fixed inset-0 z-[200] bg-black/90 flex items-center justify-center p-4" onKeyDown={onKeyDown}>
      <div role="dialog" aria-modal="true" aria-label={TITLES[terms.type]} className="w-full max-w-sm bg-zinc-950 border border-zinc-700 rounded-2xl p-6 space-y-4">
        <h4 className="text-white font-bold flex items-center gap-2"><ShieldCheck size={18} className="text-emerald-500" /> {TITLES[terms.type]}</h4>

        {rows.length > 0 && (
          <dl className="space-y-2 text-sm">
            {rows.map(([label, value]) => (
              <div key={label} className="flex justify-between gap-4">
                <dt className="text-zinc-500">{label}</dt>
                <dd className="text-white font-bold font-mono break-all text-right">{value}</dd>
              </div>
            ))}
          </dl>
        )}

        {methods.data?.passkey && passkey.isSupported && (
          <button type="button" autoFocus onClick={withPasskey} disabled={passkey.loading} className="w-full flex items-center justify-center gap-2 bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white py-3 rounded-xl text-sm font-bold">
            <Fingerprint size={16} /> {passkey.loading ? 'Waiting...' : 'Approve with passkey'}
          </button>
        )}

        {methods.data?.totp && (
          <form onSubmit={withCode} className="flex gap-2">
            <input type="password" inputMode="numeric" autoComplete="one-time-code" maxLength="6" aria-label="Authenticator code" placeholder="Authenticator code" value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))} className="flex-1 min-w-0 bg-black border border-zinc-800 rounded-xl px-4 py-3 text-white font-mono focus:outline-none focus:border-emerald-500" />
            <button type="submit" disabled={busy || code.length !== 6} className="bg-zinc-800 hover:bg-zinc-700 disabled:opacity-50 text-white px-4 rounded-xl text-sm font-bold">
              Approve
            </button>
          </form>
        )}

        {methods.data && !methods.data.passkey && !methods.data.totp && (
          <p className="text-sm text-zinc-400">
            <Link to="/settings" onClick={onCancel} className="text-emerald-400 font-bold underline">Add a passkey or an authenticator app</Link> first.
          </p>
        )}

        {(error || passkey.error || methods.error) && (
          <p role="alert" className="text-sm text-red-400 font-bold">{error || passkey.error || errorMessage(methods.error)}</p>
        )}

        <button type="button" onClick={onCancel} className="w-full bg-zinc-900 border border-zinc-800 text-white py-2.5 rounded-xl text-sm font-bold">
          Cancel
        </button>
      </div>
    </div>,
    document.body,
  );
};

export default ApprovalDialog;

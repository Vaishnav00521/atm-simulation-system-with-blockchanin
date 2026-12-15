import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { Fingerprint, ShieldCheck } from 'lucide-react';
import api from '../../api/axiosClient';
import { errorMessage } from '../../api/errors';
import { useWebAuthn } from '../../hooks/useWebAuthn';
import { formatAmount } from '../../lib/format';
import { useMotionAllowed } from '../../design/motion';
import CodeInput from '../ui/CodeInput';
import Dialog from '../ui/Dialog';

const TITLES = {
  WITHDRAW: 'Approve withdrawal',
  TRANSFER: 'Approve transfer',
  CHANGE_SECURITY: 'Approve security change',
};

/** The passkey mark; while the browser asks, a gold ring draws around it. */
const PasskeyMark = ({ waiting }) => {
  const allowed = useMotionAllowed();
  return (
    <span aria-hidden="true" className="relative mx-auto grid h-20 w-20 place-items-center">
      <svg width="80" height="80" viewBox="0 0 80 80" className="absolute inset-0 -rotate-90">
        <circle cx="40" cy="40" r="36" fill="rgba(216,183,110,0.05)" stroke="rgba(216,183,110,0.18)" strokeWidth="2" />
        {waiting && (
          <motion.circle
            cx="40" cy="40" r="36" fill="none" stroke="var(--gold)" strokeWidth="2.5" strokeLinecap="round"
            initial={{ pathLength: 0 }}
            animate={allowed ? { pathLength: [0, 1, 1], opacity: [1, 1, 0] } : { pathLength: 1 }}
            transition={allowed ? { duration: 1.6, repeat: Infinity, ease: 'easeInOut' } : { duration: 0 }}
          />
        )}
      </svg>
      <Fingerprint size={34} strokeWidth={1.5} className="text-gold" />
    </span>
  );
};

/**
 * Asks for the passkey or an authenticator code, for exactly the terms shown. The server
 * answers with an approval that covers those terms once.
 */
const ApprovalDialog = ({ terms: asked, onApproved, onCancel }) => {
  // `note` is for the person reading this dialog; the server is sent only the terms
  const { note, ...terms } = asked;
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

  const rows = [
    ['For', note],
    ['Amount', terms.amount && formatAmount(terms.amount)],
    ['To', terms.recipient],
    ['Repeats', terms.cronExpression && 'Yes, on the schedule you chose'],
  ].filter(([, value]) => value);

  const canPasskey = methods.data?.passkey && passkey.isSupported;

  // Kept to this dialog by Dialog: it may be open over another that also listens for Escape
  return (
    <Dialog label={TITLES[terms.type]} onClose={onCancel} className="max-w-sm space-y-5">
      <div className="text-center">
        {canPasskey ? <PasskeyMark waiting={passkey.loading} /> : <ShieldCheck size={40} strokeWidth={1.5} aria-hidden="true" className="mx-auto text-gold" />}
        <h4 className="mt-3 font-display text-2xl text-ivory">{TITLES[terms.type]}</h4>
        <p className="mt-1 text-xs text-ivory-3">You approve exactly these terms, once.</p>
      </div>

      {rows.length > 0 && (
        <dl className="divide-y divide-line rounded-card border border-line bg-noir/60 px-4 text-sm">
          {rows.map(([label, value]) => (
            <div key={label} className="flex justify-between gap-4 py-3">
              <dt className="text-ivory-3">{label}</dt>
              <dd className="numerals break-all text-right font-medium text-ivory">{value}</dd>
            </div>
          ))}
        </dl>
      )}

      {canPasskey && (
        <button type="button" autoFocus onClick={withPasskey} disabled={passkey.loading} className="btn btn-gold btn-lg w-full">
          <Fingerprint size={18} aria-hidden="true" /> {passkey.loading ? 'Waiting...' : 'Approve with passkey'}
        </button>
      )}

      {methods.data?.totp && (
        <form onSubmit={withCode} className="space-y-3">
          <p className="field-label">{canPasskey ? 'Or a code from your authenticator app' : 'Code from your authenticator app'}</p>
          <CodeInput label="Authenticator code" value={code} onChange={setCode} invalid={Boolean(error)} autoFocus={!canPasskey} />
          <button type="submit" disabled={busy || code.length !== 6} className={`btn w-full ${canPasskey ? 'btn-glass' : 'btn-gold btn-lg'}`}>
            Approve
          </button>
        </form>
      )}

      {methods.data && !methods.data.passkey && !methods.data.totp && (
        <p className="text-sm text-ivory-2">
          <Link to="/settings" onClick={onCancel} className="font-semibold text-gold underline underline-offset-2">Add a passkey or an authenticator app</Link> first.
        </p>
      )}

      {(error || passkey.error || methods.error) && (
        <p role="alert" className="note note-error">{error || passkey.error || errorMessage(methods.error)}</p>
      )}

      <button type="button" onClick={onCancel} className="btn btn-ghost w-full">
        Cancel
      </button>
    </Dialog>
  );
};

export default ApprovalDialog;

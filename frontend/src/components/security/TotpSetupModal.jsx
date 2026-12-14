import { useState } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { ShieldCheck, X, Copy, CheckCircle2, AlertTriangle, Eye, EyeOff } from 'lucide-react';
import { QRCodeSVG } from 'qrcode.react';
import api from '../../api/axiosClient';
import RecoveryCodes from './RecoveryCodes';
import { approvalHeader, useApproval } from '../../hooks/useApproval';

const inputClass = 'w-full bg-black border border-zinc-800 rounded-xl px-4 py-3 text-white focus:outline-none focus:border-emerald-500';
const buttonClass = 'w-full bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white font-bold py-3.5 rounded-xl';

/** The steps of switching two-factor on. Mounted only while the dialog is open. */
const Enrolment = ({ onComplete, onClose }) => {
  const [password, setPassword] = useState('');
  const [setup, setSetup] = useState(null); // { secret, qrUri }
  const [code, setCode] = useState('');
  const [recoveryCodes, setRecoveryCodes] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);
  const [secretShown, setSecretShown] = useState(false);
  const { withApproval, dialog } = useApproval();

  const send = async (request, fallback) => {
    setBusy(true);
    setError('');
    try {
      await request();
    } catch (err) {
      if (!err.cancelled) setError(err.response?.data?.message || fallback);
    } finally {
      setBusy(false);
    }
  };

  const start = (event) => {
    event.preventDefault();
    send(async () => {
      // With a passkey already, it is asked for before a second way of approving is added
      const { data } = await withApproval({ type: 'CHANGE_SECURITY' }, (approvalId) =>
        api.post('/api/totp/setup', { password }, approvalHeader(approvalId)));
      setSetup(data);
      setPassword('');
    }, 'Could not start the setup.');
  };

  const verify = (event) => {
    event.preventDefault();
    send(async () => {
      const { data } = await api.post('/api/totp/verify-setup', { code });
      setRecoveryCodes(data.recoveryCodes);
      onComplete();
    }, 'Invalid verification code.');
  };

  const copySecret = async () => {
    await navigator.clipboard.writeText(setup.secret);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  return (
    <div className="p-6 space-y-5">
      {dialog}
      {error && (
        <div role="alert" className="p-3 bg-red-500/10 border border-red-500/20 rounded-xl flex items-center gap-3 text-red-400 text-sm font-bold">
          <AlertTriangle size={16} /> {error}
        </div>
      )}

      {recoveryCodes ? (
        <>
          <RecoveryCodes codes={recoveryCodes} />
          <button type="button" onClick={onClose} className={buttonClass}>I have saved them</button>
        </>
      ) : !setup ? (
        <form onSubmit={start} className="space-y-4">
          <p className="text-zinc-400 text-sm">Confirm your password to continue.</p>
          <input type="password" autoComplete="current-password" aria-label="Password" value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} autoFocus required />
          <button type="submit" disabled={busy || !password} className={buttonClass}>Continue</button>
        </form>
      ) : (
        <form onSubmit={verify} className="space-y-4">
          <p className="text-zinc-400 text-sm">Scan this with Google Authenticator, Authy or another authenticator app, then enter the code it shows.</p>
          <div className="flex justify-center bg-white p-4 rounded-2xl w-fit mx-auto">
            <QRCodeSVG value={setup.qrUri} size={160} level="M" />
          </div>
          <div className="flex items-center gap-2">
            <code data-testid="totp-secret" className="flex-1 bg-black border border-zinc-800 rounded-xl px-4 py-3 text-emerald-400 text-sm break-all">{secretShown ? setup.secret : '*'.repeat(setup.secret.length)}</code>
            <button type="button" onClick={() => setSecretShown(!secretShown)} aria-label={secretShown ? 'Hide secret' : 'Show secret'} className="bg-zinc-900 border border-zinc-800 hover:bg-zinc-800 text-zinc-400 p-3 rounded-xl">
              {secretShown ? <EyeOff size={18} /> : <Eye size={18} />}
            </button>
            <button type="button" onClick={copySecret} aria-label="Copy secret" className="bg-zinc-900 border border-zinc-800 hover:bg-zinc-800 text-zinc-400 p-3 rounded-xl">
              {copied ? <CheckCircle2 size={18} className="text-emerald-500" /> : <Copy size={18} />}
            </button>
          </div>
          <input type="password" inputMode="numeric" autoComplete="one-time-code" aria-label="Verification code" maxLength="6" value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))} className={`${inputClass} text-center font-mono tracking-[0.5em]`} placeholder="000000" />
          <button type="submit" disabled={busy || code.length !== 6} className={buttonClass}>{busy ? 'Verifying...' : 'Enable 2FA'}</button>
        </form>
      )}
    </div>
  );
};

const TotpSetupModal = ({ isOpen, onClose, onComplete }) => (
  <AnimatePresence>
    {isOpen && (
      <motion.div
        initial={{ opacity: 0 }}
        animate={{ opacity: 1 }}
        exit={{ opacity: 0 }}
        className="fixed inset-0 z-[150] flex items-center justify-center bg-black/90 backdrop-blur-sm p-4"
        role="dialog"
        aria-modal="true"
        aria-label="Enable two-factor authentication"
      >
        <div className="bg-zinc-950 border border-zinc-800 rounded-3xl w-full max-w-md max-h-full overflow-y-auto shadow-2xl">
          <div className="flex items-center justify-between p-6 border-b border-zinc-900">
            <h3 className="text-lg font-bold text-white flex items-center gap-3">
              <ShieldCheck size={20} className="text-emerald-400" /> Enable 2FA
            </h3>
            <button type="button" onClick={onClose} aria-label="Close" className="p-2 text-zinc-500 hover:text-white bg-zinc-900 rounded-lg">
              <X size={18} />
            </button>
          </div>
          <Enrolment onClose={onClose} onComplete={onComplete} />
        </div>
      </motion.div>
    )}
  </AnimatePresence>
);

export default TotpSetupModal;

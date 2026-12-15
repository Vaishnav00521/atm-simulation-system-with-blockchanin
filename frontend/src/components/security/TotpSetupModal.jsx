import { useState } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { ShieldCheck, X, Copy, CheckCircle2, AlertTriangle, Eye, EyeOff } from 'lucide-react';
import CodeInput from '../ui/CodeInput';
import Dialog from '../ui/Dialog';
import { useMotionAllowed } from '../../design/motion';
import { QRCodeSVG } from 'qrcode.react';
import api from '../../api/axiosClient';
import RecoveryCodes from './RecoveryCodes';
import { approvalHeader, useApproval } from '../../hooks/useApproval';

const inputClass = 'field';
const buttonClass = 'btn btn-gold btn-lg w-full';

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
  const allowed = useMotionAllowed();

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
    <div className="space-y-5 pt-5">
      {dialog}
      {error && (
        <div role="alert" className="note note-error nudge flex items-center gap-3">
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
          <p className="text-sm text-ivory-2">Confirm your password to continue.</p>
          <input type="password" autoComplete="current-password" aria-label="Password" value={password} onChange={(e) => setPassword(e.target.value)} className={inputClass} autoFocus required />
          <button type="submit" disabled={busy || !password} className={buttonClass}>Continue</button>
        </form>
      ) : (
        <form onSubmit={verify} className="space-y-4">
          <p className="text-sm text-ivory-2">Scan this with Google Authenticator, Authy or another authenticator app, then enter the code it shows.</p>
          <div className="mx-auto flex w-fit justify-center rounded-card bg-white p-4 shadow-glow-gold">
            <QRCodeSVG value={setup.qrUri} size={160} level="M" />
          </div>
          <div className="flex items-center gap-2">
            {/* The key sharpens from a blur when shown, rather than popping in */}
            <motion.code
              key={secretShown ? 'shown' : 'hidden'}
              data-testid="totp-secret"
              initial={allowed && secretShown ? { filter: 'blur(6px)', opacity: 0.4 } : false}
              animate={{ filter: 'blur(0px)', opacity: 1, transitionEnd: { filter: 'none' } }}
              transition={{ duration: 0.36 }}
              className="min-w-0 flex-1 break-all rounded-input border border-line bg-noir px-4 py-3 text-sm text-gold-light"
            >
              {secretShown ? setup.secret : '*'.repeat(setup.secret.length)}
            </motion.code>
            <button type="button" onClick={() => setSecretShown(!secretShown)} aria-label={secretShown ? 'Hide secret' : 'Show secret'} className="btn btn-glass btn-icon">
              {secretShown ? <EyeOff size={18} /> : <Eye size={18} />}
            </button>
            <button type="button" onClick={copySecret} aria-label="Copy secret" className="btn btn-glass btn-icon">
              {copied ? <CheckCircle2 size={18} className="text-jade" /> : <Copy size={18} />}
            </button>
          </div>
          <CodeInput label="Verification code" value={code} onChange={setCode} invalid={Boolean(error)} />
          <button type="submit" disabled={busy || code.length !== 6} className={buttonClass}>{busy ? 'Verifying...' : 'Enable 2FA'}</button>
        </form>
      )}
    </div>
  );
};

const TotpSetupModal = ({ isOpen, onClose, onComplete }) => (
  <AnimatePresence>
    {isOpen && (
      <Dialog label="Enable two-factor authentication" onClose={onClose} z="z-[150]" className="max-h-[calc(100vh-2rem)] overflow-y-auto">
        <div className="flex items-center justify-between border-b border-line pb-4">
          <h3 className="flex items-center gap-3 font-display text-xl text-ivory">
            <ShieldCheck size={20} aria-hidden="true" className="text-gold" /> Enable 2FA
          </h3>
          <button type="button" onClick={onClose} aria-label="Close" className="btn btn-ghost btn-icon btn-sm">
            <X size={18} aria-hidden="true" />
          </button>
        </div>
        <Enrolment onClose={onClose} onComplete={onComplete} />
      </Dialog>
    )}
  </AnimatePresence>
);

export default TotpSetupModal;

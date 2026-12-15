import { useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import api from '../../api/axiosClient';
import { useAuth } from '../../context/authContext';
import { useMotionAllowed } from '../../design/motion';
import { useFocusTrap } from '../../design/useFocusTrap';

const EASE = [0.22, 1, 0.36, 1];

/** A gold padlock that draws itself. */
const DrawnLock = () => {
  const allowed = useMotionAllowed();
  const draw = (delay) => ({
    initial: allowed ? { pathLength: 0, opacity: 0 } : false,
    animate: { pathLength: 1, opacity: 1 },
    transition: { duration: 0.7, delay: allowed ? delay : 0, ease: EASE },
  });
  return (
    <svg width="72" height="72" viewBox="0 0 72 72" fill="none" stroke="var(--gold)" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="mb-6 drop-shadow-[0_0_20px_rgba(216,183,110,0.5)]">
      <motion.path d="M22 32 V24 a14 14 0 0 1 28 0 V32" {...draw(0)} />
      <motion.rect x="14" y="32" width="44" height="30" rx="7" {...draw(0.25)} />
      <motion.path d="M36 44 v7" {...draw(0.6)} />
    </svg>
  );
};

/** Covers the screen until the server has confirmed it is still the same person. */
const LockScreen = ({ onUnlock }) => {
  const { user, logout } = useAuth();
  const [useCode, setUseCode] = useState(false);
  const [value, setValue] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const panel = useRef(null);
  useFocusTrap(panel);

  const submit = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      await api.post('/api/auth/step-up', useCode ? { totpCode: value } : { password: value });
      onUnlock();
    } catch (err) {
      setError(err.response?.data?.message || 'Could not unlock. Try again.');
      setValue('');
    } finally {
      setBusy(false);
    }
  };

  return createPortal(
    <motion.div
      ref={panel}
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
      exit={{ opacity: 0, transition: { duration: 0.16 } }}
      className="fixed inset-0 z-[200] flex flex-col items-center justify-center bg-noir/70 p-4 backdrop-blur-2xl"
      role="dialog"
      aria-modal="true"
      aria-labelledby="lock-title"
    >
      <div className="ambient opacity-60" aria-hidden="true" />
      <div className="relative flex w-full max-w-sm flex-col items-center">
        <DrawnLock />
        <h2 id="lock-title" className="mb-2 text-center font-display text-3xl text-ivory">Privacy Shield Active</h2>
        <p className="mb-6 max-w-md text-center text-sm leading-relaxed text-ivory-2">
          The screen was locked because it was left idle or the window lost focus.
          Enter your {useCode ? 'authenticator code' : 'password'} to continue.
        </p>

        <form onSubmit={submit} className="glass glass-edge w-full space-y-3 rounded-dialog p-5">
          {error && <p role="alert" className="note note-error text-center">{error}</p>}
          <input
            key={useCode ? 'code' : 'password'}
            type="password"
            inputMode={useCode ? 'numeric' : undefined}
            autoComplete={useCode ? 'one-time-code' : 'current-password'}
            aria-label={useCode ? 'Authenticator code' : 'Password'}
            value={value}
            onChange={(e) => setValue(e.target.value)}
            autoFocus
            required
            className="field text-center"
          />
          <button type="submit" disabled={busy || !value} className="btn btn-gold w-full">
            {busy ? 'Checking...' : 'Unlock'}
          </button>
          {user?.totpEnabled && (
            <button type="button" onClick={() => { setUseCode(!useCode); setValue(''); setError(''); }} className="btn btn-ghost w-full">
              Use {useCode ? 'password' : 'authenticator code'} instead
            </button>
          )}
          <button type="button" onClick={logout} className="btn btn-ghost w-full text-garnet hover:text-garnet">
            Sign out
          </button>
        </form>
      </div>
    </motion.div>,
    document.body,
  );
};

export default LockScreen;

import { useState } from 'react';
import { motion } from 'framer-motion';
import { ShieldCheck } from 'lucide-react';
import api from '../api/axiosClient';
import { useAuth } from '../auth/context';

/** Covers the screen until the server has confirmed it is still the same person. */
const LockScreen = ({ onUnlock }) => {
  const { user, logout } = useAuth();
  const [useCode, setUseCode] = useState(false);
  const [value, setValue] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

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

  return (
    <motion.div
      initial={{ opacity: 0, backdropFilter: 'blur(0px)' }}
      animate={{ opacity: 1, backdropFilter: 'blur(24px)' }}
      exit={{ opacity: 0, backdropFilter: 'blur(0px)' }}
      className="fixed inset-0 z-[200] flex flex-col items-center justify-center bg-black/60 p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="lock-title"
    >
      <ShieldCheck size={64} className="text-emerald-500 mb-6" />
      <h2 id="lock-title" className="text-3xl font-black text-white tracking-tight mb-2">Privacy Shield Active</h2>
      <p className="text-zinc-400 mb-6 max-w-md text-center">
        The screen was locked because it was left idle or the window lost focus.
        Enter your {useCode ? 'authenticator code' : 'password'} to continue.
      </p>

      <form onSubmit={submit} className="w-full max-w-xs space-y-3">
        {error && <p role="alert" className="text-red-500 text-sm font-bold text-center">{error}</p>}
        <input
          key={useCode ? 'code' : 'password'}
          type={useCode ? 'text' : 'password'}
          inputMode={useCode ? 'numeric' : undefined}
          autoComplete={useCode ? 'one-time-code' : 'current-password'}
          aria-label={useCode ? 'Authenticator code' : 'Password'}
          value={value}
          onChange={(e) => setValue(e.target.value)}
          autoFocus
          required
          className="w-full bg-black border border-zinc-700 rounded-xl px-4 py-3 text-white text-center focus:outline-none focus:border-emerald-500"
        />
        <button type="submit" disabled={busy || !value} className="w-full bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white font-bold py-3 rounded-xl">
          {busy ? 'Checking...' : 'Unlock'}
        </button>
        {user?.totpEnabled && (
          <button type="button" onClick={() => { setUseCode(!useCode); setValue(''); setError(''); }} className="w-full text-sm text-zinc-400 hover:text-white">
            Use {useCode ? 'password' : 'authenticator code'} instead
          </button>
        )}
        <button type="button" onClick={logout} className="w-full text-sm text-red-400 hover:text-red-300">
          Sign out
        </button>
      </form>
    </motion.div>
  );
};

export default LockScreen;

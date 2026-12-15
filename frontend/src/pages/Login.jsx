import React, { useRef, useState } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import {
  Lock, User, ShieldCheck, ArrowRight, ArrowLeft, Eye, EyeOff, AlertTriangle, UserPlus, LogIn,
  KeyRound, Fingerprint,
} from 'lucide-react';
import { Navigate, useNavigate } from 'react-router-dom';
import { useWebAuthn } from '../hooks/useWebAuthn';
import api from '../api/axiosClient';
import { setSession } from '../api/session';
import { useAuth } from '../context/authContext';
import BusinessAppLink from '../components/layout/BusinessAppLink';
import Button from '../components/ui/Button';
import CodeInput from '../components/ui/CodeInput';
import GlassPanel from '../components/ui/GlassPanel';
import Input from '../components/ui/Input';
import SceneHost from '../scenes/SceneHost';
import VaultPoster from '../scenes/VaultPoster';
import { stagger, stepVariants, useMotionAllowed } from '../design/motion';

const aboutThisDemo = [
  'This is a demo. None of the money is real.',
  'Every new account starts with play money to try things with.',
  'You can turn on two-step sign-in or a passkey in Settings.',
];

const MIN_PASSWORD_LENGTH = 10;
const STEPS = ['username', 'password', 'code'];
const loadVault = () => import('../scenes/vault');

const Login = () => {
  const navigate = useNavigate();
  const { isAuthenticated } = useAuth();
  const allowed = useMotionAllowed();
  const vault = useRef(null);
  const phone = typeof window !== 'undefined' && window.matchMedia?.('(max-width: 1023px)').matches;

  const [isRegistering, setIsRegistering] = useState(false);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  // The security phrase, once the username has been entered; the password is asked for after it
  const [phrase, setPhrase] = useState(null);
  const [needsTotp, setNeedsTotp] = useState(false);
  const [useRecoveryCode, setUseRecoveryCode] = useState(false);
  const [totpCode, setTotpCode] = useState('');
  const [error, setError] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [direction, setDirection] = useState(1);

  const { isSupported: webAuthnSupported, error: passkeyError, authenticateWithPasskey } = useWebAuthn();

  const awaitingUsername = !isRegistering && phrase === null;
  const codeComplete = useRecoveryCode ? totpCode.length >= 16 : totpCode.length === 6;
  const step = isRegistering ? 'register' : needsTotp ? 'code' : awaitingUsername ? 'username' : 'password';

  const go = (next) => setDirection(STEPS.indexOf(next) >= STEPS.indexOf(step) ? 1 : -1);

  const startOver = () => {
    go('username');
    setPhrase(null);
    setPassword('');
    setConfirmPassword('');
    setNeedsTotp(false);
    setUseRecoveryCode(false);
    setTotpCode('');
    setError('');
  };

  const signedIn = async (data) => {
    // The server has said yes: the card turns and the camera passes through it, then the dashboard
    await vault.current?.fly?.();
    setSession(data);
    navigate('/dashboard');
  };

  const refused = (message) => {
    setError(message);
    vault.current?.dim?.();
  };

  const messageOf = (err) => {
    if (err.response) return err.response.data?.message || `Server error: ${err.response.status}`;
    return 'Cannot connect to the server. Try again shortly.';
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');

    if (isRegistering && password !== confirmPassword) {
      refused('Passwords do not match.');
      return;
    }

    setIsLoading(true);
    try {
      if (awaitingUsername) {
        const { data } = await api.post('/api/auth/precheck', { username });
        go('password');
        setPhrase(data.antiPhishingPhrase);
        return;
      }
      if (isRegistering) {
        const { data } = await api.post('/api/auth/register', { username, password, confirmPassword });
        await signedIn(data);
        return;
      }

      const payload = { username, password };
      if (needsTotp) {
        payload[useRecoveryCode ? 'recoveryCode' : 'totpCode'] = totpCode;
      }
      const response = await api.post('/api/auth/login', payload);
      // 202 means the password was right and a second factor is needed
      if (response.status === 202) {
        go('code');
        setNeedsTotp(true);
        return;
      }
      await signedIn(response.data);
    } catch (err) {
      refused(messageOf(err));
      if (needsTotp) setTotpCode('');
    } finally {
      setIsLoading(false);
    }
  };

  const handlePasskeyLogin = async () => {
    if (!username) {
      refused('Enter your username first to use a passkey.');
      return;
    }
    setError('');
    const data = await authenticateWithPasskey(username);
    if (data) await signedIn(data);
  };

  const toggleMode = () => {
    setDirection(isRegistering ? -1 : 1);
    setIsRegistering(!isRegistering);
    setUsername('');
    startOver();
  };

  if (isAuthenticated) return <Navigate to="/dashboard" replace />;

  const passwordToggle = (
    <button type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? 'Hide password' : 'Show password'} className="btn btn-ghost btn-icon btn-sm">
      {showPassword ? <EyeOff size={18} aria-hidden="true" /> : <Eye size={18} aria-hidden="true" />}
    </button>
  );

  const submitLabel = isLoading ? 'Please wait...'
    : needsTotp ? <>Check code <ShieldCheck size={18} aria-hidden="true" /></>
      : isRegistering ? <>Create account <UserPlus size={18} aria-hidden="true" /></>
        : awaitingUsername ? <>Continue <ArrowRight size={18} aria-hidden="true" /></>
          : <>Sign in <ArrowRight size={18} aria-hidden="true" /></>;

  return (
    <div className="relative flex min-h-screen flex-col lg:flex-row">
      {/* The Vault: the left 55% on wide screens, a band above the form on phones */}
      <section className="relative h-[220px] shrink-0 lg:h-auto lg:min-h-screen lg:w-[55%]" aria-label="About this demo">
        <SceneHost load={loadVault} handle={vault} poster={<VaultPoster compact={phone} />} options={{ compact: phone }} className="absolute inset-0 max-lg:[mask-image:linear-gradient(to_bottom,black_55%,transparent)]" />

        <div className="relative z-10 flex h-full flex-col justify-between p-5 lg:p-12">
          <div>
            <p className="font-display text-2xl text-ivory lg:text-5xl">Global <span className="gold-text font-semibold">ATM</span></p>
            <p className="mt-3 hidden max-w-md text-lg leading-relaxed text-ivory-2 lg:block">
              A demonstration bank: ledger accounts, two-step sign-in and passkeys. No real money.
            </p>
          </div>

          {/* What the demo is: plain words, set apart from the decoration */}
          <div className="hidden max-w-md rounded-card border border-line bg-noir/80 p-5 backdrop-blur-sm lg:block">
            <p className="eyebrow mb-3 flex items-center gap-2"><ShieldCheck size={14} aria-hidden="true" className="text-gold" /> About this demo</p>
            <ul className="space-y-2 text-sm text-ivory-2">
              {aboutThisDemo.map((line, index) => (
                <motion.li
                  key={line}
                  initial={allowed ? { opacity: 0, x: -8 } : false}
                  animate={{ opacity: 1, x: 0 }}
                  transition={{ delay: 0.4 + stagger(index) * 6, duration: 0.48, ease: [0.22, 1, 0.36, 1] }}
                  className="flex gap-2"
                >
                  <span aria-hidden="true" className="mt-2 h-1 w-1 shrink-0 rounded-full bg-gold" /> {line}
                </motion.li>
              ))}
            </ul>
          </div>
        </div>
      </section>

      {/* The form */}
      <div className="relative z-10 flex flex-1 items-start justify-center px-4 pb-10 lg:items-center lg:px-10 lg:py-12">
        <div className="-mt-10 w-full max-w-md lg:mt-0">
          <GlassPanel className="p-6 sm:p-8 [perspective:1200px]">
            <div className="mb-7 text-center">
              <h1 className="font-display text-3xl text-ivory">{isRegistering ? 'Create a demo account' : 'Sign in'}</h1>
              <p className="mt-2 flex items-center justify-center gap-2 text-sm text-ivory-2">
                <ShieldCheck size={16} aria-hidden="true" className="text-gold" />
                {isRegistering ? 'Do not reuse a real password' : 'Demo bank, no real money'}
              </p>
              <p className="mt-3 text-xs text-ivory-3 lg:hidden">This is a demo. None of the money is real.</p>
            </div>

            <form onSubmit={handleSubmit} className="space-y-5" noValidate={false}>
              {(error || passkeyError) && (
                <motion.div role="alert" initial={allowed ? { opacity: 0, x: -6 } : { opacity: 0 }} animate={{ opacity: 1, x: [6, -4, 0] }} className="note note-error flex items-center gap-3">
                  <AlertTriangle size={16} aria-hidden="true" className="shrink-0" /> {error || passkeyError}
                </motion.div>
              )}

              <AnimatePresence mode="wait" custom={direction} initial={false}>
                <motion.div key={step} custom={direction} variants={stepVariants(allowed)} initial="initial" animate="animate" exit="exit" className="space-y-5">
                  {(step === 'username' || step === 'register') && (
                    <Input
                      id="username"
                      label="Username"
                      icon={User}
                      type="text"
                      autoComplete="username"
                      value={username}
                      onChange={(e) => setUsername(e.target.value)}
                      placeholder={isRegistering ? 'Choose a username' : 'Your username'}
                      autoFocus={!phone}
                      required
                    />
                  )}

                  {step === 'password' && (
                    <>
                      <div className="flex items-center justify-between gap-3 rounded-xl border border-line bg-white/[0.03] px-4 py-2.5">
                        <span className="min-w-0 truncate text-sm text-ivory-2">Signing in as <span className="font-medium text-ivory">{username}</span></span>
                        <button type="button" onClick={startOver} className="btn btn-ghost btn-sm shrink-0"><ArrowLeft size={14} aria-hidden="true" /> Change</button>
                      </div>
                      {/* Plain, never decorated: a copied site would not know it */}
                      <div className="rounded-xl border border-ivory-3/40 bg-noir-2 px-4 py-3">
                        <p className="text-[11px] font-semibold uppercase tracking-wider text-ivory-3">Your security phrase</p>
                        <p data-testid="security-phrase" className="mt-0.5 text-lg font-semibold text-ivory">{phrase}</p>
                        <p className="mt-1 text-xs text-ivory-2">Not the phrase you know? Do not enter your password.</p>
                      </div>
                    </>
                  )}

                  {(step === 'password' || step === 'register') && (
                    <Input
                      id="password"
                      label="Password"
                      icon={Lock}
                      type={showPassword ? 'text' : 'password'}
                      autoComplete={isRegistering ? 'new-password' : 'current-password'}
                      minLength={isRegistering ? MIN_PASSWORD_LENGTH : undefined}
                      autoFocus={!isRegistering}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder={isRegistering ? 'Choose a password' : 'Your password'}
                      hint={isRegistering ? `At least ${MIN_PASSWORD_LENGTH} characters.` : undefined}
                      trailing={passwordToggle}
                      required
                    />
                  )}

                  {step === 'register' && (
                    <Input
                      id="confirm-password"
                      label="Confirm password"
                      icon={Lock}
                      type="password"
                      autoComplete="new-password"
                      value={confirmPassword}
                      onChange={(e) => setConfirmPassword(e.target.value)}
                      placeholder="Type it again"
                      required
                    />
                  )}

                  {step === 'code' && (
                    <div className="space-y-3">
                      <label htmlFor="second-factor" className="field-label flex items-center gap-2 text-gold">
                        <KeyRound size={14} aria-hidden="true" /> {useRecoveryCode ? 'Recovery code' : 'Code from your authenticator app'}
                      </label>
                      {useRecoveryCode ? (
                        <input
                          id="second-factor"
                          type="password"
                          inputMode="text"
                          autoComplete="one-time-code"
                          maxLength={19}
                          value={totpCode}
                          onChange={(e) => setTotpCode(e.target.value)}
                          className="field text-center font-mono tracking-widest"
                          placeholder="xxxx-xxxx-xxxx-xxxx"
                          autoFocus
                          required
                        />
                      ) : (
                        <CodeInput id="second-factor" value={totpCode} onChange={setTotpCode} invalid={Boolean(error)} autoFocus />
                      )}
                      <button type="button" onClick={() => { setUseRecoveryCode(!useRecoveryCode); setTotpCode(''); }} className="text-sm text-ivory-2 underline-offset-4 hover:text-gold hover:underline">
                        {useRecoveryCode ? 'Use the authenticator app' : 'Lost your phone? Use a recovery code'}
                      </button>
                    </div>
                  )}
                </motion.div>
              </AnimatePresence>

              <Button
                type="submit"
                variant="ivory"
                size="lg"
                className="w-full"
                disabled={isLoading || !username || (!awaitingUsername && !password) || (needsTotp && !codeComplete)}
              >
                {submitLabel}
              </Button>

              {!isRegistering && webAuthnSupported && !needsTotp && (
                <>
                  <div className="relative py-1">
                    <div className="absolute inset-0 flex items-center" aria-hidden="true"><div className="w-full border-t border-line" /></div>
                    <p className="relative flex justify-center"><span className="bg-noir-2 px-3 text-xs uppercase tracking-[0.2em] text-ivory-3 rounded-full">Or</span></p>
                  </div>
                  <Button variant="gold" size="lg" className="w-full" onClick={handlePasskeyLogin} disabled={!username}>
                    <Fingerprint size={20} aria-hidden="true" /> Sign in with a passkey
                  </Button>
                </>
              )}

              <div className="pt-1 text-center">
                <button type="button" onClick={toggleMode} className="btn btn-ghost w-full">
                  {isRegistering ? <><LogIn size={16} aria-hidden="true" /> Back to sign in</> : <><UserPlus size={16} aria-hidden="true" /> Create a demo account</>}
                </button>
              </div>
            </form>
          </GlassPanel>

          <div className="mt-4">
            <BusinessAppLink />
          </div>
        </div>
      </div>
    </div>
  );
};

export default Login;

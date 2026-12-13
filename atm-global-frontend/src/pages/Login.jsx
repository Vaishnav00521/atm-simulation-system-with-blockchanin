import React, { useState, useEffect } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { 
  Lock, User, ShieldCheck, Cpu, ArrowRight, Eye, EyeOff, 
  Info, AlertTriangle, UserPlus, LogIn, KeyRound, Fingerprint
} from 'lucide-react';
import { useWebAuthn } from '../hooks/useWebAuthn';
import api from '../api/axiosClient';
import { setSession } from '../api/session';
import { useAuth } from '../auth/context';
import { Navigate, useNavigate } from 'react-router-dom';
import BusinessAppLink from '../components/BusinessAppLink';

const aboutThisDemo = [
  "This is a demo. None of the money is real.",
  "Every new account starts with play money to try things with.",
  "You can turn on two-step sign-in or a passkey in Settings."
];

const MIN_PASSWORD_LENGTH = 10;

const Login = () => {
  const navigate = useNavigate();
  const { isAuthenticated } = useAuth();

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
  const [terminalLines, setTerminalLines] = useState([]);

  const { isSupported: webAuthnSupported, error: passkeyError, authenticateWithPasskey } = useWebAuthn();

  const awaitingUsername = !isRegistering && phrase === null;
  const codeComplete = useRecoveryCode ? totpCode.length >= 16 : totpCode.length === 6;

  useEffect(() => {
    let delay = 0;
    const timers = aboutThisDemo.map((line) => {
      delay += 400 + Math.random() * 400;
      return setTimeout(() => setTerminalLines((prev) => [...prev, line]), delay);
    });
    return () => {
      timers.forEach(clearTimeout);
      setTerminalLines([]);
    };
  }, []);

  const startOver = () => {
    setPhrase(null);
    setPassword('');
    setConfirmPassword('');
    setNeedsTotp(false);
    setUseRecoveryCode(false);
    setTotpCode('');
    setError('');
  };

  const signedIn = (data) => {
    setSession(data);
    navigate('/dashboard');
  };

  const messageOf = (err) => {
    if (err.response) return err.response.data?.message || `Server error: ${err.response.status}`;
    return 'Cannot connect to the server. Try again shortly.';
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');

    if (isRegistering && password !== confirmPassword) {
      setError('Passwords do not match.');
      return;
    }

    setIsLoading(true);
    try {
      if (awaitingUsername) {
        const { data } = await api.post('/api/auth/precheck', { username });
        setPhrase(data.antiPhishingPhrase);
        return;
      }
      if (isRegistering) {
        const { data } = await api.post('/api/auth/register', { username, password, confirmPassword });
        signedIn(data);
        return;
      }

      const payload = { username, password };
      if (needsTotp) {
        payload[useRecoveryCode ? 'recoveryCode' : 'totpCode'] = totpCode;
      }
      const response = await api.post('/api/auth/login', payload);
      // 202 means the password was right and a second factor is needed
      if (response.status === 202) {
        setNeedsTotp(true);
        return;
      }
      signedIn(response.data);
    } catch (err) {
      setError(messageOf(err));
    } finally {
      setIsLoading(false);
    }
  };

  const handlePasskeyLogin = async () => {
    if (!username) {
      setError('Enter your username first to use a passkey.');
      return;
    }
    setError('');
    const data = await authenticateWithPasskey(username);
    if (data) signedIn(data);
  };

  const toggleMode = () => {
    setIsRegistering(!isRegistering);
    setUsername('');
    startOver();
  };

  if (isAuthenticated) return <Navigate to="/dashboard" replace />;

  return (
    <div className="min-h-screen bg-black flex overflow-hidden text-zinc-200">
      
      {/* 🔴 LEFT PANEL: BRANDING & TERMINAL */}
      <div className="hidden lg:flex lg:w-1/2 relative overflow-hidden bg-zinc-950 border-r border-zinc-800 flex-col justify-between p-12">
        <div className="absolute top-[-10%] left-[-10%] w-96 h-96 bg-emerald-500/10 rounded-full blur-[120px] pointer-events-none" />
        <div className="absolute bottom-[-10%] right-[-10%] w-[500px] h-[500px] bg-teal-500/5 rounded-full blur-[150px] pointer-events-none" />
        
        <div className="relative z-10">
          <div className="w-16 h-16 bg-black border border-zinc-800 rounded-2xl flex items-center justify-center mb-6 shadow-xl shadow-emerald-900/20">
            <Cpu className="w-8 h-8 text-emerald-500" />
          </div>
          <h1 className="text-5xl font-black text-white tracking-tighter mb-4">
            GLOBAL<span className="text-emerald-500">ATM</span>
          </h1>
          <p className="text-zinc-400 text-lg max-w-md leading-relaxed">
            A demonstration bank: ledger accounts, two-step sign-in and withdrawals on test networks. No real money.
          </p>
        </div>

        {/* What the demo is, shown line by line */}
        <div className="relative z-10 bg-black/80 backdrop-blur-md border border-zinc-800 rounded-2xl p-6 h-64 overflow-hidden flex flex-col font-mono text-xs shadow-2xl">
          <div className="flex items-center gap-2 mb-4 border-b border-zinc-800 pb-3">
            <Info size={14} className="text-zinc-500" />
            <span className="text-zinc-500 font-bold uppercase tracking-widest">About this demo</span>
          </div>
          <div className="flex-1 overflow-hidden flex flex-col justify-end space-y-2">
            {terminalLines.map((line, i) => (
              <motion.div key={i} initial={{ opacity: 0, x: -10 }} animate={{ opacity: 1, x: 0 }} className="text-emerald-400/80">
                {line}
              </motion.div>
            ))}
          </div>
        </div>
      </div>

      {/* 🔴 RIGHT PANEL: DYNAMIC AUTHENTICATION FLOW */}
      <div className="w-full lg:w-1/2 flex items-center justify-center p-8 relative">
        <div className="w-full max-w-md relative z-10">
          
          <AnimatePresence mode="wait">
            <motion.div 
              key={isRegistering ? "register" : "login"} 
              initial={{ opacity: 0, y: 20 }} 
              animate={{ opacity: 1, y: 0 }} 
              exit={{ opacity: 0, y: -20 }} 
              transition={{ duration: 0.3 }}
              className="bg-zinc-950 border border-zinc-800 p-8 rounded-3xl shadow-2xl"
            >
              <div className="text-center mb-8">
                <h2 className="text-3xl font-bold text-white tracking-tight">
                  {isRegistering ? 'Create a demo account' : 'Sign in'}
                </h2>
                <p className="text-zinc-500 text-sm mt-2 flex items-center justify-center gap-2">
                  <ShieldCheck className="w-4 h-4 text-emerald-500" /> 
                  {isRegistering ? 'Do not reuse a real password' : 'Demo bank, no real money'}
                </p>
              </div>

              <form onSubmit={handleSubmit} className="space-y-5">
                {(error || passkeyError) && (
                  <motion.div role="alert" initial={{ opacity: 0, scale: 0.95 }} animate={{ opacity: 1, scale: 1 }} className="bg-red-500/10 border border-red-500/20 text-red-400 text-sm p-4 rounded-xl flex items-center gap-3">
                    <AlertTriangle size={16} className="shrink-0" /> {error || passkeyError}
                  </motion.div>
                )}

                <div className="space-y-1.5">
                  <label htmlFor="username" className="text-xs font-bold text-zinc-500 uppercase tracking-widest ml-1">Username</label>
                  <div className="relative group">
                    <div className="absolute inset-y-0 left-0 pl-4 flex items-center pointer-events-none">
                      <User className="h-5 w-5 text-zinc-600 group-focus-within:text-emerald-500 transition-colors" />
                    </div>
                    <input id="username" type="text" autoComplete="username" value={username} onChange={(e) => { setUsername(e.target.value); if (phrase !== null) startOver(); }} className="w-full bg-black border border-zinc-800 rounded-xl py-3.5 pl-11 pr-4 text-white placeholder-zinc-700 focus:outline-none focus:border-emerald-500 focus:ring-1 focus:ring-emerald-500 transition-all" placeholder={isRegistering ? 'Choose a username' : 'Your username'} required />
                  </div>
                </div>

                {!isRegistering && phrase !== null && (
                  <div className="bg-emerald-500/5 border border-emerald-500/20 rounded-xl px-4 py-3">
                    <p className="text-[10px] text-zinc-500 uppercase tracking-widest font-bold">Your security phrase</p>
                    <p data-testid="security-phrase" className="text-emerald-400 font-bold">{phrase}</p>
                    <p className="text-xs text-zinc-500 mt-1">Not the phrase you know? Do not enter your password.</p>
                  </div>
                )}

                {!awaitingUsername && (
                <div className="space-y-1.5">
                  <label htmlFor="password" className="text-xs font-bold text-zinc-500 uppercase tracking-widest ml-1">Password</label>
                  <div className="relative group">
                    <div className="absolute inset-y-0 left-0 pl-4 flex items-center pointer-events-none">
                      <Lock className="h-5 w-5 text-zinc-600 group-focus-within:text-emerald-500 transition-colors" />
                    </div>
                    <input id="password" type={showPassword ? "text" : "password"} autoComplete={isRegistering ? "new-password" : "current-password"} minLength={isRegistering ? MIN_PASSWORD_LENGTH : undefined} autoFocus={!isRegistering} value={password} onChange={(e) => setPassword(e.target.value)} className="w-full bg-black border border-zinc-800 rounded-xl py-3.5 pl-11 pr-12 text-white placeholder-zinc-700 focus:outline-none focus:border-emerald-500 focus:ring-1 focus:ring-emerald-500 transition-all" placeholder={isRegistering ? 'Choose a password' : 'Your password'} required />
                    <button type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? 'Hide password' : 'Show password'} className="absolute inset-y-0 right-0 pr-4 flex items-center text-zinc-600 hover:text-white transition-colors">
                      {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
                    </button>
                  </div>
                  {isRegistering && <p className="text-xs text-zinc-500 ml-1">At least {MIN_PASSWORD_LENGTH} characters.</p>}
                </div>
                )}

                {isRegistering && !needsTotp && (
                  <motion.div initial={{ opacity: 0, height: 0 }} animate={{ opacity: 1, height: 'auto' }} className="space-y-1.5 overflow-hidden">
                    <label htmlFor="confirm-password" className="text-xs font-bold text-zinc-500 uppercase tracking-widest ml-1">Confirm password</label>
                    <div className="relative group">
                      <div className="absolute inset-y-0 left-0 pl-4 flex items-center pointer-events-none">
                        <Lock className="h-5 w-5 text-zinc-600 group-focus-within:text-emerald-500 transition-colors" />
                      </div>
                      <input id="confirm-password" type="password" autoComplete="new-password" value={confirmPassword} onChange={(e) => setConfirmPassword(e.target.value)} className="w-full bg-black border border-zinc-800 rounded-xl py-3.5 pl-11 pr-4 text-white placeholder-zinc-700 focus:outline-none focus:border-emerald-500 focus:ring-1 focus:ring-emerald-500 transition-all" placeholder="Type it again" required={!needsTotp && isRegistering} />
                    </div>
                  </motion.div>
                )}

                {/* TOTP Field */}
                <AnimatePresence>
                  {needsTotp && (
                    <motion.div 
                      initial={{ opacity: 0, height: 0 }} 
                      animate={{ opacity: 1, height: 'auto' }} 
                      exit={{ opacity: 0, height: 0 }}
                      className="space-y-1.5 overflow-hidden mt-4"
                    >
                      <label htmlFor="second-factor" className="text-xs font-bold text-emerald-500 uppercase tracking-widest ml-1">{useRecoveryCode ? 'Recovery code' : 'Code from your authenticator app'}</label>
                      <div className="relative group">
                        <div className="absolute inset-y-0 left-0 pl-4 flex items-center pointer-events-none">
                          <KeyRound className="h-5 w-5 text-emerald-500" />
                        </div>
                        <input
                          id="second-factor"
                          type="text"
                          inputMode={useRecoveryCode ? 'text' : 'numeric'}
                          autoComplete="one-time-code"
                          maxLength={useRecoveryCode ? 19 : 6}
                          value={totpCode}
                          onChange={(e) => setTotpCode(useRecoveryCode ? e.target.value : e.target.value.replace(/\D/g, ''))}
                          className="w-full bg-emerald-950/20 border border-emerald-500/30 rounded-xl py-3.5 pl-11 pr-4 text-emerald-400 placeholder-emerald-900/50 focus:outline-none focus:border-emerald-500 focus:ring-1 focus:ring-emerald-500 transition-all font-mono tracking-widest text-center"
                          placeholder={useRecoveryCode ? 'xxxx-xxxx-xxxx-xxxx' : '000000'}
                          autoFocus
                          required
                        />
                      </div>
                      <button type="button" onClick={() => { setUseRecoveryCode(!useRecoveryCode); setTotpCode(''); }} className="text-xs text-zinc-400 hover:text-emerald-400 ml-1">
                        {useRecoveryCode ? 'Use the authenticator app' : 'Lost your phone? Use a recovery code'}
                      </button>
                    </motion.div>
                  )}
                </AnimatePresence>

                <button type="submit" disabled={isLoading || !username || (!awaitingUsername && !password) || (needsTotp && !codeComplete)} className="w-full bg-emerald-600 hover:bg-emerald-500 text-white font-bold py-4 rounded-xl shadow-[0_0_20px_rgba(16,185,129,0.2)] flex items-center justify-center gap-2 mt-4 disabled:opacity-50 disabled:cursor-not-allowed transition-all">
                  {isLoading ? "Please wait..." : needsTotp ? <>Check code <ShieldCheck className="w-5 h-5" /></> : isRegistering ? <>Create account <UserPlus className="w-5 h-5" /></> : awaitingUsername ? <>Continue <ArrowRight className="w-5 h-5" /></> : <>Sign in <ArrowRight className="w-5 h-5" /></>}
                </button>

                <div className="relative mt-8">
                  <div className="absolute inset-0 flex items-center"><div className="w-full border-t border-zinc-800"></div></div>
                  <div className="relative flex justify-center text-xs">
                    <span className="bg-zinc-950 px-4 text-zinc-600 font-bold uppercase tracking-widest">Or</span>
                  </div>
                </div>

                {!isRegistering && webAuthnSupported && (
                  <button type="button" onClick={handlePasskeyLogin} disabled={!username} className="w-full bg-zinc-900 border border-zinc-800 hover:bg-zinc-800 hover:border-zinc-700 text-white font-bold py-3.5 rounded-xl flex items-center justify-center gap-2 transition-all mt-4">
                    <Fingerprint className="w-5 h-5 text-emerald-500" />
                    Sign in with a passkey
                  </button>
                )}

                <div className="text-center mt-6">
                  <button type="button" onClick={toggleMode} className="text-sm font-bold text-zinc-400 hover:text-emerald-400 transition-colors flex items-center justify-center gap-2 w-full">
                    {isRegistering ? <><LogIn size={16}/> Back to sign in</> : <><UserPlus size={16}/> Create a demo account</>}
                  </button>
                </div>
              </form>
            </motion.div>
          </AnimatePresence>

          <div className="mt-4">
            <BusinessAppLink />
          </div>

        </div>
      </div>
    </div>
  );
};

export default Login;
import { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { useQuery } from '@tanstack/react-query';
import {
  AlertTriangle, ArrowLeft, CheckCircle2, ChevronRight, Circle, Gauge, Globe, LogOut, Save, Shield, ShieldCheck, User,
} from 'lucide-react';
import api from '../api/axiosClient';
import { useControls } from '../api/queries';
import { updateSession } from '../api/session';
import { useAuth } from '../context/authContext';
import { useGlobal } from '../context/preferences';
import { spring, stepVariants, useMotionAllowed } from '../design/motion';
import TwoFactorPanel from '../components/security/TwoFactorPanel';
import PasskeyPanel from '../components/security/PasskeyPanel';
import PasswordPanel from '../components/security/PasswordPanel';
import SessionPanel from '../components/security/SessionPanel';
import { FreezePanel } from '../components/security/FreezePanel';
import LimitsPanel from '../components/security/LimitsPanel';
import LanguageSelector from '../components/layout/LanguageSelector';
import Card from '../components/ui/Card';

const ALL_TABS = [
  { id: 'profile', icon: User, label: 'Profile Details' },
  { id: 'security', icon: Shield, label: 'Security & MFA' },
  { id: 'limits', icon: Gauge, label: 'Your limits' },
  { id: 'sessions', icon: LogOut, label: 'Sessions' },
  { id: 'language', icon: Globe, label: 'Language' },
];

const wide = () => typeof window === 'undefined' || window.matchMedia?.('(min-width: 768px)').matches !== false;

/** Jumps to a panel further down the security section and puts focus there. */
const goTo = (id) => (event) => {
  event.preventDefault();
  const target = document.getElementById(id);
  target?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  target?.focus({ preventScroll: true });
};

/** What is set up and what is not, with a way to each. */
const Checklist = ({ phrase }) => {
  const methods = useQuery({
    queryKey: ['approval-methods'],
    queryFn: async () => (await api.get('/api/approvals/methods')).data,
    staleTime: 0,
  });
  const items = [
    { label: 'Passkey', done: methods.data?.passkey, target: 'security-passkeys' },
    { label: 'Authenticator app', done: methods.data?.totp, target: 'security-2fa' },
    { label: 'Security phrase', done: Boolean(phrase), target: 'security-phrase' },
    { label: 'Recovery codes', done: methods.data?.totp, target: 'security-2fa' },
  ];
  const done = items.filter((item) => item.done).length;
  return (
    <div className="rounded-card border border-line bg-noir/60 p-5">
      <div className="flex items-center justify-between gap-3">
        <p className="font-medium text-ivory">Your protection</p>
        <p className="numerals text-sm text-ivory-2">{methods.data ? `${done} of ${items.length} in place` : '…'}</p>
      </div>
      <div className="mt-3 h-1.5 overflow-hidden rounded-full bg-white/[0.06]" aria-hidden="true">
        <motion.div className="h-full rounded-full bg-gradient-to-r from-gold-deep to-gold-light" initial={false} animate={{ width: `${(done / items.length) * 100}%` }} transition={spring} />
      </div>
      <ul className="mt-4 grid gap-2 sm:grid-cols-2">
        {items.map((item) => (
          <li key={item.label} className="flex min-h-[44px] items-center justify-between gap-3 rounded-xl border border-line bg-white/[0.02] px-3">
            <span className="flex items-center gap-2 text-sm text-ivory">
              {item.done
                ? <CheckCircle2 size={16} aria-hidden="true" className="text-jade" />
                : <Circle size={16} aria-hidden="true" className="text-ivory-3" />}
              {item.label}
              <span className="sr-only">{item.done ? ': in place' : ': not set up'}</span>
            </span>
            {methods.data && !item.done && (
              <a href={`#${item.target}`} onClick={goTo(item.target)} className="text-xs font-semibold text-gold underline-offset-4 hover:underline">
                Set up<span className="sr-only"> {item.label.toLowerCase()}</span>
              </a>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
};

const Settings = () => {
  const { user } = useAuth();
  const { privacyMode } = useGlobal();
  const controls = useControls();
  const allowed = useMotionAllowed();
  const TABS = ALL_TABS.filter((tab) => tab.id !== 'limits' || controls.ownLimits);
  const username = user?.username ?? '';
  // On a phone, the sections are a list that opens each one
  const [activeTab, setActiveTab] = useState(() => (wide() ? 'profile' : null));
  const [phraseInput, setPhraseInput] = useState(user?.antiPhishingPhrase ?? '');
  const [phrasePassword, setPhrasePassword] = useState('');
  const [phraseStatus, setPhraseStatus] = useState(null); // 'success' | 'error' | null
  const [phraseError, setPhraseError] = useState('');
  const [phraseSaving, setPhraseSaving] = useState(false);

  const savePhrase = async () => {
    const phrase = phraseInput.trim();
    if (!phrase || !phrasePassword) return;
    setPhraseSaving(true);
    setPhraseStatus(null);
    try {
      await api.put('/api/auth/anti-phishing', { phrase, password: phrasePassword });
      setPhrasePassword('');
      updateSession({ antiPhishingPhrase: phrase });
      setPhraseStatus('success');
    } catch (err) {
      setPhraseError(err.response?.data?.message || 'Failed to save. Try again.');
      setPhraseStatus('error');
    } finally {
      setPhraseSaving(false);
    }
  };

  const shownName = privacyMode && username.length > 2 ? `${username[0]}••••${username[username.length - 1]}` : username;
  const active = TABS.find((tab) => tab.id === activeTab);

  return (
    <div className="mx-auto w-full max-w-[1200px] space-y-6 p-4 sm:p-6 lg:p-8">
      <Card className="flex items-center gap-5 p-6">
        <span aria-hidden="true" className="grid h-16 w-16 shrink-0 place-items-center rounded-full border border-gold/50 bg-gradient-to-br from-gold/30 to-gold-deep/5 font-display text-3xl uppercase text-gold-light shadow-glow-gold">
          {username.charAt(0)}
        </span>
        <div className="min-w-0">
          <p className="eyebrow">Signed in as</p>
          <p className="break-all font-display text-2xl text-ivory">{shownName}</p>
        </div>
      </Card>

      <div className="flex flex-col gap-6 md:flex-row">
        <nav aria-label="Settings sections" className={`w-full shrink-0 md:block md:w-64 ${activeTab ? 'hidden' : ''}`}>
          <ul className="space-y-1">
            {TABS.map((tab) => {
              const chosen = activeTab === tab.id;
              const Icon = tab.icon;
              return (
                <li key={tab.id}>
                  <button
                    type="button"
                    aria-current={chosen ? 'true' : undefined}
                    onClick={() => setActiveTab(tab.id)}
                    className={`relative flex min-h-[48px] w-full items-center gap-3 rounded-xl px-4 text-left text-sm font-medium transition-colors duration-quick ${chosen ? 'text-ivory' : 'text-ivory-2 hover:bg-white/[0.04] hover:text-ivory'}`}
                  >
                    {chosen && <motion.span layoutId="settings-marker" transition={spring} aria-hidden="true" className="absolute inset-0 rounded-xl border border-gold/25 bg-gold/[0.08]" />}
                    <Icon size={18} aria-hidden="true" className={`relative ${chosen ? 'text-gold' : ''}`} />
                    <span className="relative flex-1">{tab.label}</span>
                    <ChevronRight size={16} aria-hidden="true" className="relative text-ivory-3 md:hidden" />
                  </button>
                </li>
              );
            })}
          </ul>
        </nav>

        <Card as="section" aria-label={active?.label} className={`min-h-[400px] min-w-0 flex-1 p-6 sm:p-8 ${activeTab ? '' : 'hidden md:block'}`}>
          <button type="button" onClick={() => setActiveTab(null)} className="btn btn-ghost btn-sm -ml-2 mb-3 md:hidden">
            <ArrowLeft size={16} aria-hidden="true" /> All settings
          </button>
          <AnimatePresence mode="wait" initial={false}>
            <motion.div key={activeTab ?? 'none'} custom={1} variants={stepVariants(allowed)} initial="initial" animate="animate" exit="exit">
              {activeTab === 'profile' && (
                <div className="space-y-6">
                  <h2 className="border-b border-line pb-4 font-display text-2xl text-ivory">Profile</h2>
                  <div>
                    <label htmlFor="profile-username" className="field-label">Username</label>
                    <input id="profile-username" type="text" readOnly value={username} className="field" />
                  </div>
                </div>
              )}

              {activeTab === 'security' && (
                <div className="space-y-4">
                  <h2 className="border-b border-line pb-4 font-display text-2xl text-ivory">Security</h2>
                  <Checklist phrase={user?.antiPhishingPhrase} />
                  <FreezePanel />

                  <div id="security-phrase" tabIndex={-1} className="scroll-mt-6 space-y-4 rounded-card border border-line bg-noir/60 p-5 outline-none">
                    <div>
                      <h3 className="flex items-center gap-2 font-medium text-ivory"><ShieldCheck size={18} aria-hidden="true" className="text-gold" /> Anti-Phishing Phrase</h3>
                      <p className="mt-1 text-sm text-ivory-2">Shown on the sign-in screen before you type your password. If it is wrong, you are on a fake site.</p>
                    </div>
                    <div className="flex flex-col gap-3 sm:flex-row">
                      <input type="text" aria-label="Anti-phishing phrase" value={phraseInput} onChange={(e) => setPhraseInput(e.target.value)} className="field min-w-0 flex-1" maxLength={40} />
                      <input type="password" aria-label="Your password" placeholder="Your password" autoComplete="current-password" value={phrasePassword} onChange={(e) => setPhrasePassword(e.target.value)} className="field min-w-0 flex-1" />
                      <button type="button" onClick={savePhrase} disabled={phraseSaving || !phraseInput.trim() || !phrasePassword} className="btn btn-gold">
                        {phraseSaving ? 'Saving...' : <><Save size={14} aria-hidden="true" /> Save</>}
                      </button>
                    </div>
                    {phraseStatus === 'success' && (
                      <p className="flex items-center gap-2 text-sm text-jade"><CheckCircle2 size={14} aria-hidden="true" /> Phrase saved.</p>
                    )}
                    {phraseStatus === 'error' && (
                      <p className="flex items-center gap-2 text-sm text-garnet"><AlertTriangle size={14} aria-hidden="true" /> {phraseError}</p>
                    )}
                  </div>

                  <PasswordPanel />
                  <TwoFactorPanel />
                  <PasskeyPanel />
                </div>
              )}

              {activeTab === 'limits' && <LimitsPanel />}

              {activeTab === 'sessions' && (
                <div className="space-y-4">
                  <h2 className="border-b border-line pb-4 font-display text-2xl text-ivory">Sessions</h2>
                  <p className="text-sm text-ivory-2">After nine and a half minutes without activity you are signed out here, with a 30-second warning first.</p>
                  <SessionPanel />
                </div>
              )}

              {activeTab === 'language' && (
                <div className="space-y-4">
                  <h2 className="border-b border-line pb-4 font-display text-2xl text-ivory">Language</h2>
                  <p className="text-sm text-ivory-2">The language of the menus and of Lisa, the assistant.</p>
                  <LanguageSelector />
                </div>
              )}
            </motion.div>
          </AnimatePresence>
        </Card>
      </div>
    </div>
  );
};

export default Settings;

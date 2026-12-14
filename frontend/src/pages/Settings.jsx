import { useState } from 'react';
import { motion } from 'framer-motion';
import { User, Shield, Save, ShieldCheck, AlertTriangle, CheckCircle2 } from 'lucide-react';
import api from '../api/axiosClient';
import { updateSession } from '../api/session';
import { useAuth } from '../context/authContext';
import TwoFactorPanel from '../components/security/TwoFactorPanel';
import PasskeyPanel from '../components/security/PasskeyPanel';
import PasswordPanel from '../components/security/PasswordPanel';
import SessionPanel from '../components/security/SessionPanel';

const TABS = [
  { id: 'profile', icon: <User size={18} />, label: 'Profile Details' },
  { id: 'security', icon: <Shield size={18} />, label: 'Security & MFA' },
];

const Settings = () => {
  const { user } = useAuth();
  const username = user?.username ?? '';
  const [activeTab, setActiveTab] = useState('profile');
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

  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} className="w-full max-w-[1200px] mx-auto p-4 sm:p-6 lg:p-8 space-y-8">
      <div className="flex items-center gap-4 bg-zinc-950 border border-zinc-800 p-8 rounded-3xl shadow-xl">
        <div className="w-20 h-20 bg-emerald-600 rounded-2xl flex items-center justify-center text-4xl font-black text-white uppercase shadow-inner">
          {username.charAt(0)}
        </div>
        <h1 className="text-3xl font-black text-white break-all">{username}</h1>
      </div>

      <div className="flex flex-col md:flex-row gap-8">
        <div className="w-full md:w-64 space-y-2">
          {TABS.map((tab) => (
            <button key={tab.id} type="button" onClick={() => setActiveTab(tab.id)} className={`w-full flex items-center gap-3 px-4 py-3 rounded-xl font-bold transition-all text-sm ${activeTab === tab.id ? 'bg-zinc-900 text-white border border-zinc-800' : 'text-zinc-500 hover:text-white hover:bg-zinc-900/50'}`}>
              {tab.icon} {tab.label}
            </button>
          ))}
        </div>

        <div className="flex-1 min-w-0 bg-zinc-950 border border-zinc-800 rounded-3xl p-6 sm:p-8 shadow-xl min-h-[400px]">
          {activeTab === 'profile' && (
            <div className="space-y-6">
              <h3 className="text-xl font-bold text-white border-b border-zinc-800 pb-4">Profile</h3>
              <div className="space-y-2">
                <label htmlFor="profile-username" className="text-xs font-bold text-zinc-500 uppercase">Username</label>
                <input id="profile-username" type="text" readOnly value={username} className="w-full bg-black border border-zinc-800 rounded-xl px-4 py-3 text-zinc-400 focus:outline-none" />
              </div>
            </div>
          )}

          {activeTab === 'security' && (
            <div className="space-y-4">
              <h3 className="text-xl font-bold text-white border-b border-zinc-800 pb-4">Security</h3>

              <div className="bg-black border border-zinc-800 p-5 rounded-2xl space-y-4">
                <div>
                  <h4 className="text-white font-bold flex items-center gap-2"><ShieldCheck className="text-emerald-500" size={18} /> Anti-Phishing Phrase</h4>
                  <p className="text-sm text-zinc-500 mt-1">Shown on the sign-in screen before you type your password. If it is wrong, you are on a fake site.</p>
                </div>
                <div className="flex flex-col sm:flex-row gap-3">
                  <input type="text" aria-label="Anti-phishing phrase" value={phraseInput} onChange={(e) => setPhraseInput(e.target.value)} className="flex-1 min-w-0 bg-zinc-950 border border-zinc-700 rounded-xl px-4 py-3 text-white text-sm focus:outline-none focus:border-emerald-500" maxLength={40} />
                  <input type="password" aria-label="Your password" placeholder="Your password" autoComplete="current-password" value={phrasePassword} onChange={(e) => setPhrasePassword(e.target.value)} className="flex-1 min-w-0 bg-zinc-950 border border-zinc-700 rounded-xl px-4 py-3 text-white text-sm focus:outline-none focus:border-emerald-500" />
                  <button type="button" onClick={savePhrase} disabled={phraseSaving || !phraseInput.trim() || !phrasePassword} className="bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-5 py-3 rounded-xl font-bold text-sm flex items-center gap-2">
                    {phraseSaving ? 'Saving...' : <><Save size={14} /> Save</>}
                  </button>
                </div>
                {phraseStatus === 'success' && (
                  <p className="text-emerald-400 text-sm flex items-center gap-2"><CheckCircle2 size={14} /> Phrase saved.</p>
                )}
                {phraseStatus === 'error' && (
                  <p className="text-red-400 text-sm flex items-center gap-2"><AlertTriangle size={14} /> {phraseError}</p>
                )}
              </div>

              <PasswordPanel />
              <TwoFactorPanel />
              <PasskeyPanel />
              <SessionPanel />
            </div>
          )}
        </div>
      </div>
    </motion.div>
  );
};

export default Settings;

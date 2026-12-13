import React, { lazy, Suspense, useState } from 'react';
import { BrowserRouter as Router, Routes, Route, Navigate, Link, useLocation } from 'react-router-dom';
import { 
  LogOut, LayoutDashboard, Wallet as WalletIcon, Activity, 
  Settings as SettingsIcon, Menu, X, ShieldCheck, FileText, Eye, EyeOff, Globe, ClipboardList
} from 'lucide-react';
import { motion, AnimatePresence } from 'framer-motion';
import { useTranslation } from 'react-i18next';
import './i18n';
import AntiPhishingBanner from './components/AntiPhishingBanner';
import BusinessAppLink from './components/BusinessAppLink';
import IdleCountdownModal from './components/IdleCountdownModal';
import LanguageSelector from './components/LanguageSelector';
import { useIdleTimeout } from './hooks/useIdleTimeout';
import { useLiveUpdates } from './hooks/useLiveUpdates';
import { useAuth } from './auth/context';
import { GlobalContext, useGlobal } from './global';


// Each screen is downloaded when it is first opened
const Login = lazy(() => import('./pages/Login'));
const Dashboard = lazy(() => import('./pages/Dashboard'));
const Wallet = lazy(() => import('./pages/Wallet'));
const Network = lazy(() => import('./pages/Network'));
const Contracts = lazy(() => import('./pages/Contracts'));
const Settings = lazy(() => import('./pages/Settings'));
const AccountActivity = lazy(() => import('./pages/AccountActivity'));
const ScheduledTransactions = lazy(() => import('./pages/ScheduledTransactions'));
const LisaAI = lazy(() => import('./components/LisaAI'));

const Spinner = () => (
  <div className="flex h-full items-center justify-center" role="status" aria-label="Loading">
    <div className="w-8 h-8 border-2 border-emerald-500 border-t-transparent rounded-full animate-spin" />
  </div>
);

const ProtectedRoute = ({ children }) => {
  const { isAuthenticated, restoring } = useAuth();
  if (restoring) return <Spinner />;
  if (!isAuthenticated) return <Navigate to="/login" replace />;
  return children;
};

const Sidebar = ({ isOpen, setIsOpen }) => {
  const { privacyMode, setPrivacyMode } = useGlobal();
  const location = useLocation();
  const { user, logout } = useAuth();
  const { t } = useTranslation();
  const currentUsername = user?.username || 'Guest';
  
  const displayUsername = privacyMode && currentUsername.length > 2 
    ? `${currentUsername[0]}********${currentUsername[currentUsername.length - 1]}`
    : currentUsername;
  
  if (location.pathname === '/login') return null;

  const navItems = [
    { path: '/dashboard', icon: <LayoutDashboard size={20} />, label: t('nav.dashboard') },
    { path: '/wallet', icon: <WalletIcon size={20} />, label: t('nav.wallet') },
    { path: '/network', icon: <Activity size={20} />, label: t('nav.network') },
    { path: '/contracts', icon: <FileText size={20} />, label: t('nav.contracts') },
    { path: '/schedules', icon: <Globe size={20} />, label: t('nav.schedules') },
    { path: '/activity', icon: <ClipboardList size={20} />, label: t('nav.activity') },
  ];

  return (
    <>
      <AnimatePresence>
        {isOpen && <motion.div initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} onClick={() => setIsOpen(false)} className="fixed inset-0 bg-black/80 z-40 lg:hidden backdrop-blur-sm" />}
      </AnimatePresence>

      <motion.nav className={`fixed lg:static top-0 left-0 h-screen w-72 bg-zinc-950 border-r border-zinc-800 flex flex-col z-50 transform transition-transform duration-300 ${isOpen ? 'translate-x-0' : '-translate-x-full lg:translate-x-0'}`}>
        <div className="px-6 py-4 flex items-center justify-between border-b border-zinc-800/50">
          <div>
            <h1 className="text-2xl font-black text-white tracking-widest flex items-center gap-2">GLOBAL<span className="text-emerald-500">ATM</span></h1>
            <p className="text-[10px] text-zinc-400 uppercase tracking-widest font-bold mt-1 flex items-center gap-1.5"><ShieldCheck size={12} className="text-emerald-500" /> Demo bank</p>
          </div>
          <button onClick={() => setIsOpen(false)} className="lg:hidden text-zinc-400 hover:text-white p-2 bg-zinc-900 rounded-lg"><X size={20} /></button>
        </div>

        <div className="flex-1 min-h-0 overflow-y-auto hide-scrollbar">
        <div className="px-4 py-4 space-y-1">
          <p className="text-xs font-bold text-zinc-600 uppercase tracking-widest px-4 mb-2">{t('nav.menu')}</p>
          {navItems.map((item) => (
            <Link key={item.path} to={item.path} onClick={() => setIsOpen(false)} className={`flex items-center gap-4 px-4 py-2.5 rounded-xl text-sm font-bold transition-all ${location.pathname === item.path ? 'bg-emerald-500/10 text-emerald-400 border-l-2 border-emerald-500 shadow-inner' : 'text-zinc-500 hover:text-zinc-200 hover:bg-zinc-900'}`}>
              {item.icon} {item.label}
            </Link>
          ))}
          <div className="pt-2"><BusinessAppLink /></div>
        </div>

        {/* Anti-Phishing Banner */}
        <AntiPhishingBanner />

        {/* Language Selector */}
        <LanguageSelector />
        </div>

        <div className="p-4 border-t border-zinc-800 bg-black/50 space-y-1">
          <div className="flex items-center gap-3 mb-2 p-3 bg-zinc-900 border border-zinc-800 rounded-xl">
            <div className="w-10 h-10 rounded-lg bg-emerald-600 flex items-center justify-center font-bold text-white uppercase shadow-inner">{currentUsername.charAt(0)}</div>
            <div className="overflow-hidden flex-1">
              <p className="text-sm font-bold text-white truncate">{displayUsername}</p>
              <p className="text-xs text-zinc-500 font-mono">Account holder</p>
            </div>
            <button 
              onClick={() => setPrivacyMode(!privacyMode)} 
              className={`p-1.5 rounded-lg transition-colors ${privacyMode ? 'bg-emerald-500/20 text-emerald-500' : 'bg-black/50 border border-zinc-800 text-zinc-400 hover:text-white'}`} 
              title="Toggle Privacy Mode"
            >
              {privacyMode ? <EyeOff size={16} /> : <Eye size={16} />}
            </button>
          </div>

          {/* 🔴 Now a functional link */}
          <Link to="/settings" onClick={() => setIsOpen(false)} className={`flex w-full items-center gap-3 px-4 py-2.5 text-sm font-bold transition-all rounded-xl ${location.pathname === '/settings' ? 'bg-emerald-500/10 text-emerald-400 border border-emerald-500/20' : 'text-zinc-500 hover:text-white hover:bg-zinc-900'}`}>
            <SettingsIcon size={20} /> {t('nav.settings')}
          </Link>
          <button onClick={logout} className="flex w-full items-center gap-3 px-4 py-2.5 text-sm font-bold text-red-500 hover:bg-red-500/10 rounded-xl transition-all"><LogOut size={20} /> {t('nav.signOut')}</button>
        </div>
      </motion.nav>
    </>
  );
};

const App = () => {
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [privacyMode, setPrivacyMode] = useState(false);
  const { isAuthenticated, logout } = useAuth();

  const { showCountdown, countdown, resetTimer } = useIdleTimeout(isAuthenticated, logout);
  const live = useLiveUpdates(isAuthenticated);

  return (
    <GlobalContext.Provider value={{ privacyMode, setPrivacyMode, live }}>
      <Router>
        <div className="min-h-screen bg-black text-zinc-200 selection:bg-emerald-500/30 font-sans flex overflow-hidden">
          <Sidebar isOpen={sidebarOpen} setIsOpen={setSidebarOpen} />
          
          <div className="flex-1 flex flex-col h-screen overflow-hidden">
            <div className="lg:hidden bg-zinc-950 border-b border-zinc-800 p-4 flex justify-between items-center z-30 shadow-md">
               <h1 className="text-lg font-black text-white tracking-widest flex items-center gap-1">GLOBAL<span className="text-emerald-500">ATM</span></h1>
               {isAuthenticated && <button onClick={() => setSidebarOpen(true)} aria-label="Open menu" className="text-zinc-400 p-2 bg-zinc-900 rounded-lg"><Menu size={20} /></button>}
            </div>

            <main className="flex-1 overflow-y-auto custom-scrollbar relative">
              <Suspense fallback={<Spinner />}>
              <Routes>
                <Route path="/login" element={<Login />} />
                <Route path="/dashboard" element={<ProtectedRoute><Dashboard /></ProtectedRoute>} />
                <Route path="/wallet" element={<ProtectedRoute><Wallet /></ProtectedRoute>} />
                <Route path="/network" element={<ProtectedRoute><Network /></ProtectedRoute>} />
                <Route path="/contracts" element={<ProtectedRoute><Contracts /></ProtectedRoute>} />
                <Route path="/schedules" element={<ProtectedRoute><ScheduledTransactions /></ProtectedRoute>} />
                <Route path="/settings" element={<ProtectedRoute><Settings /></ProtectedRoute>} />
                <Route path="/activity" element={<ProtectedRoute><AccountActivity /></ProtectedRoute>} />
                <Route path="*" element={<Navigate to="/dashboard" replace />} />
              </Routes>
              </Suspense>
            </main>
          </div>

          {isAuthenticated && <Suspense fallback={null}><LisaAI /></Suspense>}
        </div>
      </Router>

      {/* Idle Timeout Auto-Eject */}
      <IdleCountdownModal
        show={showCountdown}
        countdown={countdown}
        onStayLoggedIn={resetTimer}
      />
    </GlobalContext.Provider>
  );
};

export default App;
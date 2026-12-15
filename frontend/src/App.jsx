import React, { lazy, Suspense, useState } from 'react';
import { BrowserRouter as Router, Routes, Route, Navigate, Link, useLocation } from 'react-router-dom';
import {
  Bell, CalendarClock, ChevronsLeft, ChevronsRight, ClipboardList, Eye, EyeOff, LayoutDashboard, Link2,
  LogOut, Menu, Settings as SettingsIcon, X,
} from 'lucide-react';
import { motion, MotionConfig } from 'framer-motion';
import { useTranslation } from 'react-i18next';
import './i18n';
import AntiPhishingBanner from './components/session/AntiPhishingBanner';
import BusinessAppLink from './components/layout/BusinessAppLink';
import IdleCountdownModal from './components/session/IdleCountdownModal';
import LanguageSelector from './components/layout/LanguageSelector';
import { FreezeMenuButton } from './components/security/FreezePanel';
import PageTransition from './components/ui/PageTransition';
import Toaster from './components/ui/Toast';
import { spring } from './design/motion';
import { useIdleTimeout } from './hooks/useIdleTimeout';
import { useLiveUpdates } from './hooks/useLiveUpdates';
import { keepSessionAlive } from './api/axiosClient';
import { useAlerts, useControls, useNotices } from './api/queries';
import { useAuth } from './context/authContext';
import { GlobalContext, useGlobal } from './context/preferences';

// Each screen is downloaded when it is first opened
const Login = lazy(() => import('./pages/Login'));
const Dashboard = lazy(() => import('./pages/Dashboard'));
const Settings = lazy(() => import('./pages/Settings'));
const AccountActivity = lazy(() => import('./pages/AccountActivity'));
const Alerts = lazy(() => import('./pages/Alerts'));
const Connection = lazy(() => import('./pages/Connection'));
const ConnectScreen = lazy(() => import('./pages/connection/ConnectScreen'));
const StatusScreen = lazy(() => import('./pages/connection/StatusScreen'));
const LiveFlowScreen = lazy(() => import('./pages/connection/LiveFlowScreen'));
const CashflowScreen = lazy(() => import('./pages/connection/CashflowScreen'));
const HistoryScreen = lazy(() => import('./pages/connection/HistoryScreen'));
const ScheduledTransactions = lazy(() => import('./pages/ScheduledTransactions'));
const LisaAI = lazy(() => import('./components/assistant/LisaAI'));

const Spinner = () => (
  <div className="flex h-full min-h-[50vh] items-center justify-center" role="status" aria-label="Loading">
    <div className="h-9 w-9 rounded-full border-2 border-gold/80 border-t-transparent animate-spin" />
  </div>
);

const ProtectedRoute = ({ children }) => {
  const { isAuthenticated, restoring } = useAuth();
  if (restoring) return <Spinner />;
  if (!isAuthenticated) return <Navigate to="/login" replace />;
  return children;
};

/** The places in the app, in the order of the menu. */
const usePlaces = () => {
  const { t } = useTranslation();
  const { isAuthenticated } = useAuth();
  // Security alerts and notices are one count: both are waiting to be looked at
  const controls = useControls();
  const unseen = (useAlerts({}, isAuthenticated).data?.unacknowledged ?? 0)
    + (useNotices({}, isAuthenticated && controls.notices).data?.unseen ?? 0);
  return [
    { path: '/dashboard', icon: LayoutDashboard, label: t('nav.dashboard'), short: t('nav.home') },
    { path: '/schedules', icon: CalendarClock, label: t('nav.schedules'), short: t('nav.schedulesShort') },
    { path: '/activity', icon: ClipboardList, label: t('nav.activity') },
    { path: '/alerts', icon: Bell, label: t('nav.alerts'), badge: unseen },
    // Only where the deployment has the link to Dueflow switched on
    ...(controls.integration ? [{ path: '/connection', icon: Link2, label: t('nav.connection') }] : []),
    { path: '/settings', icon: SettingsIcon, label: t('nav.settings') },
  ];
};

/** A place is current on its own path and on every path under it (the connection has five screens). */
const isHere = (pathname, path) => pathname === path || pathname.startsWith(`${path}/`);

const Count = ({ value }) => (value > 0
  ? <span className="ml-auto min-w-5 rounded-full bg-ochre px-1.5 py-0.5 text-center text-[11px] font-bold leading-4 text-gold-ink" aria-label={`${value} not yet seen`}>{value}</span>
  : null);

const Brand = ({ compact }) => (
  <span className="flex items-baseline gap-1.5 font-display text-xl tracking-tight text-ivory">
    {compact ? <span className="gold-text text-2xl font-semibold">G</span> : <>Global <span className="gold-text font-semibold">ATM</span></>}
  </span>
);

/** Desktop: a glass rail on the left, 264 px wide or 76 px with icons only. */
const Rail = () => {
  const { t } = useTranslation();
  const location = useLocation();
  const { user, logout } = useAuth();
  const { privacyMode } = useGlobal();
  const places = usePlaces();
  const [collapsed, setCollapsed] = useState(() => localStorage.getItem('atm_rail') === 'collapsed');
  const name = user?.username || '';
  const shownName = privacyMode && name.length > 2 ? `${name[0]}••••${name[name.length - 1]}` : name;

  const toggle = () => {
    localStorage.setItem('atm_rail', collapsed ? 'open' : 'collapsed');
    setCollapsed(!collapsed);
  };

  return (
    <nav aria-label={t('nav.menu')} className={`glass relative z-20 hidden h-screen shrink-0 flex-col border-y-0 border-l-0 transition-[width] duration-base ease-out lg:flex ${collapsed ? 'w-[76px]' : 'w-[264px]'}`}>
      <div className={`flex items-center gap-2 px-5 pb-4 pt-6 ${collapsed ? 'justify-center px-0' : 'justify-between'}`}>
        <div className="min-w-0">
          <Brand compact={collapsed} />
          {!collapsed && <p className="eyebrow mt-1">{t('nav.demoBank')}</p>}
        </div>
      </div>

      <div className="hide-scrollbar flex-1 overflow-y-auto px-3">
        <ul className="space-y-1">
          {places.map(({ path, icon: Icon, label, badge }) => {
            const active = isHere(location.pathname, path);
            return (
              <li key={path}>
                <Link
                  to={path}
                  title={collapsed ? label : undefined}
                  aria-current={active ? 'page' : undefined}
                  className={`relative flex min-h-[44px] items-center gap-3 rounded-xl px-3 text-sm font-medium transition-colors duration-quick ${collapsed ? 'justify-center' : ''} ${active ? 'text-ivory' : 'text-ivory-2 hover:bg-white/[0.04] hover:text-ivory'}`}
                >
                  {active && (
                    <motion.span layoutId="rail-marker" transition={spring} aria-hidden="true" className="absolute inset-0 rounded-xl border border-gold/25 bg-gradient-to-r from-gold/[0.14] to-gold/[0.02]">
                      <span className="absolute left-0 top-2 bottom-2 w-[3px] rounded-full bg-gold shadow-[0_0_12px_rgba(216,183,110,0.8)]" />
                    </motion.span>
                  )}
                  <Icon size={20} strokeWidth={1.75} aria-hidden="true" className={`relative shrink-0 ${active ? 'text-gold' : ''}`} />
                  <span className={`relative truncate ${collapsed ? 'sr-only' : ''}`}>{label}</span>
                  {badge > 0 && (collapsed
                    ? <span className="absolute right-2 top-2 h-2 w-2 rounded-full bg-ochre" aria-label={`${badge} not yet seen`} />
                    : <span className="relative ml-auto"><Count value={badge} /></span>)}
                </Link>
              </li>
            );
          })}
        </ul>
        {!collapsed && (
          <div className="mt-5 space-y-3 pb-4">
            <BusinessAppLink />
            <AntiPhishingBanner />
          </div>
        )}
      </div>

      <div className="space-y-2 border-t border-line p-3">
        {!collapsed && (
          <div className="flex items-center gap-3 rounded-xl px-2 py-2">
            <span aria-hidden="true" className="grid h-9 w-9 shrink-0 place-items-center rounded-full border border-gold/40 bg-gradient-to-br from-gold/30 to-gold-deep/10 font-display text-base uppercase text-gold-light">{name.charAt(0)}</span>
            <span className="min-w-0">
              <span className="block truncate text-sm font-medium text-ivory">{shownName}</span>
              <span className="block text-xs text-ivory-3">{t('nav.accountHolder')}</span>
            </span>
          </div>
        )}
        <button type="button" onClick={logout} title={collapsed ? t('nav.signOut') : undefined} className={`btn btn-ghost w-full text-garnet hover:text-garnet ${collapsed ? 'btn-icon' : 'justify-start'}`}>
          <LogOut size={18} aria-hidden="true" /> <span className={collapsed ? 'sr-only' : ''}>{t('nav.signOut')}</span>
        </button>
        <button type="button" onClick={toggle} aria-label={collapsed ? t('nav.expand') : t('nav.collapse')} className={`btn btn-ghost btn-sm w-full text-ivory-3 ${collapsed ? '' : 'justify-start'}`}>
          {collapsed ? <ChevronsRight size={16} aria-hidden="true" /> : <><ChevronsLeft size={16} aria-hidden="true" /> {t('nav.collapse')}</>}
        </button>
      </div>
    </nav>
  );
};

/** The live connection: a breathing dot while updates arrive. */
const LiveDot = () => {
  const { t } = useTranslation();
  const { live } = useGlobal();
  return (
    <span role="status" className="flex items-center gap-2 rounded-full border border-line bg-white/[0.03] px-3 py-1.5 text-xs font-medium text-ivory-2">
      <span aria-hidden="true" className={`h-2 w-2 rounded-full ${live ? 'bg-jade animate-[pulse-dot_2.4s_ease-in-out_infinite]' : 'bg-ivory-3'}`} />
      {/* On phones the dot speaks for itself, so that the screen's name has room */}
      <span className="sr-only sm:not-sr-only">{live ? t('nav.live') : t('nav.connecting')}</span>
    </span>
  );
};

const PrivacyToggle = () => {
  const { t } = useTranslation();
  const { privacyMode, setPrivacyMode } = useGlobal();
  const label = privacyMode ? t('nav.showAmounts') : t('nav.hideAmounts');
  return (
    <button type="button" onClick={() => setPrivacyMode(!privacyMode)} aria-pressed={privacyMode} aria-label={label} title={label} className={`btn btn-icon btn-sm ${privacyMode ? 'btn-glass text-gold' : 'btn-ghost'}`}>
      {privacyMode ? <EyeOff size={18} aria-hidden="true" /> : <Eye size={18} aria-hidden="true" />}
    </button>
  );
};

/** The screen's name (its one h1), the live dot, privacy and, on wide screens, the language. */
const TopBar = () => {
  const location = useLocation();
  const places = usePlaces();
  const title = places.find((place) => isHere(location.pathname, place.path))?.label ?? '';
  return (
    <header className="relative z-20 flex items-center justify-between gap-3 border-b border-line bg-noir/40 px-4 py-3 backdrop-blur-md sm:px-6 lg:px-8">
      <div className="flex min-w-0 items-center gap-3">
        <span className="lg:hidden"><Brand compact /></span>
        <h1 className="truncate font-display text-xl text-ivory sm:text-2xl">{title}</h1>
      </div>
      <div className="flex items-center gap-2">
        <LiveDot />
        <PrivacyToggle />
        <div className="hidden lg:block"><LanguageSelector compact /></div>
      </div>
    </header>
  );
};

/** Phones: a bottom bar within thumb reach, and a sheet with the rest. */
const BottomBar = () => {
  const { t } = useTranslation();
  const location = useLocation();
  const { logout } = useAuth();
  const places = usePlaces();
  const [open, setOpen] = useState(false);
  const inBar = places.filter((place) => ['/dashboard', '/schedules', '/alerts'].includes(place.path));
  const inSheet = places.filter((place) => ['/activity', '/connection', '/settings'].includes(place.path));
  const close = () => setOpen(false);

  return (
    <div className="lg:hidden">
      {open && <button type="button" aria-hidden="true" tabIndex={-1} onClick={close} className="fixed inset-0 z-40 bg-black/60 backdrop-blur-sm" />}

      {/* Always there, below the screen until opened, so the page never jumps when it opens */}
      <div
        inert={!open}
        onKeyDown={(event) => event.key === 'Escape' && close()}
        className={`glass glass-edge fixed inset-x-0 bottom-0 z-50 max-h-[85vh] overflow-y-auto rounded-t-dialog px-4 pb-8 pt-3 transition-[transform,visibility] duration-base ease-out ${open ? 'visible translate-y-0' : 'invisible translate-y-full'}`}
      >
        <div className="mx-auto mb-3 h-1 w-10 rounded-full bg-white/20" aria-hidden="true" />
        <div className="mb-3 flex items-center justify-between">
          <Brand />
          <button type="button" onClick={close} aria-label={t('nav.closeMenu')} className="btn btn-ghost btn-icon btn-sm"><X size={18} aria-hidden="true" /></button>
        </div>
        <ul className="space-y-1">
          {inSheet.map(({ path, icon: Icon, label }) => (
            <li key={path}>
              <Link to={path} onClick={close} aria-current={isHere(location.pathname, path) ? 'page' : undefined} className={`flex min-h-[48px] items-center gap-3 rounded-xl px-3 text-base ${isHere(location.pathname, path) ? 'bg-gold/10 text-ivory' : 'text-ivory-2'}`}>
                <Icon size={20} strokeWidth={1.75} aria-hidden="true" className={isHere(location.pathname, path) ? 'text-gold' : ''} /> {label}
              </Link>
            </li>
          ))}
        </ul>
        <div className="mt-4 space-y-3">
          <BusinessAppLink />
          <AntiPhishingBanner />
          <FreezeMenuButton />
          <LanguageSelector />
          <button type="button" onClick={logout} className="btn btn-danger w-full"><LogOut size={18} aria-hidden="true" /> {t('nav.signOut')}</button>
        </div>
      </div>

      <nav aria-label={t('nav.menu')} className="glass fixed inset-x-0 bottom-0 z-30 border-x-0 border-b-0 pb-[env(safe-area-inset-bottom)]">
        <ul className="grid grid-cols-4">
          {inBar.map(({ path, icon: Icon, label, short, badge }) => {
            const active = location.pathname === path;
            return (
              <li key={path}>
                <Link to={path} aria-current={active ? 'page' : undefined} className={`relative flex min-h-[60px] flex-col items-center justify-center gap-1 text-[11px] font-medium ${active ? 'text-gold' : 'text-ivory-2'}`}>
                  {active && <motion.span layoutId="bar-marker" transition={spring} aria-hidden="true" className="absolute top-0 h-[3px] w-10 rounded-full bg-gold shadow-[0_0_12px_rgba(216,183,110,0.8)]" />}
                  <span className="relative">
                    <Icon size={22} strokeWidth={1.75} aria-hidden="true" />
                    {badge > 0 && <span className="absolute -right-2.5 -top-1.5 min-w-4 rounded-full bg-ochre px-1 text-center text-[10px] font-bold leading-4 text-gold-ink" aria-label={`${badge} not yet seen`}>{badge}</span>}
                  </span>
                  <span className="max-w-full truncate px-1">{short || label}</span>
                </Link>
              </li>
            );
          })}
          <li>
            <button type="button" onClick={() => setOpen(true)} aria-label={t('nav.openMenu')} aria-expanded={open} className="flex min-h-[60px] w-full flex-col items-center justify-center gap-1 text-[11px] font-medium text-ivory-2">
              <Menu size={22} strokeWidth={1.75} aria-hidden="true" />
              <span aria-hidden="true">{t('nav.more')}</span>
            </button>
          </li>
        </ul>
      </nav>
    </div>
  );
};

const Shell = () => {
  const { t } = useTranslation();
  const location = useLocation();
  const { isAuthenticated } = useAuth();
  const framed = isAuthenticated && location.pathname !== '/login';

  return (
    <div className="relative flex min-h-screen overflow-hidden font-sans text-ivory">
      <div className="ambient" aria-hidden="true" />
      <a href="#content" className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-[600] focus:rounded-lg focus:bg-gold focus:px-4 focus:py-2 focus:text-gold-ink">{t('nav.skip')}</a>
      {framed && <Rail />}

      <div className="relative z-10 flex h-screen min-w-0 flex-1 flex-col overflow-hidden">
        {framed && <TopBar />}
        <main id="content" className={`custom-scrollbar relative flex-1 overflow-y-auto ${framed ? 'pb-24 lg:pb-0' : ''}`}>
          <Suspense fallback={<Spinner />}>
            {/* Keyed by the first part of the path, so moving between a place's own screens does not start it over */}
            <PageTransition key={location.pathname.split('/')[1]} className="min-h-full">
              <Routes location={location}>
                <Route path="/login" element={<Login />} />
                <Route path="/dashboard" element={<ProtectedRoute><Dashboard /></ProtectedRoute>} />
                <Route path="/schedules" element={<ProtectedRoute><ScheduledTransactions /></ProtectedRoute>} />
                <Route path="/settings" element={<ProtectedRoute><Settings /></ProtectedRoute>} />
                <Route path="/activity" element={<ProtectedRoute><AccountActivity /></ProtectedRoute>} />
                <Route path="/alerts" element={<ProtectedRoute><Alerts /></ProtectedRoute>} />
                <Route path="/connection" element={<ProtectedRoute><Connection /></ProtectedRoute>}>
                  <Route path="connect" element={<ConnectScreen />} />
                  <Route path="status" element={<StatusScreen />} />
                  <Route path="live" element={<LiveFlowScreen />} />
                  <Route path="cashflow" element={<CashflowScreen />} />
                  <Route path="history" element={<HistoryScreen />} />
                </Route>
                <Route path="*" element={<Navigate to="/dashboard" replace />} />
              </Routes>
            </PageTransition>
          </Suspense>
        </main>
      </div>

      {framed && <BottomBar />}
      {isAuthenticated && <Suspense fallback={null}><LisaAI /></Suspense>}
    </div>
  );
};

const App = () => {
  const [privacyMode, setPrivacyMode] = useState(false);
  const { isAuthenticated, logout } = useAuth();

  const { showCountdown, countdown, resetTimer } = useIdleTimeout(isAuthenticated, logout, keepSessionAlive);
  const live = useLiveUpdates(isAuthenticated);

  return (
    <GlobalContext.Provider value={{ privacyMode, setPrivacyMode, live }}>
      {/* With motion turned off, framer-motion keeps only opacity changes */}
      <MotionConfig reducedMotion="user">
        <Router>
          <Shell />
        </Router>

        {/* Idle Timeout Auto-Eject */}
        <IdleCountdownModal
          show={showCountdown}
          countdown={countdown}
          onStayLoggedIn={resetTimer}
          onLogout={logout}
        />
        <Toaster />
      </MotionConfig>
    </GlobalContext.Provider>
  );
};

export default App;

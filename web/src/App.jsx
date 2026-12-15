import { Suspense, lazy, useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { FileText, House, LogOut, Settings as SettingsIcon, Users } from 'lucide-react';
import { api, renew, setOnSignedOut, signOut } from './api';
import { getLanguage, setLanguage, t } from './i18n';
import { LanguageButton, Loading } from './ui';
import Landing from './pages/Landing';
import Home from './pages/Home';
import Buyers from './pages/Buyers';
import Invoices from './pages/Invoices';
import Invitations from './pages/Invitations';

// Screens opened less often load when first needed, which keeps the first download small
const NewInvoice = lazy(() => import('./pages/NewInvoice'));
const InvoiceDetail = lazy(() => import('./pages/InvoiceDetail'));
const CaseFile = lazy(() => import('./pages/CaseFile'));
const Import = lazy(() => import('./pages/Import'));
const Settings = lazy(() => import('./pages/Settings'));
const BusinessForm = lazy(() => import('./pages/BusinessForm'));
const PayPage = lazy(() => import('./pages/PayPage'));

export default function App() {
  const [lang, setLang] = useState(getLanguage());
  const changeLanguage = (next) => { setLanguage(next); setLang(next); };
  return (
    // Remounting on a language change redraws every text
    <Routes key={lang}>
      <Route path="/pay/:token" element={<Suspense fallback={<main className="pay"><Loading /></main>}><PayPage onLanguage={changeLanguage} /></Suspense>} />
      <Route path="*" element={<SignedIn onLanguage={changeLanguage} />} />
    </Routes>
  );
}

const Brand = ({ name, trial }) => (
  <Link to="/" className="brand">
    <span className="brand-mark" aria-hidden="true">
      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round"><path d="M4 7h11a5 5 0 0 1 0 10H9" /><path d="m12 14-3 3 3 3" /></svg>
    </span>
    <span className="brand-name">{name}</span>
    {trial && <span className="trial-chip">{t('trial')}</span>}
  </Link>
);

const PLACES = [
  ['/', 'home', House],
  ['/invoices', 'invoices', FileText],
  ['/buyers', 'buyers', Users],
  ['/settings', 'settings', SettingsIcon],
];

/**
 * The four places, with an emerald marker that slides to the chosen one. One list for every
 * screen size: in the top bar on wide screens, a bar at the bottom on phones.
 */
function MainNav() {
  const nav = useRef(null);
  const marker = useRef(null);
  const { pathname } = useLocation();

  useLayoutEffect(() => {
    const place = () => {
      const active = nav.current?.querySelector('.navlink.active');
      const box = marker.current;
      if (!box) return;
      if (!active) {
        box.style.setProperty('--w', '0px');
        return;
      }
      box.style.setProperty('--x', `${active.offsetLeft}px`);
      box.style.setProperty('--w', `${active.offsetWidth}px`);
      // The first placement jumps; later ones slide
      requestAnimationFrame(() => { box.dataset.ready = 'true'; });
    };
    place();
    const watcher = new ResizeObserver(place);
    watcher.observe(nav.current);
    return () => watcher.disconnect();
  }, [pathname]);

  return (
    <nav className="mainnav" aria-label={t('mainMenu')} ref={nav}>
      <span className="nav-marker" ref={marker} data-ready="false" aria-hidden="true" />
      {PLACES.map(([to, key, Icon]) => (
        <NavLink key={to} to={to} end={to === '/'} className="navlink">
          <Icon aria-hidden="true" />
          <span>{t(key)}</span>
        </NavLink>
      ))}
    </nav>
  );
}

function SignedIn({ onLanguage }) {
  const [session, setSession] = useState(undefined); // undefined: still checking
  const [businesses, setBusinesses] = useState(null);
  const [error, setError] = useState(null);
  const { pathname } = useLocation();

  useEffect(() => {
    setOnSignedOut(() => { setSession(null); setBusinesses(null); });
    renew().then((data) => setSession(data), () => setSession(null));
  }, []);

  const loadBusinesses = useCallback(() => api('/api/businesses').then(setBusinesses, (e) => setError(e.message)), []);
  useEffect(() => {
    if (session) loadBusinesses();
  }, [session, loadBusinesses]);

  if (session === undefined) return <main className="page narrow"><Loading /></main>;
  if (!session) {
    return (
      <>
        <a className="skip-link" href="#content">{t('skip')}</a>
        <header className="topbar">
          <Brand name="Dueflow" trial />
          <div className="bar-actions">
            <LanguageButton onLanguage={onLanguage} />
            <a className="button secondary" href="#sign-in">{t('signIn')}</a>
          </div>
        </header>
        <Landing onSignedIn={setSession} onLanguage={onLanguage} />
      </>
    );
  }
  if (!businesses) return <main className="page narrow"><Loading error={error} /></main>;

  const business = businesses[0];
  return (
    <>
      <a className="skip-link" href="#content">{t('skip')}</a>
      <header className="topbar">
        <Brand name={business?.legalName ?? 'Dueflow'} />
        {business && <MainNav />}
        <div className="bar-actions">
          <LanguageButton onLanguage={onLanguage} />
          <button type="button" className="link" onClick={signOut}>
            <LogOut aria-hidden="true" />
            <span className="label">{t('signOut')}</span>
          </button>
        </div>
      </header>
      <main className={`page${business ? '' : ' narrow'}`} id="content">
        <Invitations onChanged={loadBusinesses} />
        <Suspense fallback={<Loading />}>
          {!business ? (
            <div className="page-enter"><BusinessForm onSaved={loadBusinesses} /></div>
          ) : (
            // Each place rises into view when it opens
            <div className="page-enter" key={pathname}>
              <Routes>
                <Route path="/" element={<Home business={business} />} />
                <Route path="/invoices" element={<Invoices business={business} />} />
                <Route path="/invoices/new" element={<NewInvoice business={business} />} />
                <Route path="/invoices/:id" element={<InvoiceDetail business={business} />} />
                <Route path="/invoices/:id/case" element={<CaseFile business={business} />} />
                <Route path="/buyers" element={<Buyers business={business} />} />
                <Route path="/import" element={<Import business={business} />} />
                <Route path="/settings" element={<Settings business={business} onChanged={loadBusinesses} />} />
                <Route path="*" element={<Navigate to="/" replace />} />
              </Routes>
            </div>
          )}
        </Suspense>
      </main>
    </>
  );
}

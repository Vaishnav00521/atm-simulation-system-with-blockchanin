import { useCallback, useEffect, useState } from 'react';
import { NavLink, Navigate, Route, Routes } from 'react-router-dom';
import { api, renew, setOnSignedOut, signOut } from './api';
import { getLanguage, setLanguage, t } from './i18n';
import { Loading } from './ui';
import Login from './pages/Login';
import Home from './pages/Home';
import Buyers from './pages/Buyers';
import Invoices from './pages/Invoices';
import NewInvoice from './pages/NewInvoice';
import InvoiceDetail from './pages/InvoiceDetail';
import CaseFile from './pages/CaseFile';
import Import from './pages/Import';
import Settings from './pages/Settings';
import BusinessForm from './pages/BusinessForm';
import PayPage from './pages/PayPage';

export default function App() {
  const [lang, setLang] = useState(getLanguage());
  const changeLanguage = (next) => { setLanguage(next); setLang(next); };
  return (
    // Remounting on a language change redraws every text
    <Routes key={lang}>
      <Route path="/pay/:token" element={<PayPage onLanguage={changeLanguage} />} />
      <Route path="*" element={<SignedIn onLanguage={changeLanguage} />} />
    </Routes>
  );
}

const LanguageButton = ({ onLanguage }) => (
  <button type="button" className="link" onClick={() => onLanguage(getLanguage() === 'en' ? 'hi' : 'en')}>
    {getLanguage() === 'en' ? 'हिन्दी' : 'English'}
  </button>
);

function SignedIn({ onLanguage }) {
  const [session, setSession] = useState(undefined); // undefined: still checking
  const [businesses, setBusinesses] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    setOnSignedOut(() => { setSession(null); setBusinesses(null); });
    renew().then((data) => setSession(data), () => setSession(null));
  }, []);

  const loadBusinesses = useCallback(() => api('/api/businesses').then(setBusinesses, (e) => setError(e.message)), []);
  useEffect(() => {
    if (session) loadBusinesses();
  }, [session, loadBusinesses]);

  if (session === undefined) return <main><Loading /></main>;
  if (!session) {
    return (
      <>
        <header className="bar"><b>Vasool Saathi</b><nav><LanguageButton onLanguage={onLanguage} /></nav></header>
        <Login onSignedIn={setSession} />
      </>
    );
  }
  if (!businesses) return <main><Loading error={error} /></main>;

  const business = businesses[0];
  return (
    <>
      <header className="bar">
        <b>{business?.legalName ?? 'Vasool Saathi'}</b>
        <nav>
          {business && (
            <>
              <NavLink to="/" end>{t('home')}</NavLink>
              <NavLink to="/invoices">{t('invoices')}</NavLink>
              <NavLink to="/buyers">{t('buyers')}</NavLink>
              <NavLink to="/settings">{t('settings')}</NavLink>
            </>
          )}
          <LanguageButton onLanguage={onLanguage} />
          <button type="button" className="link" onClick={signOut}>{t('signOut')}</button>
        </nav>
      </header>
      <main>
        {!business ? (
          <BusinessForm onSaved={loadBusinesses} />
        ) : (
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
        )}
      </main>
    </>
  );
}

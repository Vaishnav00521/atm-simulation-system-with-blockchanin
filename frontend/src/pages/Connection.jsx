import { Suspense, useState } from 'react';
import { NavLink, Navigate, Outlet, useLocation } from 'react-router-dom';
import { currentLink, useLinks } from '../api/integration';
import { useConfig } from '../api/queries';
import { errorMessage } from '../api/errors';
import StateBadge from '../components/connection/StateBadge';
import PageHeader from '../components/ui/PageHeader';
import Skeleton from '../components/ui/Skeleton';

const TABS = [
  { to: 'status', label: 'Status' },
  { to: 'live', label: 'Live flow' },
  { to: 'cashflow', label: 'Cashflow' },
  { to: 'history', label: 'History' },
];

/**
 * The connection to Dueflow: one place with five screens. This holds what they share: the link,
 * and the one-time code, which exists only here in memory (the server keeps just a hash of it).
 */
const Connection = () => {
  const location = useLocation();
  const config = useConfig();
  const links = useLinks();
  const [code, setCode] = useState(null);
  const link = currentLink(links.data);

  // Not switched on in this deployment: there is nothing here
  if (!config.isPending && config.data?.controls?.integration !== true) return <Navigate to="/dashboard" replace />;
  if (config.isPending || links.isPending) {
    return <div className="mx-auto max-w-5xl space-y-4 p-4 sm:p-6 lg:p-8"><Skeleton className="h-24" /><Skeleton className="h-64" /></div>;
  }

  const here = location.pathname.replace(/\/+$/, '');
  // A link still waiting for its code belongs on the code screen, which also says what to do if the code is gone
  if (here === '/connection') return <Navigate to={link && link.state !== 'PENDING' ? 'status' : 'connect'} replace />;
  // Without a link there is only one thing to do; with one, connecting again would be a mistake
  if (!link && !here.endsWith('/connect')) return <Navigate to="/connection/connect" replace />;

  return (
    <div className="mx-auto max-w-5xl space-y-6 p-4 sm:p-6 lg:p-8">
      <PageHeader
        eyebrow="Dueflow"
        title="Your payments, in your business's books"
        description="Share what you choose with Dueflow, the cash-flow app for businesses. It is for a business owner's own account. All money here is simulated."
        actions={link && <StateBadge state={link.state} />}
      />

      {links.error && <p role="alert" className="note note-error">{errorMessage(links.error)}</p>}

      {link && (
        <nav aria-label="Connection screens" className="hide-scrollbar -mx-1 overflow-x-auto px-1">
          <ul className="flex min-w-max gap-1 rounded-full border border-line bg-white/[0.03] p-1">
            {TABS.map(({ to, label }) => (
              <li key={to}>
                <NavLink
                  to={to}
                  className={({ isActive }) => `flex min-h-[40px] items-center rounded-full px-3 text-sm font-medium sm:px-4 transition-colors duration-quick ${isActive ? 'bg-gold text-gold-ink' : 'text-ivory-2 hover:text-ivory'}`}
                >
                  {label}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      )}

      {/* Its own boundary: a screen still downloading must not hide this layout, or the page's arrival animation stalls at invisible */}
      <Suspense fallback={<Skeleton className="h-64" />}>
        <Outlet context={{ link, links: links.data ?? [], code, setCode }} />
      </Suspense>
    </div>
  );
};

export default Connection;

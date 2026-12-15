import React, { useState } from 'react';
import { motion } from 'framer-motion';
import {
  ClipboardList, Search, ChevronLeft, ChevronRight, CheckCircle2, XCircle, LogIn, LogOut, Banknote,
  ShieldAlert, Shield, Info, RefreshCw, Monitor,
} from 'lucide-react';
import { useActivity } from '../api/queries';
import { stagger, useMotionAllowed } from '../design/motion';
import Badge from '../components/ui/Badge';
import EmptyState from '../components/ui/EmptyState';
import PageHeader from '../components/ui/PageHeader';
import Skeleton from '../components/ui/Skeleton';

// The kind of event, by its colour and icon; the words say it too
const ACTION_META = {
  LOGIN: { tone: 'text-jade', icon: LogIn },
  LOGOUT: { tone: 'text-ivory-2', icon: LogOut },
  REGISTER: { tone: 'text-gold', icon: CheckCircle2 },
  DEPOSIT: { tone: 'text-jade', icon: Banknote },
  WITHDRAW: { tone: 'text-ochre', icon: Banknote },
  TRANSFER: { tone: 'text-gold', icon: Banknote },
  LOGIN_FAILED: { tone: 'text-garnet', icon: XCircle },
  RATE_LIMIT_BREACH: { tone: 'text-garnet', icon: ShieldAlert },
  ANTI_PHISHING_SET: { tone: 'text-gold', icon: Shield },
};

const getActionMeta = (action) => ACTION_META[action?.toUpperCase()] || { tone: 'text-ivory-2', icon: Info };

const formatTimestamp = (ts) => {
  if (!ts) return '—';
  return new Date(ts).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' });
};

const PAGE_SIZE = 15;
const ACTION_FILTERS = ['', 'LOGIN', 'LOGOUT', 'DEPOSIT', 'WITHDRAW', 'TRANSFER', 'FAILED', 'TOTP', 'WEBAUTHN'];

/** Sign-ins, payments and security changes, newest first, as a timeline. */
const AccountActivity = () => {
  const allowed = useMotionAllowed();
  const [currentPage, setCurrentPage] = useState(0);
  const [search, setSearch] = useState('');
  const [filterAction, setFilterAction] = useState('');
  const activity = useActivity({ page: currentPage, size: PAGE_SIZE, action: filterAction });

  const events = activity.data?.events ?? [];
  const totalPages = activity.data?.totalPages ?? 0;
  const totalEvents = activity.data?.totalEvents ?? 0;
  const loading = activity.isPending;

  // Client-side filter over the current page for the search box
  const needle = search.toLowerCase();
  const displayed = events.filter((ev) => !search
    || ev.action?.toLowerCase().includes(needle)
    || ev.detail?.toLowerCase().includes(needle)
    || ev.ipAddress?.toLowerCase().includes(needle));

  return (
    <div className="mx-auto w-full max-w-[1100px] space-y-6 p-4 sm:p-6 lg:p-8">
      <PageHeader
        eyebrow="Security record"
        description={`Sign-ins, payments and security changes — ${totalEvents} recorded`}
        actions={(
          <button type="button" onClick={() => activity.refetch()} className="btn btn-glass btn-sm">
            <RefreshCw size={15} aria-hidden="true" className={activity.isFetching ? 'animate-spin' : ''} /> Refresh
          </button>
        )}
      />

      <div className="flex flex-col gap-3 lg:flex-row">
        <div className="relative lg:w-80">
          <Search size={16} aria-hidden="true" className="absolute left-4 top-1/2 -translate-y-1/2 text-ivory-3" />
          <input
            type="search"
            aria-label="Search events"
            placeholder="Search events, details, IP..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="field rounded-full pl-11"
          />
        </div>
        <div className="hide-scrollbar flex gap-2 overflow-x-auto pb-1" role="group" aria-label="Filter by kind">
          {ACTION_FILTERS.map((f) => (
            <button
              key={f || 'all'}
              type="button"
              aria-pressed={filterAction === f}
              onClick={() => { setFilterAction(f); setCurrentPage(0); }}
              className={`min-h-[36px] shrink-0 rounded-full border px-3.5 text-xs font-semibold uppercase tracking-wider transition-colors duration-quick ${
                filterAction === f ? 'border-gold/50 bg-gold/10 text-gold' : 'border-line text-ivory-3 hover:border-line-strong hover:text-ivory'}`}
            >
              {f || 'All'}
            </button>
          ))}
        </div>
      </div>

      <section className="surface relative overflow-hidden p-2 sm:p-4" aria-label="Events">
        {loading ? (
          <div className="space-y-3 p-4">{[0, 1, 2, 3].map((row) => <Skeleton key={row} className="h-16" />)}</div>
        ) : displayed.length === 0 ? (
          <EmptyState icon={ClipboardList} title="No events found" />
        ) : (
          <ol className="relative">
            {/* The line the events hang on */}
            <span aria-hidden="true" className="absolute bottom-6 left-[34px] top-6 w-px bg-gradient-to-b from-gold/50 via-line-strong to-transparent sm:left-[38px]" />
            {displayed.map((ev, idx) => {
              const meta = getActionMeta(ev.action);
              const IconEl = meta.icon;
              const newest = currentPage === 0 && idx === 0 && !search;
              return (
                <motion.li
                  key={ev.id}
                  initial={allowed ? { opacity: 0, x: -10 } : false}
                  animate={{ opacity: 1, x: 0 }}
                  transition={{ delay: stagger(idx), duration: 0.24 }}
                  className={`relative flex items-start gap-4 rounded-card px-3 py-4 sm:px-4 ${newest ? 'bg-gold/[0.05] ring-1 ring-gold/25' : 'hover:bg-white/[0.02]'}`}
                >
                  <span aria-hidden="true" className={`relative z-[1] grid h-11 w-11 shrink-0 place-items-center rounded-full border bg-noir-2 ${newest ? 'border-gold/50 shadow-[0_0_14px_rgba(216,183,110,0.35)]' : 'border-line-strong'}`}>
                    <IconEl size={18} strokeWidth={1.75} className={meta.tone} />
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="mb-1 flex flex-wrap items-center gap-2">
                      <span className={`text-xs font-semibold uppercase tracking-wider ${meta.tone}`}>{ev.action?.replace(/_/g, ' ')}</span>
                      <Badge tone={ev.outcome === 'SUCCESS' ? 'jade' : 'garnet'}>{ev.outcome}</Badge>
                      {newest && <Badge tone="gold" dot={false}>Latest</Badge>}
                    </div>
                    <p className="truncate text-sm text-ivory-2">{ev.detail}</p>
                    <div className="mt-1.5 flex flex-wrap gap-x-4 gap-y-1 text-xs text-ivory-3">
                      <span className="numerals flex items-center gap-1.5"><Monitor size={12} aria-hidden="true" /> {ev.ipAddress}</span>
                      <span className="numerals">{formatTimestamp(ev.timestamp)}</span>
                    </div>
                  </div>
                </motion.li>
              );
            })}
          </ol>
        )}
      </section>

      {totalPages > 1 && (
        <div className="flex items-center justify-center gap-3">
          <button type="button" aria-label="Previous page" disabled={currentPage === 0} onClick={() => setCurrentPage(currentPage - 1)} className="btn btn-glass btn-icon btn-sm">
            <ChevronLeft size={16} aria-hidden="true" />
          </button>
          <span className="text-sm text-ivory-3">Page {currentPage + 1} of {totalPages}</span>
          <button type="button" aria-label="Next page" disabled={currentPage >= totalPages - 1} onClick={() => setCurrentPage(currentPage + 1)} className="btn btn-glass btn-icon btn-sm">
            <ChevronRight size={16} aria-hidden="true" />
          </button>
        </div>
      )}
    </div>
  );
};

export default AccountActivity;

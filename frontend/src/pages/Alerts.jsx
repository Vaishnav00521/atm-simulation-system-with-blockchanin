import React, { useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { Banknote, Bell, Check, ChevronLeft, ChevronRight, MonitorSmartphone, ShieldAlert } from 'lucide-react';
import { Link } from 'react-router-dom';
import api from '../api/axiosClient';
import { queryClient, useAlerts, useControls, useNotices } from '../api/queries';
import { errorMessage } from '../api/errors';
import { formatTime } from '../lib/format';
import { useGlobal } from '../context/preferences';
import { duration, ease, stagger, useMotionAllowed } from '../design/motion';
import NoticeList from '../components/alerts/NoticeList';
import EmptyState from '../components/ui/EmptyState';
import PageHeader from '../components/ui/PageHeader';
import Skeleton from '../components/ui/Skeleton';

const PAGE_SIZE = 20;
// The edge colour says how serious it is; the label says it in words
const KINDS = {
  LARGE_AMOUNT: { label: 'Large payment', icon: Banknote, edge: 'before:bg-ochre', tint: 'text-ochre' },
  NEW_DEVICE: { label: 'New device', icon: MonitorSmartphone, edge: 'before:bg-gold', tint: 'text-gold' },
  REPEATED_FAILURES: { label: 'Repeated failures', icon: ShieldAlert, edge: 'before:bg-garnet', tint: 'text-garnet' },
};
const OTHER = { icon: Bell, edge: 'before:bg-ivory-3', tint: 'text-ivory-2' };

/** The signed-in user's fraud alerts. */
const SecurityAlerts = () => {
  const { privacyMode } = useGlobal();
  const allowed = useMotionAllowed();
  const [page, setPage] = useState(0);
  const [problem, setProblem] = useState('');
  const query = useAlerts({ page, size: PAGE_SIZE });
  const alerts = query.data?.alerts ?? [];
  const unseen = query.data?.unacknowledged ?? 0;

  const markSeen = async (id) => {
    setProblem('');
    try {
      await api.post(`/api/alerts/${id}/acknowledge`);
      await queryClient.invalidateQueries({ queryKey: ['alerts'] });
    } catch (error) {
      setProblem(errorMessage(error));
    }
  };

  // Not yet seen first; an alert marked as seen folds down into the quieter list below
  const ordered = [...alerts.filter((alert) => !alert.acknowledgedAt), ...alerts.filter((alert) => alert.acknowledgedAt)];

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Watching your account"
        description={(
          <>
            Large payments, sign-ins from a new browser and repeated refusals are flagged here. An alert
            blocks nothing. If one was not you, change your password and sign out everywhere
            in <Link to="/settings" className="text-gold underline underline-offset-2">Settings</Link>.
          </>
        )}
      >
        <p className="mt-3 w-fit rounded-full border border-line bg-white/[0.03] px-3 py-1 text-xs font-medium text-ivory-2" role="status">{query.data ? `${unseen} not yet seen` : 'Loading…'}</p>
      </PageHeader>

      {(problem || query.error) && <p role="alert" className="note note-error">{problem || errorMessage(query.error)}</p>}

      {query.isPending && <div className="space-y-3"><Skeleton className="h-24" /><Skeleton className="h-24" /></div>}

      <ul className="space-y-3">
        <AnimatePresence initial={false}>
          {ordered.map((alert, index) => {
            const kind = KINDS[alert.kind] ?? { ...OTHER, label: alert.kind };
            const { label, icon: Icon } = kind;
            const seen = Boolean(alert.acknowledgedAt);
            return (
              <motion.li
                key={alert.id}
                layout={allowed ? 'position' : false}
                initial={allowed ? { opacity: 0, y: 12 } : false}
                animate={{ opacity: 1, y: 0, transition: { delay: stagger(index), duration: duration.base, ease: ease.out } }}
                className={`relative flex flex-col gap-4 overflow-hidden rounded-card border p-5 pl-6 shadow-e2 before:absolute before:inset-y-0 before:left-0 before:w-1 sm:flex-row sm:items-center ${kind.edge} ${seen ? 'border-line bg-noir-1/70 before:opacity-40' : 'border-line-strong bg-noir-2'}`}
              >
                <span aria-hidden="true" className={`grid h-11 w-11 shrink-0 place-items-center rounded-full border border-line bg-white/[0.03] ${seen ? 'text-ivory-3' : kind.tint}`}>
                  <Icon size={20} strokeWidth={1.75} />
                </span>
                <div className="min-w-0 flex-1">
                  <p className={`font-medium ${seen ? 'text-ivory-2' : 'text-ivory'}`}>{label}</p>
                  <p className="break-words text-sm text-ivory-2">{privacyMode && alert.kind === 'LARGE_AMOUNT' ? '••••' : alert.detail}</p>
                  <p className="numerals mt-1 break-all text-xs text-ivory-3">{formatTime(alert.createdAt)}{alert.reference && ` · ${alert.reference}`}</p>
                </div>
                {seen
                  ? <span className="flex items-center gap-1 text-xs font-medium text-ivory-3"><Check size={14} aria-hidden="true" /> Seen</span>
                  : <button type="button" onClick={() => markSeen(alert.id)} className="btn btn-glass btn-sm"><Check size={16} aria-hidden="true" /> Mark as seen</button>}
              </motion.li>
            );
          })}
        </AnimatePresence>
      </ul>

      {query.data && alerts.length === 0 && (
        <EmptyState icon={Bell} title="No alerts.">Nothing unusual has happened on your account.</EmptyState>
      )}

      {(page > 0 || alerts.length === PAGE_SIZE) && (
        <div className="flex items-center justify-center gap-3">
          <button type="button" aria-label="Previous page" disabled={page === 0} onClick={() => setPage(page - 1)} className="btn btn-glass btn-icon btn-sm"><ChevronLeft size={16} aria-hidden="true" /></button>
          <span className="text-sm text-ivory-3">Page {page + 1}</span>
          <button type="button" aria-label="Next page" disabled={alerts.length < PAGE_SIZE} onClick={() => setPage(page + 1)} className="btn btn-glass btn-icon btn-sm"><ChevronRight size={16} aria-hidden="true" /></button>
        </div>
      )}
    </div>
  );
};

const TABS = [['security', 'Security'], ['notices', 'Notices']];

/** Two lists in one place: security alerts, and notices about what the account will do or did. */
const Alerts = () => {
  const controls = useControls();
  const [tab, setTab] = useState('security');
  const unseen = {
    security: useAlerts().data?.unacknowledged ?? 0,
    notices: useNotices({}, controls.notices).data?.unseen ?? 0,
  };
  const shown = controls.notices ? TABS : TABS.slice(0, 1);

  return (
    <div className="mx-auto w-full max-w-[1000px] space-y-6 p-4 sm:p-6 lg:p-8">
      <div role="tablist" aria-label="Alerts" className="flex gap-2">
        {shown.map(([id, name]) => (
          <button
            key={id}
            type="button"
            role="tab"
            id={`alerts-tab-${id}`}
            aria-selected={tab === id}
            aria-controls="alerts-panel"
            onClick={() => setTab(id)}
            className={`btn btn-sm ${tab === id ? 'btn-gold' : 'btn-glass'}`}
          >
            {name}
            {unseen[id] > 0 && <span className="numerals rounded-full bg-black/25 px-1.5 text-[11px] leading-5" aria-label={`, ${unseen[id]} not yet seen`}>{unseen[id]}</span>}
          </button>
        ))}
      </div>

      <div id="alerts-panel" role="tabpanel" aria-labelledby={`alerts-tab-${tab}`}>
        {tab === 'security' || !controls.notices ? <SecurityAlerts /> : (
          <div className="space-y-6">
            <PageHeader
              eyebrow="What your account will do"
              description="A note a day before a scheduled payment runs, so that you can skip it, and whenever one is skipped, refused or switched off. Nothing here is an attack: those are on the Security tab."
            />
            <NoticeList />
          </div>
        )}
      </div>
    </div>
  );
};

export default Alerts;

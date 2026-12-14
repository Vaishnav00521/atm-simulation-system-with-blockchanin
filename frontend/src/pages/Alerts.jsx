import React, { useState } from 'react';
import { Banknote, Bell, Check, ChevronLeft, ChevronRight, MonitorSmartphone, ShieldAlert } from 'lucide-react';
import { Link } from 'react-router-dom';
import api from '../api/axiosClient';
import { queryClient, useAlerts } from '../api/queries';
import { errorMessage } from '../api/errors';
import { formatTime } from '../lib/format';
import { useGlobal } from '../context/preferences';

const PAGE_SIZE = 20;
const KINDS = {
  LARGE_AMOUNT: { label: 'Large payment', icon: Banknote },
  NEW_DEVICE: { label: 'New device', icon: MonitorSmartphone },
  REPEATED_FAILURES: { label: 'Repeated failures', icon: ShieldAlert },
};
const BUTTON = 'flex items-center gap-2 bg-zinc-900 border border-zinc-800 text-zinc-300 hover:text-white px-4 py-2 rounded-xl text-sm font-bold disabled:opacity-30';

/** The signed-in user's fraud alerts. */
const Alerts = () => {
  const { privacyMode } = useGlobal();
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

  return (
    <div className="w-full max-w-[1000px] mx-auto p-4 sm:p-6 lg:p-8 space-y-6">
      <header className="bg-zinc-950 border border-zinc-800 p-6 rounded-3xl shadow-xl">
        <h2 className="text-2xl font-black text-white flex items-center gap-3"><Bell className="text-emerald-500" /> Alerts</h2>
        <p className="text-sm text-zinc-500 mt-2">
          Large payments, sign-ins from a new browser and repeated refusals are flagged here. An alert
          blocks nothing. If one was not you, change your password and sign out everywhere
          in <Link to="/settings" className="underline text-zinc-300">Settings</Link>.
        </p>
        <p className="text-xs font-bold text-zinc-400 mt-3" role="status">{query.data ? `${unseen} not yet seen` : 'Loading…'}</p>
      </header>

      {(problem || query.error) && <p role="alert" className="text-sm font-bold text-red-400">{problem || errorMessage(query.error)}</p>}

      <ul className="space-y-3">
        {alerts.map((alert) => {
          const { label, icon: Icon } = KINDS[alert.kind] ?? { label: alert.kind, icon: Bell };
          const seen = Boolean(alert.acknowledgedAt);
          return (
            <li key={alert.id} className={`flex flex-col sm:flex-row sm:items-center gap-4 p-5 rounded-2xl border ${seen ? 'bg-zinc-950 border-zinc-800' : 'bg-amber-500/5 border-amber-500/30'}`}>
              <Icon className={seen ? 'text-zinc-500 shrink-0' : 'text-amber-400 shrink-0'} />
              <div className="flex-1 min-w-0">
                <p className="font-bold text-white">{label}</p>
                <p className="text-sm text-zinc-400 break-words">{privacyMode && alert.kind === 'LARGE_AMOUNT' ? '••••' : alert.detail}</p>
                <p className="text-xs text-zinc-600 mt-1 font-mono break-all">{formatTime(alert.createdAt)}{alert.reference && ` · ${alert.reference}`}</p>
              </div>
              {seen
                ? <span className="text-xs font-bold text-zinc-600">Seen</span>
                : <button type="button" onClick={() => markSeen(alert.id)} className={BUTTON}><Check size={16} /> Mark as seen</button>}
            </li>
          );
        })}
      </ul>

      {query.data && alerts.length === 0 && <p className="text-center text-zinc-500 p-10">No alerts.</p>}

      {(page > 0 || alerts.length === PAGE_SIZE) && (
        <div className="flex justify-center items-center gap-3">
          <button type="button" aria-label="Previous page" disabled={page === 0} onClick={() => setPage(page - 1)} className={BUTTON}><ChevronLeft size={16} /></button>
          <span className="text-sm text-zinc-500 font-bold">Page {page + 1}</span>
          <button type="button" aria-label="Next page" disabled={alerts.length < PAGE_SIZE} onClick={() => setPage(page + 1)} className={BUTTON}><ChevronRight size={16} /></button>
        </div>
      )}
    </div>
  );
};

export default Alerts;

import React from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { CalendarDays, Clock, Landmark, RefreshCw, Server } from 'lucide-react';
import { refreshMoney, useBalances, useLimits } from '../api/queries';
import { useSecurityShield } from '../hooks/useSecurityShield';
import { formatAmount } from '../lib/format';
import { useGlobal } from '../context/preferences';
import TransactionPanel from '../components/payments/TransactionPanel';
import TransactionHistory from '../components/payments/TransactionHistory';
import LockScreen from '../components/session/LockScreen';

const CARD = 'bg-zinc-950 border border-zinc-800 p-5 rounded-2xl shadow-lg';

const Stat = ({ title, value, note, icon }) => (
  <div className={CARD}>
    <div className="flex items-center gap-2 text-xs font-bold text-zinc-500 uppercase tracking-widest">{icon} {title}</div>
    <p className="text-2xl font-black text-white mt-2 font-mono break-all">{value}</p>
    {note && <p className="text-xs text-zinc-500 mt-1">{note}</p>}
  </div>
);

const Limit = ({ name, used, limit, currency, privacyMode }) => {
  const percent = limit > 0 ? Math.min(100, (used / limit) * 100) : 0;
  return (
    <div>
      <div className="flex justify-between text-xs font-bold text-zinc-400 mb-1">
        <span>{name}</span>
        <span className="font-mono">{privacyMode ? '••••' : `${formatAmount(used, currency)} of ${formatAmount(limit, currency)}`}</span>
      </div>
      <div className="h-1.5 bg-zinc-900 rounded-full overflow-hidden" role="progressbar" aria-label={name} aria-valuenow={Math.round(percent)} aria-valuemin={0} aria-valuemax={100}>
        <div className={`h-full rounded-full ${percent > 80 ? 'bg-amber-500' : 'bg-emerald-500'}`} style={{ width: `${percent}%` }} />
      </div>
    </div>
  );
};

const Dashboard = () => {
  const { privacyMode, live } = useGlobal();
  const { privacyActive, unlock } = useSecurityShield(120_000);
  const balances = useBalances();
  const limits = useLimits();

  const currency = balances.data?.currency;
  const usage = limits.data;
  const money = (value) => (value === undefined ? '—' : privacyMode ? '••••' : formatAmount(value, currency));
  const left = (limit, used) => (usage ? Math.max(0, limit - used) : undefined);

  return (
    <>
      <AnimatePresence>
        {privacyActive && <LockScreen onUnlock={unlock} />}
      </AnimatePresence>

      <motion.div
        initial={{ opacity: 0, y: 10 }}
        animate={{ opacity: 1, y: 0 }}
        className={`w-full max-w-[1400px] mx-auto p-4 sm:p-6 lg:p-8 space-y-6 ${privacyActive ? 'blur-xl select-none pointer-events-none opacity-40' : ''}`}
      >
        <header className="flex flex-col md:flex-row justify-between md:items-center gap-4 bg-zinc-950 border border-zinc-800 p-6 rounded-3xl shadow-xl">
          <div>
            <h2 className="text-3xl font-black text-white tracking-tight flex items-center gap-3">
              <Server className="text-emerald-500 w-8 h-8" /> Dashboard
            </h2>
            <p className="text-sm text-zinc-500 mt-2">Your balance and every movement on your account. Demonstration money only.</p>
          </div>
          <div className="flex items-center gap-3">
            <span className="flex items-center gap-2 bg-black border border-zinc-800 px-4 py-2 rounded-xl text-xs font-bold text-zinc-300 uppercase tracking-widest" role="status">
              <span className={`w-2.5 h-2.5 rounded-full ${live ? 'bg-emerald-500' : 'bg-zinc-600'}`} />
              {live ? 'Live' : 'Connecting'}
            </span>
            <button type="button" onClick={() => refreshMoney()} className="flex items-center gap-2 bg-emerald-600 hover:bg-emerald-500 text-white px-4 py-2 rounded-xl text-sm font-bold">
              <RefreshCw size={16} className={balances.isFetching ? 'animate-spin' : ''} /> Refresh
            </button>
          </div>
        </header>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          <Stat title="Account balance" value={money(balances.data?.balance)} icon={<Landmark size={14} />} />
          <Stat title="Left to withdraw today" value={money(left(usage?.dailyLimit, usage?.dailyUsed))} note="Withdrawals and transfers, last 24 hours" icon={<Clock size={14} />} />
          <Stat title="Left this week" value={money(left(usage?.weeklyLimit, usage?.weeklyUsed))} note="Last 7 days" icon={<CalendarDays size={14} />} />
        </div>

        <div className="grid grid-cols-1 xl:grid-cols-3 gap-6 items-start">
          <div className="xl:col-span-2"><TransactionPanel /></div>
          <section className={`${CARD} space-y-4`} aria-label="Withdrawal limits">
            <h3 className="font-bold text-white">Withdrawal limits</h3>
            {usage ? (
              <>
                <Limit name="Last 24 hours" used={usage.dailyUsed} limit={usage.dailyLimit} currency={usage.currency} privacyMode={privacyMode} />
                <Limit name="Last 7 days" used={usage.weeklyUsed} limit={usage.weeklyLimit} currency={usage.currency} privacyMode={privacyMode} />
              </>
            ) : <p className="text-sm text-zinc-500">Loading…</p>}
          </section>
        </div>

        <TransactionHistory />
      </motion.div>
    </>
  );
};

export default Dashboard;

import React from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { Coins, DollarSign, RefreshCw, Server, TrendingUp, Wallet } from 'lucide-react';
import { refreshMoney, useBalances, useLimits, usePrices } from '../api/queries';
import { useSecurityShield } from '../hooks/useSecurityShield';
import { formatAmount, formatTime } from '../format';
import { useGlobal } from '../global';
import TransactionPanel from '../components/TransactionPanel';
import TransactionHistory from '../components/TransactionHistory';
import LockScreen from '../components/LockScreen';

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
  const prices = usePrices();
  const limits = useLimits();

  const usd = balances.data?.fiatBalance;
  const eth = balances.data?.cryptoBalance;
  const price = prices.data?.lastUpdated ? prices.data.usd : undefined;
  const money = (value, currency) => (value === undefined ? '—' : privacyMode ? '••••' : formatAmount(value, currency));
  const total = usd === undefined || price === undefined ? undefined : usd + eth * price;
  const usage = limits.data;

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
            <p className="text-sm text-zinc-500 mt-2">Your balances and every movement on your account. Demonstration money only.</p>
          </div>
          <div className="flex items-center gap-3">
            <span className="flex items-center gap-2 bg-black border border-zinc-800 px-4 py-2 rounded-xl text-xs font-bold text-zinc-300 uppercase tracking-widest" role="status">
              <span className={`w-2.5 h-2.5 rounded-full ${live ? 'bg-emerald-500' : 'bg-zinc-600'}`} />
              {live ? 'Live' : 'Connecting'}
            </span>
            <button type="button" onClick={() => { refreshMoney(); prices.refetch(); }} className="flex items-center gap-2 bg-emerald-600 hover:bg-emerald-500 text-white px-4 py-2 rounded-xl text-sm font-bold">
              <RefreshCw size={16} className={balances.isFetching ? 'animate-spin' : ''} /> Refresh
            </button>
          </div>
        </header>

        <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
          <Stat title="USD balance" value={money(usd, 'USD')} icon={<DollarSign size={14} />} />
          <Stat title="ETH balance" value={money(eth, 'ETH')} icon={<Coins size={14} />} />
          <Stat
            title="ETH price"
            value={price === undefined ? '—' : formatAmount(price, 'USD')}
            note={price === undefined ? 'No price yet' : `CoinGecko, ${formatTime(prices.data.lastUpdated)}`}
            icon={<TrendingUp size={14} />}
          />
          <Stat title="Total in USD" value={money(total, 'USD')} note="USD plus ETH at that price" icon={<Wallet size={14} />} />
        </div>

        <div className="grid grid-cols-1 xl:grid-cols-3 gap-6 items-start">
          <div className="xl:col-span-2"><TransactionPanel /></div>
          <section className={`${CARD} space-y-4`} aria-label="Withdrawal limits">
            <h3 className="font-bold text-white">Withdrawal limits</h3>
            {usage ? (
              <>
                <Limit name="USD today" used={usage.fiatDailyUsed} limit={usage.fiatDailyLimit} currency="USD" privacyMode={privacyMode} />
                <Limit name="USD this week" used={usage.fiatWeeklyUsed} limit={usage.fiatWeeklyLimit} currency="USD" privacyMode={privacyMode} />
                <Limit name="ETH today" used={usage.cryptoDailyUsed} limit={usage.cryptoDailyLimit} currency="ETH" privacyMode={privacyMode} />
                <Limit name="ETH this week" used={usage.cryptoWeeklyUsed} limit={usage.cryptoWeeklyLimit} currency="ETH" privacyMode={privacyMode} />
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

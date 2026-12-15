import React from 'react';
import { AnimatePresence } from 'framer-motion';
import { CalendarDays, Clock, Landmark, RefreshCw } from 'lucide-react';
import { refreshMoney, useBalances, useControls, useLimits } from '../api/queries';
import { useSecurityShield } from '../hooks/useSecurityShield';
import { useChangeCount } from '../hooks/useFresh';
import { formatAmount } from '../lib/format';
import { useGlobal } from '../context/preferences';
import TransactionPanel from '../components/payments/TransactionPanel';
import TransactionHistory from '../components/payments/TransactionHistory';
import MonthlySummary from '../components/insights/MonthlySummary';
import RepeatOffers from '../components/insights/RepeatOffers';
import { FrozenBanner } from '../components/security/FreezePanel';
import LockScreen from '../components/session/LockScreen';
import Amount, { HIDDEN } from '../components/ui/Amount';
import Card from '../components/ui/Card';
import Gauge from '../components/ui/Gauge';
import PageHeader from '../components/ui/PageHeader';
import Reveal from '../components/ui/Reveal';
import Skeleton from '../components/ui/Skeleton';
import Tilt from '../components/ui/Tilt';

/** The balance, on a card of obsidian and gold foil that tilts toward the pointer. */
const BalanceCard = ({ balance, currency, privacyMode, loading }) => {
  const changes = useChangeCount(balance);
  return (
    <Tilt className="obsidian h-full min-h-[208px] rounded-dialog p-6 sm:p-7">
      {changes > 0 && <span key={changes} aria-hidden="true" className="glow-sweep" />}
      <div className="relative z-[3] flex h-full flex-col justify-between gap-6">
        <div className="flex items-start justify-between gap-4">
          <div>
            {/* The title and the figure below it are found together by the browser tests */}
            <div className="eyebrow flex items-center gap-2 text-gold/90"><Landmark size={14} aria-hidden="true" /> Account balance</div>
            {loading
              ? <Skeleton className="mt-3 h-12 w-56" />
              : (
                <Amount
                  as="p"
                  value={balance}
                  currency={currency}
                  hidden={privacyMode}
                  className={`mt-3 font-display text-4xl text-ivory sm:text-5xl ${privacyMode ? 'tracking-[0.3em] blur-[0.5px]' : ''}`}
                />
              )}
          </div>
          <span aria-hidden="true" className="relative mt-1 grid h-10 w-14 shrink-0 place-items-center rounded-md bg-gradient-to-br from-gold-light via-gold to-gold-deep shadow-inner">
            <span className="absolute inset-1.5 rounded-sm border border-gold-ink/25" />
            <span className="absolute inset-x-1.5 top-1/2 h-px bg-gold-ink/25" />
          </span>
        </div>
        <div className="flex items-end justify-between gap-4 text-xs text-ivory-2">
          <span className="font-display tracking-[0.2em] gold-text text-sm">GLOBAL ATM</span>
          <span>Demonstration money only</span>
        </div>
      </div>
    </Tilt>
  );
};

const Stat = ({ title, value, currency, note, icon, privacyMode }) => (
  <Card className="relative p-5">
    <div className="eyebrow flex items-center gap-2">{icon} {title}</div>
    <Amount as="p" value={value} currency={currency} hidden={privacyMode} className="mt-2 break-all font-display text-2xl text-ivory" />
    {note && <p className="mt-1 text-xs text-ivory-3">{note}</p>}
  </Card>
);

/** A limit as a ring filling to the share used. */
const Limit = ({ name, used, limit, bank, currency, privacyMode }) => {
  const percent = limit > 0 ? Math.min(100, (used / limit) * 100) : 0;
  return (
    <div className="flex items-center gap-4">
      <Gauge value={percent} label={name} size={96} stroke={7}>
        <span className="font-display text-xl text-ivory numerals">{Math.round(percent)}%</span>
        <span className="text-[10px] uppercase tracking-wider text-ivory-3">used</span>
      </Gauge>
      <div className="min-w-0">
        <p className="text-sm font-medium text-ivory">{name}</p>
        <p className="numerals mt-1 text-xs text-ivory-2">{privacyMode ? HIDDEN : `${formatAmount(used, currency)} of ${formatAmount(limit, currency)}`}</p>
        {/* Said in words, because the ring alone cannot tell whose limit it is */}
        {!privacyMode && bank > limit && (
          <p className="numerals mt-0.5 text-xs text-ivory-3">Your limit; the bank&rsquo;s is {formatAmount(bank, currency)}</p>
        )}
      </div>
    </div>
  );
};

const Dashboard = () => {
  const { privacyMode } = useGlobal();
  const { privacyActive, unlock } = useSecurityShield(120_000);
  const balances = useBalances();
  const limits = useLimits();
  const controls = useControls();

  const currency = balances.data?.currency;
  const usage = limits.data;
  const left = (limit, used) => (usage ? Math.max(0, limit - used) : undefined);

  return (
    <>
      <AnimatePresence>
        {privacyActive && <LockScreen onUnlock={unlock} />}
      </AnimatePresence>

      <div className={`mx-auto w-full max-w-[1400px] space-y-6 p-4 sm:p-6 lg:p-8 ${privacyActive ? 'pointer-events-none select-none opacity-40 blur-xl' : ''}`}>
        <FrozenBanner />

        <PageHeader
          eyebrow="Overview"
          description="Your balance and every movement on your account. Demonstration money only."
          actions={(
            <button type="button" onClick={() => refreshMoney()} className="btn btn-glass btn-sm">
              <RefreshCw size={16} aria-hidden="true" className={balances.isFetching ? 'animate-spin' : ''} /> Refresh
            </button>
          )}
        />

        <div className="grid grid-cols-1 gap-4 lg:grid-cols-5">
          <div className="lg:col-span-3">
            <BalanceCard balance={balances.data?.balance} currency={currency} privacyMode={privacyMode} loading={balances.isPending} />
          </div>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:col-span-2 lg:grid-cols-1">
            <Stat title="Left to withdraw today" value={left(usage?.dailyLimit, usage?.dailyUsed)} currency={currency} note="Withdrawals and transfers, last 24 hours" icon={<Clock size={14} aria-hidden="true" />} privacyMode={privacyMode} />
            <Stat title="Left this week" value={left(usage?.weeklyLimit, usage?.weeklyUsed)} currency={currency} note="Last 7 days" icon={<CalendarDays size={14} aria-hidden="true" />} privacyMode={privacyMode} />
          </div>
        </div>

        <div className="grid grid-cols-1 items-start gap-6 xl:grid-cols-3">
          <Reveal className="xl:col-span-2"><TransactionPanel /></Reveal>
          <Reveal delay={0.06}>
            <Card as="section" className="space-y-5 p-6" aria-label="Withdrawal limits">
              <div>
                <h3 className="font-display text-xl text-ivory">Withdrawal limits</h3>
                <p className="mt-1 text-xs text-ivory-3">How much of each limit is used.</p>
              </div>
              {usage ? (
                <>
                  <Limit name="Last 24 hours" used={usage.dailyUsed} limit={usage.dailyLimit} bank={usage.bankDaily} currency={usage.currency} privacyMode={privacyMode} />
                  <Limit name="Last 7 days" used={usage.weeklyUsed} limit={usage.weeklyLimit} bank={usage.bankWeekly} currency={usage.currency} privacyMode={privacyMode} />
                </>
              ) : (
                <div className="space-y-4"><Skeleton className="h-24" /><Skeleton className="h-24" /></div>
              )}
            </Card>
          </Reveal>
        </div>

        {controls.insights && <Reveal><MonthlySummary /></Reveal>}
        {controls.insights && <RepeatOffers />}

        <Reveal><TransactionHistory /></Reveal>
      </div>
    </>
  );
};

export default Dashboard;

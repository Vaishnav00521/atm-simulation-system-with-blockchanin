import React, { useState } from 'react';
import { useLocation } from 'react-router-dom';
import { motion } from 'framer-motion';
import { AlertCircle, ArrowDownRight, ArrowUpRight, CalendarClock, Plus, Send, SkipForward, Trash2 } from 'lucide-react';
import api from '../api/axiosClient';
import { queryClient, useConfig, useControls, useSchedules } from '../api/queries';
import { errorMessage } from '../api/errors';
import { currencySymbol, formatAmount } from '../lib/format';
import { approvalHeader, useApproval } from '../hooks/useApproval';
import { useNow } from '../hooks/useNow';
import { stagger, useMotionAllowed } from '../design/motion';
import Badge from '../components/ui/Badge';
import Card from '../components/ui/Card';
import EmptyState from '../components/ui/EmptyState';
import PageHeader from '../components/ui/PageHeader';
import Sheet from '../components/ui/Sheet';
import Skeleton from '../components/ui/Skeleton';

// Spring cron: second minute hour day-of-month month day-of-week. Runs use the server's clock.
const FREQUENCIES = [
  { label: 'Every day', cron: '0 0 12 * * *' },
  { label: 'Every Monday', cron: '0 0 12 * * MON' },
  { label: 'First of each month', cron: '0 0 12 1 * *' },
];
const ICONS = { TRANSFER: Send, WITHDRAW: ArrowUpRight, DEPOSIT: ArrowDownRight };

/** "0 0 9 5 * *": the 5th of every month at 09:00, as the repeat finder suggests it. */
const MONTHLY = /^0 0 (\d{1,2}) (\d{1,2}) \* \*$/;

/** The rule in plain words, for the ones this screen makes; anything else is shown as it is. */
const inWords = (cron) => {
  const known = FREQUENCIES.find((frequency) => frequency.cron === cron);
  if (known) return `${known.label}, at 12:00 server time`;
  const monthly = MONTHLY.exec(cron ?? '');
  if (monthly) return `Day ${Number(monthly[2])} of each month, at ${String(monthly[1]).padStart(2, '0')}:00 server time`;
  return 'A custom rule';
};

/** "in 3 days", "in 5 hours": how long until the next run. */
const countdown = (when, now) => {
  const minutes = Math.round((new Date(when).getTime() - now) / 60_000);
  if (minutes <= 0) return 'due now';
  if (minutes < 60) return `in ${minutes} min`;
  const hours = Math.round(minutes / 60);
  if (hours < 48) return `in ${hours} h`;
  return `in ${Math.round(hours / 24)} days`;
};

const ScheduledTransactions = () => {
  // From "Make this a schedule" on the dashboard: the form opens filled in, and is approved as usual
  const prefill = useLocation().state?.prefill;
  const controls = useControls();
  const [problem, setProblem] = useState('');
  const { withApproval, dialog } = useApproval();
  const query = useSchedules();
  const schedules = query.data ?? [];
  const loading = query.isPending;
  const error = problem || (query.error ? 'Failed to load scheduled transactions.' : '');
  const now = useNow();
  const allowed = useMotionAllowed();

  // Form State
  const [showForm, setShowForm] = useState(Boolean(prefill));
  const canDeposit = useConfig().data?.demoDeposits;
  const [type, setType] = useState(prefill?.type ?? 'TRANSFER');
  const [amount, setAmount] = useState(prefill?.amount ?? '');
  const [targetAddress, setTargetAddress] = useState(prefill?.targetAddress ?? '');
  const [cronExpression, setCronExpression] = useState(prefill?.cronExpression ?? FREQUENCIES[0].cron);
  // A rule that is not one of the usual three is offered as well, when it came from a suggestion
  const rules = FREQUENCIES.some((frequency) => frequency.cron === cronExpression)
    ? FREQUENCIES
    : [...FREQUENCIES, { label: inWords(cronExpression), cron: cronExpression }];

  const reload = () => queryClient.invalidateQueries({ queryKey: ['schedules'] });

  const handleCreate = async (e) => {
    e.preventDefault();
    if (!amount) return;
    try {
      const payload = {
        type,
        amount,
        targetAddress: type === 'TRANSFER' ? targetAddress : null,
        cronExpression,
      };
      // Money leaving later with nobody there is approved now
      const terms = { type, amount, recipient: payload.targetAddress ?? undefined, cronExpression };
      await withApproval(terms, (approvalId) => api.post('/api/schedules', payload, approvalHeader(approvalId)));
      setProblem('');
      setShowForm(false);
      setAmount('');
      setTargetAddress('');
      reload();
    } catch (err) {
      if (!err.cancelled) setProblem(errorMessage(err, 'Failed to schedule transaction.'));
    }
  };

  const handleSkip = async (id) => {
    try {
      await api.post(`/api/schedules/${id}/skip-next`);
      setProblem('');
      reload();
    } catch (err) {
      setProblem(errorMessage(err, 'Failed to skip the next run.'));
    }
  };

  const handleCancel = async (id) => {
    try {
      await api.delete(`/api/schedules/${id}`);
      setProblem('');
      reload();
    } catch (err) {
      setProblem(errorMessage(err, 'Failed to cancel schedule.'));
    }
  };

  return (
    <div className="mx-auto w-full max-w-[1100px] space-y-8 p-4 sm:p-6 lg:p-8">
      <PageHeader
        eyebrow="Recurring payments"
        description="Payments that repeat on a rule you choose. Each one is approved once, when you set it up, for exactly its terms."
        actions={(
          <button type="button" onClick={() => setShowForm(true)} className="btn btn-gold">
            <Plus size={18} aria-hidden="true" /> New Schedule
          </button>
        )}
      />

      {dialog}

      {error && (
        <p role="alert" className="note note-error flex items-center gap-3">
          <AlertCircle size={18} aria-hidden="true" /> {error}
        </p>
      )}

      {showForm && (
        <Sheet title="New schedule" onClose={() => setShowForm(false)}>
          <form onSubmit={handleCreate} className="space-y-5">
            <div>
              <label htmlFor="schedule-type" className="field-label">Transaction Type</label>
              <select id="schedule-type" value={type} onChange={(e) => setType(e.target.value)} className="field">
                <option value="TRANSFER">Transfer to a user</option>
                <option value="WITHDRAW">Withdrawal</option>
                {canDeposit && <option value="DEPOSIT">Deposit</option>}
              </select>
            </div>

            <div>
              <label htmlFor="schedule-amount" className="field-label">Amount</label>
              <div className="relative">
                <span aria-hidden="true" className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 font-display text-lg text-gold">{currencySymbol()}</span>
                <input id="schedule-amount" type="number" value={amount} onChange={(e) => setAmount(e.target.value)} step="0.01" min="0" required className="field numerals pl-10 font-display text-lg" placeholder="0.00" />
              </div>
            </div>

            {type === 'TRANSFER' && (
              <div>
                <label htmlFor="schedule-recipient" className="field-label">Recipient Username</label>
                <input id="schedule-recipient" type="text" value={targetAddress} onChange={(e) => setTargetAddress(e.target.value)} required className="field" placeholder="username" autoComplete="off" />
              </div>
            )}

            <div>
              <label htmlFor="schedule-rule" className="field-label">Repeats (server time)</label>
              <select id="schedule-rule" value={cronExpression} onChange={(e) => setCronExpression(e.target.value)} className="field">
                {rules.map((frequency) => (
                  <option key={frequency.cron} value={frequency.cron}>{frequency.label}</option>
                ))}
              </select>
              <p className="mt-2 text-xs text-ivory-3">The rule: <code className="rounded bg-white/5 px-1.5 py-0.5 text-ivory-2">{cronExpression}</code></p>
            </div>

            <p className="note note-warn text-xs">Next you approve these terms. The bank then runs it on each date without asking again, until you cancel it.</p>

            <button type="submit" className="btn btn-gold btn-lg w-full">
              Activate Schedule
            </button>
          </form>
        </Sheet>
      )}

      <Card className="overflow-hidden">
        <div className="custom-scrollbar overflow-x-auto">
          {/* A timeline: each row is a stop on one line, with its next run */}
          <table className="stack-schedules w-full border-separate border-spacing-0 text-left text-sm">
            <caption className="sr-only">Scheduled payments</caption>
            <thead>
              <tr className="text-[11px] uppercase tracking-[0.12em] text-ivory-3">
                <th className="w-12 p-4"><span className="sr-only">Timeline</span></th>
                <th className="p-4 font-semibold">Payment</th>
                <th className="p-4 font-semibold">Amount</th>
                <th className="p-4 font-semibold">Status</th>
                <th className="p-4 font-semibold">Next run</th>
                <th className="p-4 text-right font-semibold">Actions</th>
              </tr>
            </thead>
            <tbody>
              {schedules.map((schedule, index) => {
                const Icon = ICONS[schedule.type] ?? CalendarClock;
                const last = index === schedules.length - 1;
                return (
                  <motion.tr
                    key={schedule.id}
                    initial={allowed ? { opacity: 0, y: 8 } : false}
                    animate={{ opacity: 1, y: 0 }}
                    transition={{ delay: stagger(index), duration: 0.24 }}
                    className={schedule.active ? '' : 'opacity-60'}
                  >
                    <td className="c-mark relative p-4 align-middle">
                      <span aria-hidden="true" className={`absolute left-1/2 w-px -translate-x-1/2 bg-gradient-to-b from-gold/40 to-gold/10 ${index === 0 ? 'top-1/2' : 'top-0'} ${last ? 'bottom-1/2' : 'bottom-0'}`} />
                      <span aria-hidden="true" className={`relative grid h-8 w-8 place-items-center rounded-full border ${schedule.active ? 'border-gold/50 bg-noir-2 text-gold shadow-[0_0_12px_rgba(216,183,110,0.3)]' : 'border-line-strong bg-noir-2 text-ivory-3'}`}>
                        <Icon size={14} />
                      </span>
                    </td>
                    <td className="c-what p-4">
                      <p className="font-medium text-ivory">
                        {schedule.type}
                        {schedule.targetAddress && <span className="font-normal text-ivory-2"> to {schedule.targetAddress}</span>}
                      </p>
                      <p className="mt-0.5 text-xs text-ivory-3">
                        {inWords(schedule.cronExpression)}{schedule.cronExpression && <> · <code>{schedule.cronExpression}</code></>}
                      </p>
                    </td>
                    <td className="c-amount numerals whitespace-nowrap p-4 font-display text-base text-ivory">{formatAmount(schedule.amount, schedule.currency)}</td>
                    <td className="c-state p-4">
                      {schedule.active ? <Badge tone="jade">Active</Badge> : <Badge tone="garnet">Cancelled</Badge>}
                    </td>
                    <td data-label="Next run" className="c-next whitespace-nowrap p-4">
                      {schedule.active && schedule.nextExecutionTime ? (
                        <span className="flex flex-col gap-1">
                          <Badge tone="gold" dot={false} className="w-fit">{countdown(schedule.nextExecutionTime, now)}</Badge>
                          <span className="numerals text-xs text-ivory-3">{new Date(schedule.nextExecutionTime).toLocaleString()}</span>
                          {schedule.skipNext && <Badge tone="ochre" dot={false} className="w-fit">This run is skipped</Badge>}
                        </span>
                      ) : <span className="text-ivory-3">—</span>}
                    </td>
                    <td className="c-action p-4 text-right">
                      {schedule.active && (
                        <span className="inline-flex gap-2">
                          {controls.notices && !schedule.skipNext && (
                            <button type="button" aria-label="Skip next run" title="Skip next run" onClick={() => handleSkip(schedule.id)} className="btn btn-glass btn-icon btn-sm">
                              <SkipForward size={16} aria-hidden="true" />
                            </button>
                          )}
                          <button type="button" aria-label="Cancel schedule" onClick={() => handleCancel(schedule.id)} className="btn btn-danger btn-icon btn-sm">
                            <Trash2 size={16} aria-hidden="true" />
                          </button>
                        </span>
                      )}
                    </td>
                  </motion.tr>
                );
              })}
            </tbody>
          </table>
          {loading && <div className="space-y-3 p-6"><Skeleton className="h-12" /><Skeleton className="h-12" /></div>}
          {!loading && schedules.length === 0 && (
            <EmptyState icon={CalendarClock} title="No active schedules found.">
              Set one up with New Schedule. Nothing is paid until you approve it.
            </EmptyState>
          )}
        </div>
      </Card>
    </div>
  );
};

export default ScheduledTransactions;

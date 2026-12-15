import React, { useState } from 'react';
import { Gauge as GaugeIcon } from 'lucide-react';
import api from '../../api/axiosClient';
import { errorMessage } from '../../api/errors';
import { queryClient, useLimits } from '../../api/queries';
import { approvalHeader, useApproval } from '../../hooks/useApproval';
import { formatAmount, formatTime } from '../../lib/format';
import Badge from '../ui/Badge';
import Skeleton from '../ui/Skeleton';

const PERIODS = [
  { key: 'daily', label: 'Daily limit', note: 'Withdrawals and transfers in any 24 hours', bank: 'bankDaily', own: 'ownDaily', pending: 'pendingDaily' },
  { key: 'weekly', label: 'Weekly limit', note: 'Withdrawals and transfers in any 7 days', bank: 'bankWeekly', own: 'ownWeekly', pending: 'pendingWeekly' },
];

/**
 * Limits lower than the bank's. Lowering one applies at once; raising one asks for the passkey or
 * code and waits a day, so that a stolen session cannot raise a limit and spend in one go.
 */
const LimitsPanel = () => {
  const limits = useLimits();
  const { withApproval, dialog } = useApproval();
  const [draft, setDraft] = useState({});
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState('');
  const [saved, setSaved] = useState('');
  const data = limits.data;

  // What the box shows: what the person typed, or the limit that applies now
  const shown = (period) => draft[period.key] ?? (data ? String(data[period.own] ?? data[period.bank]) : '');
  const changed = PERIODS.filter((period) => draft[period.key] !== undefined && draft[period.key] !== '');

  const save = async (event) => {
    event.preventDefault();
    setBusy(true);
    setProblem('');
    setSaved('');
    const body = Object.fromEntries(changed.map((period) => [period.key, draft[period.key]]));
    try {
      const { data: after } = await withApproval(
        { type: 'CHANGE_SECURITY', note: 'Raise your own payment limit' },
        (approvalId) => api.put('/api/limits/own', body, approvalHeader(approvalId)),
      );
      setDraft({});
      setSaved(after.pendingAt
        ? `Saved. The raise starts ${formatTime(after.pendingAt)}; until then the lower limit holds.`
        : 'Saved. A lower limit applies at once.');
      await Promise.all(['balances', 'notices'].map((key) => queryClient.invalidateQueries({ queryKey: [key] })));
    } catch (error) {
      if (!error.cancelled) setProblem(errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-5">
      <h2 className="border-b border-line pb-4 font-display text-2xl text-ivory">Your limits</h2>
      <p className="text-sm text-ivory-2">
        Set limits below the bank&rsquo;s to keep less within reach of a stolen sign-in. A lower limit applies at once. A
        higher one needs your passkey or authenticator code and starts a day later.
      </p>

      {limits.isPending && <div className="space-y-3"><Skeleton className="h-28" /><Skeleton className="h-28" /></div>}
      {limits.error && <p role="alert" className="note note-error">{errorMessage(limits.error)}</p>}

      {data && (
        <form onSubmit={save} className="space-y-4">
          {PERIODS.map((period) => (
            <div key={period.key} className="space-y-3 rounded-card border border-line bg-noir/60 p-5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label htmlFor={`limit-${period.key}`} className="flex items-center gap-2 font-medium text-ivory">
                  <GaugeIcon size={18} aria-hidden="true" className="text-gold" /> {period.label}
                </label>
                <span className="numerals text-xs text-ivory-3">Bank limit {formatAmount(data[period.bank], data.currency)}</span>
              </div>
              <p className="text-xs text-ivory-3">{period.note}</p>
              <input
                id={`limit-${period.key}`}
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0.01"
                max={data[period.bank]}
                value={shown(period)}
                onChange={(event) => setDraft({ ...draft, [period.key]: event.target.value })}
                className="field numerals max-w-xs font-display text-lg"
              />
              {data[period.pending] != null && (
                <div>
                  <Badge tone="ochre" dot={false} className="max-w-full !whitespace-normal">
                    A raise to {formatAmount(data[period.pending], data.currency)} starts {formatTime(data.pendingAt)}
                  </Badge>
                </div>
              )}
            </div>
          ))}
          <button type="submit" disabled={busy || changed.length === 0} className="btn btn-gold">
            {busy ? 'Saving...' : 'Save limits'}
          </button>
        </form>
      )}

      {saved && <p role="status" className="note note-ok">{saved}</p>}
      {problem && <p role="alert" className="note note-error">{problem}</p>}
      {dialog}
    </div>
  );
};

export default LimitsPanel;

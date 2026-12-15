import React, { useState } from 'react';
import { ArrowDownRight, ArrowUpRight, ChevronLeft, ChevronRight, Rows3, BarChart3 } from 'lucide-react';
import { useMonthly } from '../../api/queries';
import { errorMessage } from '../../api/errors';
import { formatAmount } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import { HIDDEN } from '../ui/Amount';
import Card from '../ui/Card';
import EmptyState from '../ui/EmptyState';
import Skeleton from '../ui/Skeleton';

const monthKey = (date) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`;

const shift = (key, by) => {
  const [year, month] = key.split('-').map(Number);
  return monthKey(new Date(year, month - 1 + by, 1));
};

const label = (key) => {
  const [year, month] = key.split('-').map(Number);
  return new Date(year, month - 1, 1).toLocaleString(undefined, { month: 'long', year: 'numeric' });
};

const TYPES = { OPENING: 'Opening balance', DEPOSIT: 'Deposit', WITHDRAW: 'Withdrawal', TRANSFER: 'Transfer' };

const change = (amount, currency, hidden) => {
  const value = Number(amount);
  if (hidden) return HIDDEN;
  if (value === 0) return 'no change';
  return `${value > 0 ? '+' : '−'}${formatAmount(Math.abs(value), currency)}`;
};

/**
 * One horizontal bar: thin, rounded at the end, with its name and figure written beside it so
 * that nothing rests on colour. The width is the share of `max`.
 */
const Bar = ({ name, value, max, tone, figure, icon: Icon }) => {
  const share = max > 0 ? Math.max(Number(value) > 0 ? 2 : 0, Math.min(100, (Number(value) / max) * 100)) : 0;
  return (
    <div>
      <div className="flex items-baseline justify-between gap-3 text-sm">
        <span className="flex min-w-0 items-center gap-1.5 text-ivory-2">
          {Icon && <Icon size={14} aria-hidden="true" className={tone === 'jade' ? 'text-jade' : 'text-gold'} />}
          <span className="truncate">{name}</span>
        </span>
        <span className="numerals shrink-0 font-medium text-ivory">{figure}</span>
      </div>
      <div className="mt-1.5 h-2 overflow-hidden rounded-full bg-white/[0.06]" aria-hidden="true">
        <div className={`h-full rounded-r-full ${tone === 'jade' ? 'bg-jade' : 'bg-gold'}`} style={{ width: `${share}%` }} />
      </div>
    </div>
  );
};

const TableView = ({ data, hidden }) => {
  const money = (value) => (hidden ? HIDDEN : formatAmount(value, data.currency));
  return (
    <div className="space-y-5 overflow-x-auto">
      <table className="w-full text-left text-sm">
        <caption className="sr-only">Totals for {label(data.month)}</caption>
        <thead><tr className="text-[11px] uppercase tracking-[0.12em] text-ivory-3"><th className="py-2 pr-4 font-semibold">Total</th><th className="py-2 text-right font-semibold">Amount</th></tr></thead>
        <tbody className="numerals divide-y divide-line">
          <tr><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">Money in</th><td className="py-2 text-right text-ivory">{money(data.moneyIn)}</td></tr>
          <tr><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">Money out</th><td className="py-2 text-right text-ivory">{money(data.moneyOut)}</td></tr>
          <tr><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">Net</th><td className="py-2 text-right text-ivory">{money(data.net)}</td></tr>
          <tr><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">In, {label(data.previous.month)}</th><td className="py-2 text-right text-ivory">{money(data.previous.moneyIn)}</td></tr>
          <tr><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">Out, {label(data.previous.month)}</th><td className="py-2 text-right text-ivory">{money(data.previous.moneyOut)}</td></tr>
        </tbody>
      </table>
      {data.byType.length > 0 && (
        <table className="w-full text-left text-sm">
          <caption className="sr-only">By type</caption>
          <thead><tr className="text-[11px] uppercase tracking-[0.12em] text-ivory-3"><th className="py-2 pr-4 font-semibold">Type</th><th className="py-2 pr-4 font-semibold">Direction</th><th className="py-2 pr-4 text-right font-semibold">Count</th><th className="py-2 text-right font-semibold">Amount</th></tr></thead>
          <tbody className="numerals divide-y divide-line">
            {data.byType.map((line) => (
              <tr key={`${line.type}-${line.direction}`}><th scope="row" className="py-2 pr-4 font-normal text-ivory-2">{TYPES[line.type] ?? line.type}</th><td className="py-2 pr-4 text-ivory-2">{line.direction === 'IN' ? 'In' : 'Out'}</td><td className="py-2 pr-4 text-right text-ivory-2">{line.count}</td><td className="py-2 text-right text-ivory">{money(line.total)}</td></tr>
            ))}
          </tbody>
        </table>
      )}
      {data.topCounterparties.length > 0 && (
        <table className="w-full text-left text-sm">
          <caption className="sr-only">Largest counterparties</caption>
          <thead><tr className="text-[11px] uppercase tracking-[0.12em] text-ivory-3"><th className="py-2 pr-4 font-semibold">Person</th><th className="py-2 pr-4 text-right font-semibold">Sent</th><th className="py-2 text-right font-semibold">Received</th></tr></thead>
          <tbody className="numerals divide-y divide-line">
            {data.topCounterparties.map((other) => (
              <tr key={other.username}><th scope="row" className="break-all py-2 pr-4 font-normal text-ivory-2">{other.username}</th><td className="py-2 pr-4 text-right text-ivory">{money(other.sent)}</td><td className="py-2 text-right text-ivory">{money(other.received)}</td></tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
};

const ChartView = ({ data, hidden }) => {
  const money = (value) => (hidden ? HIDDEN : formatAmount(value, data.currency));
  const total = Math.max(Number(data.moneyIn), Number(data.moneyOut));
  const biggestType = Math.max(0, ...data.byType.map((line) => Number(line.total)));
  const biggestPerson = Math.max(0, ...data.topCounterparties.map((other) => Number(other.sent) + Number(other.received)));
  return (
    <div className="space-y-6">
      <div className="space-y-3">
        <Bar name="Money in" value={data.moneyIn} max={total} tone="jade" icon={ArrowDownRight} figure={money(data.moneyIn)} />
        <Bar name="Money out" value={data.moneyOut} max={total} tone="gold" icon={ArrowUpRight} figure={money(data.moneyOut)} />
        <p className="numerals text-xs text-ivory-3">
          Against {label(data.previous.month)}: in <span className="whitespace-nowrap">{change(data.inChange, data.currency, hidden)}</span>,
          {' '}out <span className="whitespace-nowrap">{change(data.outChange, data.currency, hidden)}</span>.
        </p>
      </div>

      {data.byType.length > 0 && (
        <div>
          <h4 className="eyebrow mb-3">By type</h4>
          <div className="space-y-3">
            {data.byType.map((line) => (
              <Bar
                key={`${line.type}-${line.direction}`}
                name={`${TYPES[line.type] ?? line.type}, ${line.direction === 'IN' ? 'in' : 'out'} (${line.count})`}
                value={line.total}
                max={biggestType}
                tone={line.direction === 'IN' ? 'jade' : 'gold'}
                figure={money(line.total)}
              />
            ))}
          </div>
        </div>
      )}

      {data.topCounterparties.length > 0 && (
        <div>
          <h4 className="eyebrow mb-3">Largest counterparties</h4>
          <div className="space-y-3">
            {data.topCounterparties.map((other) => (
              <Bar
                key={other.username}
                name={other.username}
                value={Number(other.sent) + Number(other.received)}
                max={biggestPerson}
                tone="gold"
                figure={hidden ? HIDDEN : `${formatAmount(other.sent, data.currency)} sent, ${formatAmount(other.received, data.currency)} received`}
              />
            ))}
          </div>
        </div>
      )}
    </div>
  );
};

/** What happened to the person's money in a month: read-only, with a table for those who prefer one. */
const MonthlySummary = () => {
  const { privacyMode } = useGlobal();
  const current = monthKey(new Date());
  const [month, setMonth] = useState(current);
  const [table, setTable] = useState(false);
  const query = useMonthly(month);
  const data = query.data;
  const empty = data && data.byType.length === 0;

  return (
    <Card as="section" className="space-y-5 p-6" aria-label="Monthly summary">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="font-display text-xl text-ivory">Monthly summary</h3>
          <p className="mt-1 text-xs text-ivory-3">Money in and out, by type and by person. Read only.</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button type="button" aria-label="Previous month" onClick={() => setMonth(shift(month, -1))} className="btn btn-glass btn-icon btn-sm"><ChevronLeft size={16} aria-hidden="true" /></button>
          <span className="min-w-[7.5rem] text-center text-sm font-medium text-ivory" aria-live="polite">{label(month)}</span>
          <button type="button" aria-label="Next month" disabled={month >= current} onClick={() => setMonth(shift(month, 1))} className="btn btn-glass btn-icon btn-sm"><ChevronRight size={16} aria-hidden="true" /></button>
          <button type="button" onClick={() => setTable(!table)} aria-pressed={table} className="btn btn-glass btn-sm">
            {table ? <BarChart3 size={16} aria-hidden="true" /> : <Rows3 size={16} aria-hidden="true" />} {table ? 'Show bars' : 'Show table'}
          </button>
        </div>
      </div>

      {query.error && <p role="alert" className="note note-error">{errorMessage(query.error)}</p>}
      {query.isPending && <div className="space-y-3"><Skeleton className="h-8" /><Skeleton className="h-8" /></div>}
      {empty && <EmptyState title={`Nothing in ${label(month)}.`}>No money moved in or out that month.</EmptyState>}
      {data && !empty && (table ? <TableView data={data} hidden={privacyMode} /> : <ChartView data={data} hidden={privacyMode} />)}
    </Card>
  );
};

export default MonthlySummary;

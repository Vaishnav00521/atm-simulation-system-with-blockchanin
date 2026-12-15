import React, { useState } from 'react';
import { ArrowDownLeft, ArrowUpRight, ChevronLeft, ChevronRight, Download, Receipt, X } from 'lucide-react';
import { useFailedPayments, useTransactions } from '../../api/queries';
import { download } from '../../api/download';
import { errorMessage } from '../../api/errors';
import { formatAmount, formatTime } from '../../lib/format';
import { toast } from '../../lib/toast';
import { useGlobal } from '../../context/preferences';
import { useFresh } from '../../hooks/useFresh';
import Badge from '../ui/Badge';
import Card from '../ui/Card';
import Dialog from '../ui/Dialog';
import EmptyState from '../ui/EmptyState';
import Skeleton from '../ui/Skeleton';

const PAGE_SIZE = 10;
const TYPES = ['DEPOSIT', 'WITHDRAW', 'TRANSFER', 'OPENING'];
const STATUS = {
  SUCCESS: { label: 'Success', tone: 'jade' },
  FAILED: { label: 'Failed', tone: 'garnet' },
};
const VIEWS = [['success', 'Successful'], ['failed', 'Failed']];

const label = (type) => type.replace(/_/g, ' ').toLowerCase().replace(/^./, (first) => first.toUpperCase());

const Status = ({ status }) => <Badge tone={STATUS[status]?.tone || 'neutral'}>{STATUS[status]?.label || status}</Badge>;

const signed = (tx, privacyMode) => {
  if (privacyMode) return '••••';
  return `${tx.direction === 'OUT' ? '−' : '+'}${formatAmount(tx.amount, tx.currency)}`;
};

/** The day a payment belongs to, in words for the last two days. */
const dayOf = (timestamp) => {
  if (!timestamp) return '—';
  const date = new Date(timestamp);
  const today = new Date();
  const yesterday = new Date();
  yesterday.setDate(today.getDate() - 1);
  if (date.toDateString() === today.toDateString()) return 'Today';
  if (date.toDateString() === yesterday.toDateString()) return 'Yesterday';
  return date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' });
};
const timeOf = (timestamp) => (timestamp ? new Date(timestamp).toLocaleTimeString(undefined, { timeStyle: 'short' }) : '');

/** Consecutive items of the same day, as [day, items]. */
const byDay = (items) => items.reduce((groups, item) => {
  const day = dayOf(item.timestamp);
  const last = groups[groups.length - 1];
  if (last && last[0] === day) last[1].push(item);
  else groups.push([day, [item]]);
  return groups;
}, []);

const Details = ({ tx, privacyMode, onClose, onDownload }) => (
  <Dialog label="Transaction details" onClose={onClose} z="z-[100]">
    <div className="flex items-start justify-between gap-4">
      <div>
        <p className="eyebrow">Receipt</p>
        <h3 className="mt-1 font-display text-2xl text-ivory">Transaction details</h3>
      </div>
      <button type="button" autoFocus onClick={onClose} aria-label="Close" className="btn btn-glass btn-icon btn-sm"><X size={16} aria-hidden="true" /></button>
    </div>
    <p className={`numerals mt-5 font-display text-4xl ${tx.direction === 'OUT' ? 'text-ivory' : 'text-jade'}`}>{signed(tx, privacyMode)}</p>
    <dl className="mt-5 divide-y divide-line rounded-card border border-line bg-noir/60 px-4 text-sm">
      {[
        ['Reference', tx.reference],
        ['Type', label(tx.type)],
        ['Amount', signed(tx, privacyMode)],
        ['Status', STATUS[tx.status]?.label || tx.status],
        [tx.direction === 'OUT' ? 'To' : 'From', tx.counterparty],
        ['Balance after', privacyMode || tx.balanceAfter == null ? null : formatAmount(tx.balanceAfter, tx.currency)],
        ['Date', formatTime(tx.timestamp)],
      ].filter(([, value]) => value).map(([name, value]) => (
        <div key={name} className="flex justify-between gap-4 py-2.5">
          <dt className="shrink-0 text-ivory-3">{name}</dt>
          <dd className="numerals break-all text-right text-ivory">{value}</dd>
        </div>
      ))}
    </dl>
    <button type="button" onClick={onDownload} className="btn btn-gold mt-5 w-full">
      <Download size={16} aria-hidden="true" /> Download receipt
    </button>
  </Dialog>
);

// Outside the table, so that a placeholder is never counted as a row
const Loading = () => (
  <div className="space-y-3 p-6">
    {[0, 1, 2, 3].map((row) => <Skeleton key={row} className="h-8 w-full" />)}
  </div>
);

/** The user's transactions as recorded on the ledger, and the payments the bank refused. */
const TransactionHistory = () => {
  const [page, setPage] = useState(0);
  const [type, setType] = useState('');
  const [selected, setSelected] = useState(null);
  const [problem, setProblem] = useState('');
  const [view, setView] = useState('success');
  const { privacyMode } = useGlobal();
  const history = useTransactions({ page, size: PAGE_SIZE, type });
  const refused = useFailedPayments({ page, size: PAGE_SIZE }, view === 'failed');
  const shown = view === 'failed' ? refused : history;
  // Payments a live update has just brought in glow for a moment
  const fresh = useFresh(history.data?.items);

  const save = async (path, filename) => {
    setProblem('');
    try {
      await download(path, filename);
      toast(`${filename} downloaded`);
    } catch (error) {
      setProblem(errorMessage(error, 'The download failed.'));
    }
  };

  const filterBy = (setter) => (event) => {
    setter(event.target.value);
    setPage(0);
  };

  const items = shown.data?.items ?? [];
  const pages = shown.data?.totalPages ?? 0;

  return (
    <Card as="section" className="overflow-hidden" aria-label="Transaction history">
      <div className="flex flex-col justify-between gap-4 border-b border-line p-6 lg:flex-row lg:items-end">
        <div>
          <h3 className="font-display text-2xl text-ivory">Transaction history</h3>
          <p className="mt-1 text-sm text-ivory-3">{shown.data ? `${shown.data.totalElements} ${view === 'failed' ? 'refused' : 'recorded'}` : 'Loading…'}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="flex rounded-full border border-line bg-white/[0.03] p-0.5" role="group" aria-label="Status">
            {VIEWS.map(([id, name]) => (
              <button
                key={id}
                type="button"
                aria-pressed={view === id}
                onClick={() => { setView(id); setPage(0); }}
                className={`min-h-[36px] rounded-full px-4 text-sm font-medium transition-colors duration-quick ${view === id ? 'bg-gold text-gold-ink' : 'text-ivory-2 hover:text-ivory'}`}
              >
                {name}
              </button>
            ))}
          </div>
          {view === 'success' && (
            <select aria-label="Filter by type" value={type} onChange={filterBy(setType)} className="field min-h-[38px] w-auto rounded-full py-1.5 [@media(pointer:fine)]:text-sm">
              <option value="">All types</option>
              {TYPES.map((value) => <option key={value} value={value}>{label(value)}</option>)}
            </select>
          )}
          <button type="button" onClick={() => save('/api/export/transactions/csv', 'transactions.csv')} className="btn btn-glass btn-sm"><Download size={16} aria-hidden="true" /> CSV</button>
          <button type="button" onClick={() => save('/api/export/statement/pdf', 'statement.pdf')} className="btn btn-glass btn-sm"><Download size={16} aria-hidden="true" /> PDF statement</button>
        </div>
      </div>

      {(problem || shown.error) && <p role="alert" className="note note-error m-6 mb-0">{problem || errorMessage(shown.error)}</p>}

      {view === 'failed' ? (
        <div className="custom-scrollbar overflow-x-auto">
          <table className="table stack-failed">
            <thead>
              <tr><th>Date</th><th>Type</th><th>Requested</th><th>Reason</th><th>Status</th></tr>
            </thead>
            <tbody>
              {items.map((attempt) => (
                <tr key={attempt.id} className="border-l-2 border-l-garnet/60">
                  <td className="c-when whitespace-nowrap text-ivory-2">{formatTime(attempt.timestamp)}</td>
                  <td className="c-type whitespace-nowrap font-medium text-ivory">{label(attempt.type)}</td>
                  <td data-label="Requested" className="c-request numerals break-words text-ivory">{privacyMode ? '••••' : attempt.request}</td>
                  <td data-label="Reason" className="c-reason break-words text-ivory-2">{privacyMode ? '••••' : attempt.reason}</td>
                  <td className="c-state"><Status status={attempt.status} /></td>
                </tr>
              ))}
            </tbody>
          </table>
          {!refused.data && <Loading />}
          {refused.data && items.length === 0 && <EmptyState icon={Receipt} title="No failed payments." />}
        </div>
      ) : (
        <div className="custom-scrollbar overflow-x-auto">
          <table className="table stack-history">
            <thead>
              <tr><th>Day</th><th>Time</th><th>Type</th><th>Amount</th><th>Counterparty</th><th>Status</th><th className="text-right">Details</th></tr>
            </thead>
            {/* One group per day; the day's name heads it */}
            {byDay(items).map(([day, group]) => (
              <tbody key={`${day}-${group[0].id}`}>
                {group.map((tx, index) => (
                  <tr key={tx.id} className={fresh.has(tx.id) ? 'row-new' : ''}>
                    {index === 0 && (
                      <th scope="rowgroup" rowSpan={group.length} className="c-day w-28 whitespace-nowrap align-top !text-[11px] !normal-case !tracking-normal">
                        <span className="sticky top-0 inline-block rounded-full border border-line bg-noir-2 px-2.5 py-1 font-medium text-ivory-2">{day}</span>
                      </th>
                    )}
                    <td className="c-time numerals whitespace-nowrap text-ivory-3">{timeOf(tx.timestamp)}</td>
                    <td className="c-type whitespace-nowrap">
                      <span className="flex items-center gap-2.5 font-medium text-ivory">
                        <span aria-hidden="true" className={`grid h-7 w-7 place-items-center rounded-full border ${tx.direction === 'OUT' ? 'border-line-strong text-ivory-2' : 'border-jade/40 bg-jade/10 text-jade'}`}>
                          {tx.direction === 'OUT' ? <ArrowUpRight size={14} /> : <ArrowDownLeft size={14} />}
                        </span>
                        {label(tx.type)}
                      </span>
                    </td>
                    <td className={`c-amount numerals whitespace-nowrap font-display text-base ${tx.direction === 'OUT' ? 'text-ivory' : 'text-jade'}`}>{signed(tx, privacyMode)}</td>
                    <td className="c-party max-w-[14rem] truncate text-ivory-2" title={tx.counterparty || ''}>{tx.counterparty || <span className="max-sm:invisible">—</span>}</td>
                    <td className="c-state"><Status status={tx.status} /></td>
                    <td className="c-view text-right">
                      <button type="button" onClick={() => setSelected(tx)} className="btn btn-ghost btn-sm text-gold hover:text-gold-light">View</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            ))}
          </table>
          {!history.data && <Loading />}
          {history.data && items.length === 0 && <EmptyState icon={Receipt} title="No transactions to show." />}
        </div>
      )}

      {pages > 1 && (
        <div className="flex items-center justify-center gap-3 border-t border-line p-4">
          <button type="button" aria-label="Previous page" disabled={page === 0} onClick={() => setPage(page - 1)} className="btn btn-glass btn-icon btn-sm"><ChevronLeft size={16} aria-hidden="true" /></button>
          <span className="text-sm text-ivory-3">Page {page + 1} of {pages}</span>
          <button type="button" aria-label="Next page" disabled={page >= pages - 1} onClick={() => setPage(page + 1)} className="btn btn-glass btn-icon btn-sm"><ChevronRight size={16} aria-hidden="true" /></button>
        </div>
      )}

      {selected && (
        <Details
          tx={selected}
          privacyMode={privacyMode}
          onClose={() => setSelected(null)}
          onDownload={() => save(`/api/export/receipt/pdf/${selected.id}`, `receipt-${selected.reference}.pdf`)}
        />
      )}
    </Card>
  );
};

export default TransactionHistory;

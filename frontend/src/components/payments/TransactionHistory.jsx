import React, { useState } from 'react';
import { ChevronLeft, ChevronRight, Download, X } from 'lucide-react';
import { useFailedPayments, useTransactions } from '../../api/queries';
import { download } from '../../api/download';
import { errorMessage } from '../../api/errors';
import { formatAmount, formatTime } from '../../lib/format';
import { useGlobal } from '../../context/preferences';

const PAGE_SIZE = 10;
const TYPES = ['DEPOSIT', 'WITHDRAW', 'TRANSFER', 'OPENING'];
const STATUS = {
  SUCCESS: { label: 'Success', style: 'bg-emerald-500/10 text-emerald-400' },
  FAILED: { label: 'Failed', style: 'bg-red-500/10 text-red-400' },
};
const VIEWS = [['success', 'Successful'], ['failed', 'Failed']];
const CONTROL = 'bg-black border border-zinc-800 text-sm text-white rounded-xl px-3 py-2 focus:outline-none focus:border-emerald-500';
const BUTTON = 'flex items-center gap-2 bg-zinc-900 border border-zinc-800 text-zinc-300 hover:text-white px-4 py-2 rounded-xl text-sm font-bold';

const label = (type) => type.replace(/_/g, ' ').toLowerCase().replace(/^./, (first) => first.toUpperCase());

const Status = ({ status }) => (
  <span className={`px-2 py-1 rounded-md text-xs font-bold ${STATUS[status]?.style || 'text-zinc-400'}`}>
    {STATUS[status]?.label || status}
  </span>
);

const signed = (tx, privacyMode) => {
  if (privacyMode) return '••••';
  return `${tx.direction === 'OUT' ? '−' : '+'}${formatAmount(tx.amount, tx.currency)}`;
};

const Details = ({ tx, privacyMode, onClose, onDownload }) => (
  <div className="fixed inset-0 z-[100] bg-black/80 flex items-center justify-center p-4" onKeyDown={(e) => e.key === 'Escape' && onClose()}>
    <div role="dialog" aria-modal="true" aria-label="Transaction details" className="bg-zinc-950 border border-zinc-800 rounded-3xl p-6 max-w-md w-full space-y-4">
      <div className="flex justify-between items-center">
        <h3 className="text-lg font-bold text-white">Transaction details</h3>
        <button type="button" autoFocus onClick={onClose} aria-label="Close" className="text-zinc-400 hover:text-white p-2 bg-black rounded-lg border border-zinc-800"><X size={16} /></button>
      </div>
      <dl className="space-y-2 text-sm">
        {[
          ['Reference', tx.reference],
          ['Type', label(tx.type)],
          ['Amount', signed(tx, privacyMode)],
          ['Status', STATUS[tx.status]?.label || tx.status],
          [tx.direction === 'OUT' ? 'To' : 'From', tx.counterparty],
          ['Balance after', privacyMode || tx.balanceAfter == null ? null : formatAmount(tx.balanceAfter, tx.currency)],
          ['Date', formatTime(tx.timestamp)],
        ].filter(([, value]) => value).map(([name, value]) => (
          <div key={name} className="flex justify-between gap-4">
            <dt className="text-zinc-500 shrink-0">{name}</dt>
            <dd className="text-white font-mono text-right break-all">{value}</dd>
          </div>
        ))}
      </dl>
      <button type="button" onClick={onDownload} className={`${BUTTON} w-full justify-center`}>
        <Download size={16} /> Download receipt
      </button>
    </div>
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

  const save = async (path, filename) => {
    setProblem('');
    try {
      await download(path, filename);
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
    <section className="bg-zinc-950 border border-zinc-800 rounded-3xl shadow-xl overflow-hidden" aria-label="Transaction history">
      <div className="p-6 border-b border-zinc-800 flex flex-col lg:flex-row justify-between gap-4">
        <div>
          <h3 className="font-bold text-white text-xl">Transaction history</h3>
          <p className="text-sm text-zinc-500 mt-1">{shown.data ? `${shown.data.totalElements} ${view === 'failed' ? 'refused' : 'recorded'}` : 'Loading…'}</p>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <div className="flex bg-black p-1 rounded-xl border border-zinc-800" role="group" aria-label="Status">
            {VIEWS.map(([id, name]) => (
              <button
                key={id}
                type="button"
                aria-pressed={view === id}
                onClick={() => { setView(id); setPage(0); }}
                className={`px-3 py-1.5 rounded-lg text-sm font-bold ${view === id ? 'bg-emerald-600 text-white' : 'text-zinc-500 hover:text-white'}`}
              >
                {name}
              </button>
            ))}
          </div>
          {view === 'success' && (
            <select aria-label="Filter by type" value={type} onChange={filterBy(setType)} className={CONTROL}>
              <option value="">All types</option>
              {TYPES.map((value) => <option key={value} value={value}>{label(value)}</option>)}
            </select>
          )}
          <button type="button" onClick={() => save('/api/export/transactions/csv', 'transactions.csv')} className={BUTTON}><Download size={16} /> CSV</button>
          <button type="button" onClick={() => save('/api/export/statement/pdf', 'statement.pdf')} className={BUTTON}><Download size={16} /> PDF statement</button>
        </div>
      </div>

      {(problem || shown.error) && <p role="alert" className="px-6 py-3 text-sm font-bold text-red-400">{problem || errorMessage(shown.error)}</p>}

      {view === 'failed' ? (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="text-xs uppercase tracking-widest text-zinc-500 bg-black/80">
              <tr><th className="p-4">Date</th><th className="p-4">Type</th><th className="p-4">Requested</th><th className="p-4">Reason</th><th className="p-4">Status</th></tr>
            </thead>
            <tbody className="divide-y divide-zinc-800/60">
              {items.map((attempt) => (
                <tr key={attempt.id} className="hover:bg-white/[0.02]">
                  <td className="p-4 text-zinc-400 whitespace-nowrap">{formatTime(attempt.timestamp)}</td>
                  <td className="p-4 text-white font-bold whitespace-nowrap">{label(attempt.type)}</td>
                  <td className="p-4 text-zinc-300 font-mono whitespace-nowrap">{privacyMode ? '••••' : attempt.request}</td>
                  <td className="p-4 text-zinc-400">{privacyMode ? '••••' : attempt.reason}</td>
                  <td className="p-4"><Status status={attempt.status} /></td>
                </tr>
              ))}
              {refused.data && items.length === 0 && (
                <tr><td colSpan="5" className="p-10 text-center text-zinc-500">No failed payments.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="text-xs uppercase tracking-widest text-zinc-500 bg-black/80">
              <tr><th className="p-4">Date</th><th className="p-4">Type</th><th className="p-4">Amount</th><th className="p-4">Counterparty</th><th className="p-4">Status</th><th className="p-4 text-right">Details</th></tr>
            </thead>
            <tbody className="divide-y divide-zinc-800/60">
              {items.map((tx) => (
                <tr key={tx.id} className="hover:bg-white/[0.02]">
                  <td className="p-4 text-zinc-400 whitespace-nowrap">{formatTime(tx.timestamp)}</td>
                  <td className="p-4 text-white font-bold whitespace-nowrap">{label(tx.type)}</td>
                  <td className={`p-4 font-mono font-bold whitespace-nowrap ${tx.direction === 'OUT' ? 'text-white' : 'text-emerald-400'}`}>{signed(tx, privacyMode)}</td>
                  <td className="p-4 text-zinc-400 font-mono max-w-[14rem] truncate" title={tx.counterparty || ''}>{tx.counterparty || '—'}</td>
                  <td className="p-4"><Status status={tx.status} /></td>
                  <td className="p-4 text-right">
                    <button type="button" onClick={() => setSelected(tx)} className="text-emerald-400 bg-emerald-500/10 hover:bg-emerald-500/20 px-3 py-1.5 rounded-lg text-xs font-bold">View</button>
                  </td>
                </tr>
              ))}
              {history.data && items.length === 0 && (
                <tr><td colSpan="6" className="p-10 text-center text-zinc-500">No transactions to show.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {pages > 1 && (
        <div className="p-4 border-t border-zinc-800 flex items-center justify-center gap-3">
          <button type="button" aria-label="Previous page" disabled={page === 0} onClick={() => setPage(page - 1)} className={`${BUTTON} disabled:opacity-30`}><ChevronLeft size={16} /></button>
          <span className="text-sm text-zinc-500 font-bold">Page {page + 1} of {pages}</span>
          <button type="button" aria-label="Next page" disabled={page >= pages - 1} onClick={() => setPage(page + 1)} className={`${BUTTON} disabled:opacity-30`}><ChevronRight size={16} /></button>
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
    </section>
  );
};

export default TransactionHistory;

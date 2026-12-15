import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { ArrowDownRight, ArrowUpRight, Send, ShieldAlert } from 'lucide-react';
import api from '../../api/axiosClient';
import { refreshMoney, useBalances, useConfig, usePaymentPost } from '../../api/queries';
import { download } from '../../api/download';
import { errorMessage } from '../../api/errors';
import { currencySymbol, formatAmount } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import { useApproval } from '../../hooks/useApproval';
import { spring } from '../../design/motion';
import Amount from '../ui/Amount';
import Card from '../ui/Card';
import DispensingStateMachine from './DispensingStateMachine';

const ACTIONS = {
  deposit: { label: 'Deposit', icon: ArrowDownRight, note: 'Add play money' },
  withdraw: { label: 'Withdraw', icon: ArrowUpRight, note: 'Take cash out' },
  transfer: { label: 'Transfer', icon: Send, note: 'To another user' },
};

/**
 * Deposits, withdrawals and transfers on the bank's ledger. The steps are always the same:
 * amount, recipient (for a transfer), then the approval dialog shows the terms to approve.
 */
const TransactionPanel = () => {
  const [action, setAction] = useState('withdraw');
  const [amount, setAmount] = useState('');
  const [recipient, setRecipient] = useState('');
  const [operation, setOperation] = useState(null);
  const [problem, setProblem] = useState('');
  const post = usePaymentPost();
  const { withApproval, dialog } = useApproval();
  const methods = useQuery({
    queryKey: ['approval-methods'],
    queryFn: async () => (await api.get('/api/approvals/methods')).data,
    staleTime: 0,
  });
  const unprotected = methods.data && !methods.data.passkey && !methods.data.totp;
  const balances = useBalances();
  // Deposits make money from nothing, so the server allows them only in a demonstration
  const canDeposit = useConfig().data?.demoDeposits;
  const { privacyMode } = useGlobal();
  const currency = balances.data?.currency;
  const balance = balances.data?.balance;

  const submit = async (event) => {
    event.preventDefault();
    if (!(Number(amount) > 0)) {
      setProblem('Enter an amount greater than zero.');
      return;
    }
    if (action === 'transfer' && !recipient.trim()) {
      setProblem('Enter the username to transfer to.');
      return;
    }
    setProblem('');
    const id = Date.now();
    const started = { id, action, title: ACTIONS[action].label, amount: formatAmount(amount, currency) };
    const body = action === 'transfer'
      ? { amount, recipient: recipient.trim() }
      : { amount };
    const terms = { type: action.toUpperCase(), amount, recipient: body.recipient };
    const send = (approvalId) => {
      setOperation({ ...started, status: 'pending' });
      return post(`/api/payments/${action}`, body, approvalId).catch((error) => {
        // Nothing has happened yet: put the progress away while the user is asked to approve
        if (error.response?.data?.code === 'APPROVAL_REQUIRED') setOperation(null);
        throw error;
      });
    };
    try {
      const transaction = await withApproval(terms, send);
      setOperation({ ...started, status: 'done', transaction });
      setAmount('');
    } catch (error) {
      if (error.cancelled) return;
      // With no answer, or a server error, it may or may not have been recorded
      const answered = error.response?.status < 500;
      setOperation({ ...started, status: answered ? 'error' : 'unknown', error: errorMessage(error) });
    }
    refreshMoney();
  };

  const actions = Object.entries(ACTIONS).filter(([id]) => id !== 'deposit' || canDeposit);

  return (
    <Card as="section" className="p-6 sm:p-7" aria-label="Move money">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h3 className="font-display text-2xl text-ivory">Move money</h3>
          <p className="mt-1 text-sm text-ivory-2">
            Recorded on the bank&apos;s ledger. Available:{' '}
            <Amount value={balance} currency={currency} hidden={privacyMode} placeholder="…" className="font-medium text-ivory" />
          </p>
        </div>
      </div>

      {/* The three actions, as tiles that lift */}
      <div className="mt-5 grid gap-3" style={{ gridTemplateColumns: `repeat(${actions.length}, minmax(0, 1fr))` }} role="tablist" aria-label="Kind of payment">
        {actions.map(([id, { label, icon: Icon, note }]) => {
          const chosen = action === id;
          return (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={chosen}
              onClick={() => { setAction(id); setProblem(''); }}
              className={`group relative flex min-h-[88px] flex-col items-start justify-between rounded-card border p-3 text-left transition-[transform,border-color,background-color,box-shadow] duration-quick ease-out hover:-translate-y-0.5 sm:p-4 ${chosen ? 'border-gold/50 bg-gold/[0.07] shadow-glow-gold' : 'border-line bg-white/[0.02] hover:border-line-strong hover:bg-white/[0.04] hover:shadow-e2'}`}
            >
              {chosen && <motion.span layoutId="action-glow" transition={spring} aria-hidden="true" className="absolute inset-x-4 -bottom-px h-px bg-gradient-to-r from-transparent via-gold to-transparent" />}
              <span className={`grid h-9 w-9 place-items-center rounded-full border ${chosen ? 'border-gold/50 bg-gold text-gold-ink' : 'border-line-strong text-ivory-2 group-hover:text-gold'}`}>
                <Icon size={18} aria-hidden="true" />
              </span>
              <span className="mt-2">
                <span className={`block text-sm font-semibold ${chosen ? 'text-ivory' : 'text-ivory-2'}`}>{label}</span>
                <span className="hidden text-xs text-ivory-3 sm:block">{note}</span>
              </span>
            </button>
          );
        })}
      </div>

      {unprotected && action !== 'deposit' && (
        <p className="note note-warn mt-4">
          To withdraw or transfer, first{' '}
          <Link to="/settings" className="font-semibold underline underline-offset-2">add a passkey or an authenticator app</Link>.
        </p>
      )}

      {problem && (
        <p role="alert" className="note note-error nudge mt-4 flex items-center gap-2 font-medium">
          <ShieldAlert size={16} aria-hidden="true" /> {problem}
        </p>
      )}

      <form onSubmit={submit} className="mt-5 flex flex-col gap-3 lg:flex-row lg:items-end" noValidate>
        <div className="lg:max-w-xs lg:flex-1">
          <span className="field-label" aria-hidden="true">Amount</span>
          <div className="relative">
            <span aria-hidden="true" className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 font-display text-lg text-gold">{currencySymbol(currency)}</span>
            <input aria-label="Amount" type="number" inputMode="decimal" step="any" min="0" placeholder="0.00" value={amount} onChange={(e) => setAmount(e.target.value)} className="field numerals pl-10 font-display text-lg" />
          </div>
        </div>
        {action === 'transfer' && (
          <div className="lg:max-w-xs lg:flex-1">
            <span className="field-label" aria-hidden="true">To</span>
            <input aria-label="Recipient username" type="text" placeholder="Recipient username" value={recipient} onChange={(e) => setRecipient(e.target.value)} className="field" autoComplete="off" />
          </div>
        )}
        <button type="submit" disabled={operation?.status === 'pending'} className="btn btn-gold btn-lg lg:min-w-[180px]">
          {ACTIONS[action].label} now
        </button>
      </form>
      <p className="mt-3 text-xs text-ivory-3">Next, you approve exactly these terms with your passkey or authenticator app.</p>

      {dialog}

      {operation && (
        <DispensingStateMachine
          key={operation.id}
          title={operation.title}
          amount={operation.amount}
          status={operation.status}
          error={operation.error}
          reference={operation.transaction?.reference}
          dispenses={operation.action === 'withdraw'}
          onClose={() => setOperation(null)}
          onReceipt={() => download(`/api/export/receipt/pdf/${operation.transaction.id}`, `receipt-${operation.transaction.reference}.pdf`)}
        />
      )}
    </Card>
  );
};

export default TransactionPanel;

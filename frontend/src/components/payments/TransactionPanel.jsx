import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { ArrowDownRight, ArrowUpRight, Send, ShieldAlert } from 'lucide-react';
import api from '../../api/axiosClient';
import { refreshMoney, useBalances, useConfig, usePaymentPost } from '../../api/queries';
import { download } from '../../api/download';
import { errorMessage } from '../../api/errors';
import { formatAmount } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import { useApproval } from '../../hooks/useApproval';
import DispensingStateMachine from './DispensingStateMachine';

const ACTIONS = {
  deposit: { label: 'Deposit', icon: ArrowDownRight },
  withdraw: { label: 'Withdraw', icon: ArrowUpRight },
  transfer: { label: 'Transfer', icon: Send },
};

const INPUT = 'bg-black border border-zinc-800 text-white px-4 py-3 rounded-xl focus:outline-none focus:border-emerald-500 w-full font-mono';

/** Deposits, withdrawals and transfers on the bank's ledger. */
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

  return (
    <section className="bg-zinc-950 border border-zinc-800 p-6 rounded-3xl shadow-xl">
      <h3 className="font-bold text-white text-xl">Move money</h3>
      <p className="text-sm text-zinc-500 mt-1 mb-5">
        Recorded on the bank&apos;s ledger. Available:{' '}
        <span className="font-mono text-zinc-300">
          {balance === undefined ? '…' : privacyMode ? '••••' : formatAmount(balance, currency)}
        </span>
      </p>

      <div className="flex bg-black p-1 rounded-xl border border-zinc-800 mb-4 max-w-md" role="tablist">
        {Object.entries(ACTIONS).filter(([id]) => id !== 'deposit' || canDeposit).map(([id, { label, icon: Icon }]) => (
          <button
            key={id}
            type="button"
            role="tab"
            aria-selected={action === id}
            onClick={() => { setAction(id); setProblem(''); }}
            className={`flex-1 flex items-center justify-center gap-2 px-3 py-2 rounded-lg text-sm font-bold ${action === id ? 'bg-emerald-600 text-white' : 'text-zinc-500 hover:text-white'}`}
          >
            <Icon size={16} /> {label}
          </button>
        ))}
      </div>

      {unprotected && action !== 'deposit' && (
        <p className="mb-4 p-3 bg-amber-500/10 border border-amber-500/20 rounded-xl text-amber-400 text-sm">
          To withdraw or transfer, first{' '}
          <Link to="/settings" className="font-bold underline">add a passkey or an authenticator app</Link>.
        </p>
      )}

      {problem && (
        <p role="alert" className="mb-4 p-3 bg-red-500/10 border border-red-500/20 rounded-xl flex items-center gap-2 text-red-400 text-sm font-bold">
          <ShieldAlert size={16} /> {problem}
        </p>
      )}

      <form onSubmit={submit} className="flex flex-col lg:flex-row gap-3" noValidate>
        <input aria-label="Amount" type="number" inputMode="decimal" step="any" min="0" placeholder="0.00" value={amount} onChange={(e) => setAmount(e.target.value)} className={`${INPUT} lg:max-w-xs`} />
        {action === 'transfer' && (
          <input aria-label="Recipient username" type="text" placeholder="Recipient username" value={recipient} onChange={(e) => setRecipient(e.target.value)} className={`${INPUT} lg:max-w-xs`} autoComplete="off" />
        )}
        <button type="submit" disabled={operation?.status === 'pending'} className="bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-8 py-3 rounded-xl font-bold">
          {ACTIONS[action].label} now
        </button>
      </form>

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
    </section>
  );
};

export default TransactionPanel;

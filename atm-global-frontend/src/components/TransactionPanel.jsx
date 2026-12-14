import React, { useState } from 'react';
import { ArrowDownRight, ArrowUpRight, Send, ShieldAlert } from 'lucide-react';
import { refreshMoney, useBalances, useConfig, usePaymentPost } from '../api/queries';
import { download } from '../api/download';
import { errorMessage } from '../api/errors';
import { formatAmount } from '../format';
import { useGlobal } from '../global';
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
  const [currency, setCurrency] = useState('USD');
  const [recipient, setRecipient] = useState('');
  const [operation, setOperation] = useState(null);
  const [problem, setProblem] = useState('');
  const post = usePaymentPost();
  const balances = useBalances();
  // Deposits make money from nothing, so the server allows them only in a demonstration
  const canDeposit = useConfig().data?.demoDeposits;
  const { privacyMode } = useGlobal();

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
    setOperation({ ...started, status: 'pending' });
    const body = action === 'transfer'
      ? { amount, currency, recipient: recipient.trim() }
      : { amount, currency };
    try {
      const transaction = await post(`/api/payments/${action}`, body);
      setOperation({ ...started, status: 'done', transaction });
      setAmount('');
    } catch (error) {
      setOperation({ ...started, status: 'error', error: errorMessage(error) });
    }
    refreshMoney();
  };

  const balance = currency === 'ETH' ? balances.data?.cryptoBalance : balances.data?.fiatBalance;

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

      {problem && (
        <p role="alert" className="mb-4 p-3 bg-red-500/10 border border-red-500/20 rounded-xl flex items-center gap-2 text-red-400 text-sm font-bold">
          <ShieldAlert size={16} /> {problem}
        </p>
      )}

      <form onSubmit={submit} className="flex flex-col lg:flex-row gap-3" noValidate>
        <input aria-label="Amount" type="number" inputMode="decimal" step="any" min="0" placeholder="0.00" value={amount} onChange={(e) => setAmount(e.target.value)} className={`${INPUT} lg:max-w-xs`} />
        <select aria-label="Currency" value={currency} onChange={(e) => setCurrency(e.target.value)} className={`${INPUT} lg:max-w-32`}>
          <option value="USD">USD</option>
          <option value="ETH">ETH</option>
        </select>
        {action === 'transfer' && (
          <input aria-label="Recipient username" type="text" placeholder="Recipient username" value={recipient} onChange={(e) => setRecipient(e.target.value)} className={`${INPUT} lg:max-w-xs`} autoComplete="off" />
        )}
        <button type="submit" disabled={operation?.status === 'pending'} className="bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-8 py-3 rounded-xl font-bold">
          {ACTIONS[action].label} now
        </button>
      </form>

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

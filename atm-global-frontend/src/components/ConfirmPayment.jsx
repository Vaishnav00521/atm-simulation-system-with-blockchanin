import React, { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { refreshMoney, usePaymentPost } from '../api/queries';
import { errorMessage } from '../api/errors';
import { formatAmount } from '../format';
import { useApproval } from '../hooks/useApproval';

/**
 * The only way a payment suggested by the assistant happens: the user reads exactly what
 * will be sent and presses Confirm. Give it a new `key` for each proposal.
 */
const ConfirmPayment = ({ proposal, onDone, onCancel }) => {
  const { t } = useTranslation();
  const post = usePaymentPost();
  const { withApproval, dialog } = useApproval();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const cancel = useRef(null);

  // Cancel has the focus, so that a stray Enter cannot pay
  useEffect(() => cancel.current?.focus(), []);

  const confirm = async () => {
    setBusy(true);
    setError('');
    const { action, amount, currency, target } = proposal;
    try {
      const body = action === 'transfer' ? { amount, currency, recipient: target } : { amount, currency };
      const terms = { type: action.toUpperCase(), amount, recipient: body.recipient };
      const transaction = await withApproval(terms, (approvalId) => post(`/api/payments/${action}`, body, approvalId));
      refreshMoney();
      onDone(transaction);
    } catch (problem) {
      if (!problem.cancelled) setError(errorMessage(problem));
      setBusy(false);
      refreshMoney();
    }
  };

  const rows = [
    [t('confirm.action'), t(`confirm.${proposal.action}`)],
    [t('confirm.amount'), formatAmount(proposal.amount, proposal.currency)],
    ...(proposal.target ? [[t('confirm.to'), proposal.target]] : []),
  ];

  return (
    <div className="absolute inset-0 z-30 bg-black/80 flex items-center justify-center p-4" onKeyDown={(e) => e.key === 'Escape' && !busy && onCancel()}>
      <div role="dialog" aria-modal="true" aria-label={t('confirm.title')} className="w-full bg-zinc-950 border border-zinc-700 rounded-2xl p-5 space-y-4">
        <h4 className="text-white font-bold">{t('confirm.title')}</h4>
        <dl className="space-y-2 text-sm">
          {rows.map(([label, value]) => (
            <div key={label} className="flex justify-between gap-4">
              <dt className="text-zinc-500">{label}</dt>
              <dd className="text-white font-bold font-mono break-all">{value}</dd>
            </div>
          ))}
        </dl>
        {dialog}
        {error && <p role="alert" className="text-sm text-red-400 font-bold">{error}</p>}
        <div className="flex gap-2">
          <button ref={cancel} type="button" disabled={busy} onClick={onCancel} className="flex-1 bg-zinc-900 border border-zinc-800 text-white py-2.5 rounded-xl text-sm font-bold disabled:opacity-50">
            {t('confirm.cancel')}
          </button>
          <button type="button" disabled={busy} onClick={confirm} className="flex-1 bg-emerald-600 hover:bg-emerald-500 text-white py-2.5 rounded-xl text-sm font-bold disabled:opacity-50">
            {t('confirm.confirm')}
          </button>
        </div>
      </div>
    </div>
  );
};

export default ConfirmPayment;

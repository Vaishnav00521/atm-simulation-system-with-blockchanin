import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api } from '../api';
import { date, money, t, todayIso } from '../i18n';
import { Badge, Errors, Field, Loading, Select, formValues, useAction, useLoad } from '../ui';

export default function InvoiceDetail({ business }) {
  const { id } = useParams();
  const path = `/api/businesses/${business.id}/invoices/${id}`;
  const { data: invoice, error: loadError, reload } = useLoad(path);
  if (!invoice) return <Loading error={loadError} />;
  const unpaid = invoice.status === 'OPEN' || invoice.status === 'OVERDUE' || invoice.status === 'ON_HOLD';

  return (
    <>
      <h1>{invoice.buyerName} · {invoice.number} <Badge status={invoice.status} /></h1>
      <section className="card">
        <ul className="list">
          <li><span>{t('total')}</span><span>{money(invoice.total)}</span></li>
          <li><span>{t('received')}</span><span>{money(invoice.paid)}</span></li>
          <li><span>{t('balance')}</span><b data-testid="balance">{money(invoice.balance)}</b></li>
          <li><span>{t('deliveryDate')}</span><span>{date(invoice.deliveryDate)}</span></li>
          <li><span>{t('due')}</span><b data-testid="due-date">{date(invoice.dueDate)}</b></li>
        </ul>
        <p>{t(invoice.reason)}</p>
        {invoice.interest != null && <p>{t('interest')}: <b>{money(invoice.interest)}</b></p>}
        {invoice.lawApplies && !invoice.rulesConfirmed && <p className="notice">{t('draftRules')}</p>}
        <div className="row">
          <Link className="button secondary" to={`/invoices/${id}/case`}>{t('caseFile')}</Link>
          <a href={invoice.payLink} target="_blank" rel="noreferrer">{t('payLink')}</a>
        </div>
      </section>

      {(invoice.status === 'OPEN' || invoice.status === 'OVERDUE') && <Remind business={business} path={path} onDone={reload} />}
      {unpaid && <RecordPayment path={path} balance={invoice.balance} onDone={reload} />}
      <History invoice={invoice} path={path} onDone={reload} />
      {unpaid && <Disputes invoice={invoice} path={path} onDone={reload} />}
    </>
  );
}

function Remind({ business, path, onDone }) {
  const [prepared, setPrepared] = useState(null);
  const { busy, error, run } = useAction();
  const prepare = (channel) => run(async () => {
    setPrepared({ channel, ...(await api(`${path}/reminders`, { method: 'POST', body: { channel } })) });
  });
  const markSent = () => run(async () => {
    await api(`/api/businesses/${business.id}/reminders/${prepared.id}/sent`, { method: 'POST' });
    setPrepared(null);
    onDone();
  });
  return (
    <section className="card">
      <h2>{t('remind')}</h2>
      {!prepared ? (
        <div className="row">
          <button type="button" disabled={busy} onClick={() => prepare('WHATSAPP')}>WhatsApp</button>
          <button type="button" className="secondary" disabled={busy} onClick={() => prepare('SMS')}>SMS</button>
        </div>
      ) : (
        <>
          <pre className="message" data-testid="message">{prepared.body}</pre>
          <div className="row">
            {/* A link the person taps, because browsers block windows opened after a wait */}
            <a className="button" href={prepared.link} target="_blank" rel="noreferrer">{prepared.channel === 'WHATSAPP' ? t('openWhatsApp') : t('openSms')}</a>
            <button type="button" className="secondary" disabled={busy} onClick={markSent}>{t('iSentIt')}</button>
          </div>
        </>
      )}
      <Errors message={error} />
    </section>
  );
}

function RecordPayment({ path, balance, onDone }) {
  const { busy, error, run } = useAction();
  // One key per attempt: a double tap or a retry records a single payment
  const [key, setKey] = useState(() => crypto.randomUUID());
  const submit = (event) => {
    event.preventDefault();
    const form = event.target;
    run(async () => {
      await api(`${path}/payments`, { method: 'POST', body: formValues(form), headers: { 'Idempotency-Key': key } });
      setKey(crypto.randomUUID());
      form.reset();
      onDone();
    });
  };
  return (
    <form className="card" onSubmit={submit} onChange={() => setKey(crypto.randomUUID())}>
      <h2>{t('recordPayment')}</h2>
      <Field label={`${t('received')} (₹)`} name="amount" type="number" step="0.01" min="0.01" max={balance} required inputMode="decimal" />
      <Field label={t('receivedOn')} name="receivedOn" type="date" required max={todayIso()} defaultValue={todayIso()} />
      <Select label={t('method')} name="method" options={['UPI', 'BANK', 'CHEQUE', 'CASH', 'OTHER'].map((v) => [v, t(v)])} />
      <Field label={t('reference')} name="reference" maxLength={100} />
      <button disabled={busy}>{t('save')}</button>
      <Errors message={error} />
    </form>
  );
}

function History({ invoice, path, onDone }) {
  const { busy, error, run } = useAction();
  const reverse = (paymentId) => run(async () => {
    await api(`${path}/payments/${paymentId}/reverse`, { method: 'POST' });
    onDone();
  });
  if (!invoice.payments.length && !invoice.reminders.length) return null;
  return (
    <section className="card">
      {invoice.payments.length > 0 && (
        <>
          <h2>{t('payments')}</h2>
          <ul className="list">
            {invoice.payments.map((p) => (
              <li key={p.id}>
                <span>{date(p.receivedOn)} · {t(p.method)} · {money(p.amount)}</span>
                {p.reversed
                  ? <span className="muted">{t('reversed')}</span>
                  : <button type="button" className="link" disabled={busy} onClick={() => reverse(p.id)}>{t('reverse')}</button>}
              </li>
            ))}
          </ul>
        </>
      )}
      {invoice.reminders.length > 0 && (
        <>
          <h2>{t('reminders')}</h2>
          <ul className="list">
            {invoice.reminders.map((r) => (
              <li key={r.id}><span>{date(r.preparedAt)} · {r.channel}</span><span className="muted">{r.sentAt ? t('sent') : t('notSent')}</span></li>
            ))}
          </ul>
        </>
      )}
      <Errors message={error} />
    </section>
  );
}

function Disputes({ invoice, path, onDone }) {
  const { busy, error, run } = useAction();
  const submit = (event) => {
    event.preventDefault();
    const values = formValues(event.target);
    run(async () => {
      await api(`${path}/objection`, { method: 'PUT', body: { objectedOn: values.objectedOn, removedOn: values.removedOn || null } });
      onDone();
    });
  };
  const cancel = () => {
    if (window.confirm(t('confirmCancel'))) {
      run(async () => {
        await api(`${path}/cancel`, { method: 'POST' });
        onDone();
      });
    }
  };
  return (
    <section className="card">
      <details>
        <summary>{t('objection')}</summary>
        <form onSubmit={submit}>
          <Field label={t('objectedOn')} name="objectedOn" type="date" required min={invoice.deliveryDate} max={todayIso()} defaultValue={invoice.objectedOn ?? ''} />
          <Field label={t('removedOn')} name="removedOn" type="date" max={todayIso()} defaultValue={invoice.objectionRemovedOn ?? ''} />
          <button disabled={busy}>{t('save')}</button>
        </form>
      </details>
      <p><button type="button" className="link" disabled={busy} onClick={cancel}>{t('cancelInvoice')}</button></p>
      <Errors message={error} />
    </section>
  );
}

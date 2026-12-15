import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ExternalLink, FolderArchive, History as HistoryIcon, IndianRupee, Link2, MessageCircle, MessageSquareText, Send } from 'lucide-react';
import { api } from '../api';
import { date, money, t, todayIso } from '../i18n';
import { Badge, Errors, Field, Loading, Notice, Select, Tilt, formValues, useAction, useLoad } from '../ui';

export default function InvoiceDetail({ business }) {
  const { id } = useParams();
  const path = `/api/businesses/${business.id}/invoices/${id}`;
  const { data: invoice, error: loadError, reload } = useLoad(path);
  if (!invoice) return <Loading error={loadError} />;
  const unpaid = invoice.status === 'OPEN' || invoice.status === 'OVERDUE' || invoice.status === 'ON_HOLD';

  return (
    <>
      <div className="page-head">
        <div>
          <span className="eyebrow">{t('invoices')}</span>
          <h1>{invoice.buyerName} · {invoice.number} <Badge status={invoice.status} /></h1>
        </div>
      </div>

      <div className="detail-grid">
        <div>
          {/* The invoice as a sheet of paper */}
          <Tilt as="section" className="card paper sheet">
            <div className="sheet-top">
              <div>
                <p className="sheet-title">{t('invoiceWord')} {invoice.number}</p>
                <span className="muted">{invoice.buyerName}</span>
              </div>
              <div style={{ textAlign: 'right' }}>
                <span className="muted">{t('balance')}</span>
                <div className="big-balance numerals" data-testid="balance">{money(invoice.balance)}</div>
              </div>
            </div>
            <ul className="list">
              <li><span>{t('total')}</span><span className="numerals">{money(invoice.total)}</span></li>
              <li><span>{t('received')}</span><span className="numerals">{money(invoice.paid)}</span></li>
              <li><span>{t('deliveryDate')}</span><span>{date(invoice.deliveryDate)}</span></li>
              <li><span>{t('due')}</span><b data-testid="due-date">{date(invoice.dueDate)}</b></li>
            </ul>
            <div className="rule" />
            <p>{t(invoice.reason)}</p>
            {invoice.interest != null && <p>{t('interest')}: <b className="numerals">{money(invoice.interest)}</b></p>}
            {invoice.lawApplies && !invoice.rulesConfirmed && <Notice>{t('draftRules')}</Notice>}
            <div className="row no-print">
              <Link className="button secondary" to={`/invoices/${id}/case`}><FolderArchive aria-hidden="true" />{t('caseFile')}</Link>
              <a href={invoice.payLink} target="_blank" rel="noreferrer">{t('payLink')}<ExternalLink aria-hidden="true" width={15} height={15} /></a>
              <NewPayLink path={path} onDone={reload} />
            </div>
          </Tilt>

          {(invoice.status === 'OPEN' || invoice.status === 'OVERDUE') && <Remind business={business} path={path} onDone={reload} />}
          {unpaid && <RecordPayment path={path} balance={invoice.balance} onDone={reload} />}
        </div>

        <div>
          <History invoice={invoice} path={path} onDone={reload} />
          {unpaid && <Disputes invoice={invoice} path={path} onDone={reload} />}
        </div>
      </div>
    </>
  );
}

function NewPayLink({ path, onDone }) {
  const [done, setDone] = useState(false);
  const { busy, error, run } = useAction();
  const replace = () => run(async () => {
    await api(`${path}/pay-link`, { method: 'POST' });
    setDone(true);
    onDone();
  });
  return (
    <>
      <button type="button" className="link" disabled={busy} onClick={replace}><Link2 aria-hidden="true" />{t('newPayLink')}</button>
      {done && <span className="muted">{t('newPayLinkDone')}</span>}
      <Errors message={error} />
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
      <div className="card-head">
        <h2>{t('remind')}</h2>
        <span className="icon-badge" aria-hidden="true"><Send /></span>
      </div>
      {!prepared ? (
        <div className="row">
          <button type="button" disabled={busy} onClick={() => prepare('WHATSAPP')}><MessageCircle aria-hidden="true" />WhatsApp</button>
          <button type="button" className="secondary" disabled={busy} onClick={() => prepare('SMS')}><MessageSquareText aria-hidden="true" />SMS</button>
        </div>
      ) : (
        <div className="step-in">
          <pre className="message" data-testid="message">{prepared.body}</pre>
          <div className="row end">
            {/* A link the person taps, because browsers block windows opened after a wait */}
            <a className="button" href={prepared.link} target="_blank" rel="noreferrer">{prepared.channel === 'WHATSAPP' ? t('openWhatsApp') : t('openSms')}</a>
            <button type="button" className="secondary" disabled={busy} onClick={markSent}>{t('iSentIt')}</button>
          </div>
        </div>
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
      <div className="card-head">
        <h2>{t('recordPayment')}</h2>
        <span className="icon-badge" aria-hidden="true"><IndianRupee /></span>
      </div>
      <div className="field-row">
        <Field label={`${t('received')} (₹)`} name="amount" type="number" step="0.01" min="0.01" max={balance} required inputMode="decimal" />
        <Field label={t('receivedOn')} name="receivedOn" type="date" required max={todayIso()} defaultValue={todayIso()} />
      </div>
      <div className="field-row">
        <Select label={t('method')} name="method" options={['UPI', 'BANK', 'CHEQUE', 'CASH', 'OTHER'].map((v) => [v, t(v)])} />
        <Field label={t('reference')} name="reference" maxLength={100} />
      </div>
      <button disabled={busy}>{t('save')}</button>
      <Errors message={error} />
    </form>
  );
}

/** Everything that has happened to the invoice, oldest first, on one line. */
function History({ invoice, path, onDone }) {
  const { busy, error, run } = useAction();
  const reverse = (paymentId) => run(async () => {
    await api(`${path}/payments/${paymentId}/reverse`, { method: 'POST' });
    onDone();
  });

  const events = [
    { key: 'dated', on: invoice.invoiceDate, done: true, body: <span>{t('invoiceDated')}</span> },
    invoice.deliveryDate && { key: 'delivered', on: invoice.deliveryDate, done: true, body: <span>{t('delivered')}</span> },
    ...invoice.reminders.map((r) => ({
      key: `r${r.id}`,
      on: r.preparedAt,
      done: Boolean(r.sentAt),
      body: (
        <>
          <span>{t('reminderWord')} · {r.channel}</span>
          <span className="muted">{r.sentAt ? t('sent') : t('notSent')}</span>
        </>
      ),
    })),
    ...invoice.payments.map((p) => ({
      key: `p${p.id}`,
      on: p.receivedOn,
      done: !p.reversed,
      body: (
        <>
          <span>{t(p.method)} · <b className="numerals">{money(p.amount)}</b></span>
          {p.reversed
            ? <span className="muted">{t('reversed')}</span>
            : <button type="button" className="link" disabled={busy} onClick={() => reverse(p.id)}>{t('reverse')}</button>}
        </>
      ),
    })),
    invoice.status === 'PAID' && { key: 'paid', on: null, done: true, body: <b>{t('paidInFull')}</b> },
  ].filter(Boolean);
  // Oldest first; "paid in full" (no date of its own) comes last
  const sorted = events.sort((a, b) => (a.on ?? '9999').localeCompare(b.on ?? '9999'));

  return (
    <section className="card">
      <div className="card-head">
        <h2>{t('timeline')}</h2>
        <span className="icon-badge" aria-hidden="true"><HistoryIcon /></span>
      </div>
      {/* Keyed by length: a new event draws the line again */}
      <ol className="timeline" key={sorted.length}>
        {sorted.map((event) => (
          <li key={event.key} className={event.done ? 'done' : ''}>
            {event.on && <span className="when">{date(event.on)}</span>}
            {event.body}
          </li>
        ))}
      </ol>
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

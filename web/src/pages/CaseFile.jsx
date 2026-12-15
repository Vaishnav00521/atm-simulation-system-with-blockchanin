import { Link, useParams } from 'react-router-dom';
import { Printer } from 'lucide-react';
import { money, t } from '../i18n';
import { Loading, useLoad } from '../ui';

// In English, the working language of the dispute portal. The browser prints it to PDF,
// which shows Indian-language names correctly.
const day = (value) => (value ? new Intl.DateTimeFormat('en-IN', { day: '2-digit', month: 'short', year: 'numeric' }).format(new Date(value)) : '—');

const REASONS = {
  LAW_AGREED: 'Agreed date in the written agreement (within 45 days of acceptance)',
  LAW_CAPPED: '45 days from acceptance (the agreed period was longer)',
  LAW_NO_AGREEMENT: '15 days from acceptance (no written agreement)',
  TERMS_TRADER: 'Agreed terms (supplier is a trader)',
  TERMS_MEDIUM: 'Agreed terms (supplier is a medium enterprise)',
  TERMS_UNREGISTERED: 'Agreed terms (no Udyam registration recorded)',
  OBJECTION_OPEN: 'Not determined: an objection is unresolved',
};

export default function CaseFile({ business }) {
  const { id } = useParams();
  const base = `/api/businesses/${business.id}`;
  const { data: invoice, error } = useLoad(`${base}/invoices/${id}`);
  const { data: details, error: detailsError } = useLoad(base);
  const { data: buyers, error: buyersError } = useLoad(`${base}/buyers`);
  if (!invoice || !details || !buyers) return <Loading error={error || detailsError || buyersError} />;
  const buyer = buyers.find((b) => b.id === invoice.buyerId);

  return (
    <article className="paper casefile" lang="en">
      <div className="toolbar no-print">
        <button type="button" onClick={() => window.print()}><Printer aria-hidden="true" />{t('print')}</button>
        <Link to={`/invoices/${id}`}>{t('back')}</Link>
      </div>
      <h1>Payment record: invoice {invoice.number}</h1>
      {!invoice.rulesConfirmed && <p className="notice">Draft. The legal dates and interest below have not been checked by a professional. Verify before filing or relying on them.</p>}

      <h2>Parties</h2>
      <table><tbody>
        <tr><th>Supplier</th><td>{details.legalName}<br />Udyam: {details.udyamNumber ?? 'not recorded'} ({details.udyamCategory}, {details.activity})<br />GSTIN: {details.gstin ?? '—'}</td></tr>
        <tr><th>Buyer</th><td>{buyer?.name}<br />GSTIN: {buyer?.gstin ?? '—'}<br />{buyer?.phone ?? ''}</td></tr>
      </tbody></table>

      <h2>Invoice</h2>
      <table><tbody>
        <tr><th>Invoice date</th><td>{day(invoice.invoiceDate)}</td></tr>
        <tr><th>Delivered</th><td>{day(invoice.deliveryDate)}</td></tr>
        <tr><th>Description</th><td>{invoice.description || '—'}</td></tr>
        <tr><th>Amount, GST, total</th><td>{money(invoice.subtotal)} + {money(invoice.tax)} = {money(invoice.total)}</td></tr>
        <tr><th>Written agreement</th><td>{invoice.writtenAgreement ? `Yes, ${invoice.paymentDays ?? '—'} days (attach a copy)` : 'No'}</td></tr>
        {invoice.objectedOn && <tr><th>Objection</th><td>Received {day(invoice.objectedOn)}; resolved {day(invoice.objectionRemovedOn)}</td></tr>}
        <tr><th>Due date</th><td>{day(invoice.dueDate)}<br />{REASONS[invoice.reason]}</td></tr>
        <tr><th>Outstanding today</th><td>{money(invoice.balance)}{invoice.daysOverdue > 0 && `, ${invoice.daysOverdue} days overdue`}</td></tr>
        {invoice.interest != null && <tr><th>Estimated interest</th><td>{money(invoice.interest)} (compound, monthly rests, three times the RBI Bank Rate)</td></tr>}
      </tbody></table>

      <h2>Payments received</h2>
      <table>
        <thead><tr><th>Date</th><th>Method</th><th>Reference</th><th>Amount</th></tr></thead>
        <tbody>
          {invoice.payments.filter((p) => !p.reversed).map((p) => <tr key={p.id}><td>{day(p.receivedOn)}</td><td>{p.method}</td><td>{p.reference ?? ''}</td><td>{money(p.amount)}</td></tr>)}
          {!invoice.payments.some((p) => !p.reversed) && <tr><td colSpan="4">None</td></tr>}
        </tbody>
      </table>

      <h2>Reminders sent</h2>
      <table>
        <thead><tr><th>Sent</th><th>By</th><th>Message</th></tr></thead>
        <tbody>
          {invoice.reminders.filter((r) => r.sentAt).map((r) => <tr key={r.id}><td>{new Date(r.sentAt).toLocaleString('en-IN')}</td><td>{r.channel}</td><td className="pre-wrap">{r.body}</td></tr>)}
          {!invoice.reminders.some((r) => r.sentAt) && <tr><td colSpan="3">None recorded</td></tr>}
        </tbody>
      </table>
      <p className="muted">Reminder times are as recorded by the supplier. Attach the purchase order, proof of delivery and the agreement.</p>
    </article>
  );
}

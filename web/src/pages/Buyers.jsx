import { useState } from 'react';
import { Link } from 'react-router-dom';
import { FileSpreadsheet, UserPlus, Users } from 'lucide-react';
import { api } from '../api';
import { fill, money, t } from '../i18n';
import { EmptyState, Errors, Field, Loading, PageHeader, Reveal, Select, formValues, initials, useAction, useLoad } from '../ui';

const UNPAID = ['OPEN', 'OVERDUE', 'ON_HOLD'];

/** Whole paise from an amount string, so totals add exactly. */
const paise = (value) => {
  const [whole, part = ''] = String(value ?? '0').split('.');
  return Number(whole) * 100 + Number(part.padEnd(2, '0').slice(0, 2));
};

/** What the app already knows about a buyer's invoices: open, overdue, outstanding, oldest delay. */
const summarise = (invoices) => {
  const byBuyer = new Map();
  for (const invoice of invoices ?? []) {
    if (!UNPAID.includes(invoice.status)) continue;
    const entry = byBuyer.get(invoice.buyerId) ?? { open: 0, overdue: 0, owed: 0, latest: 0 };
    entry.open += 1;
    entry.owed += paise(invoice.balance);
    if (invoice.status === 'OVERDUE') entry.overdue += 1;
    entry.latest = Math.max(entry.latest, invoice.daysOverdue ?? 0);
    byBuyer.set(invoice.buyerId, entry);
  }
  return byBuyer;
};

/** How this buyer has paid, in words, from the business's own invoices; none yet says so. */
const PaymentRecord = ({ record }) => {
  if (!record) return null;
  if (record.paid === 0) return <p className="muted behaviour record">{t('noPaidYet')}</p>;
  let line;
  if (record.rated === 0) line = fill('paidNoDueDate', { n: record.paid });
  else if (record.late === 0) line = fill('paidAlwaysOnTime', { n: record.paid });
  else line = fill('paidLateOften', { late: record.late, rated: record.rated, days: record.averageDaysLate });
  return (
    <div className="behaviour record">
      <p className="muted">{line}</p>
      <ul className="chips" aria-label={t('lastPayments')}>
        {record.recent.map((p) => {
          const text = p.dueDate && p.daysLate > 0 ? fill('lateByDays', { n: p.daysLate }) : t('onTime');
          return (
            <li key={p.invoiceId} className={p.daysLate > 0 ? 'chip late' : 'chip'} title={`${p.number}: ${text}`}>
              <span className="sr-only">{p.number}: </span>{p.daysLate > 0 ? `+${p.daysLate}` : '✓'}<span className="sr-only"> {text}</span>
            </li>
          );
        })}
      </ul>
    </div>
  );
};

export default function Buyers({ business }) {
  const path = `/api/businesses/${business.id}/buyers`;
  const { data, error: loadError, reload } = useLoad(path);
  const { data: invoices } = useLoad(`/api/businesses/${business.id}/invoices`);
  const [editing, setEditing] = useState(null); // a buyer, {} for a new one, or null
  const { busy, error, run } = useAction();

  const submit = (event) => {
    event.preventDefault();
    const values = formValues(event.target);
    const body = {
      ...values,
      writtenAgreement: values.writtenAgreement === 'on',
      noReminders: values.noReminders === 'on',
      paymentDays: values.paymentDays === '' ? null : Number(values.paymentDays),
    };
    run(async () => {
      await api(editing.id ? `${path}/${editing.id}` : path, { method: editing.id ? 'PUT' : 'POST', body });
      setEditing(null);
      reload();
    });
  };

  if (!data) return <Loading error={loadError} />;
  const facts = summarise(invoices);

  return (
    <>
      <PageHeader title={t('buyers')}>
        {!editing && <button type="button" onClick={() => setEditing({})}><UserPlus aria-hidden="true" />{t('addBuyer')}</button>}
        <Link className="button secondary" to="/import"><FileSpreadsheet aria-hidden="true" />{t('importExcel')}</Link>
      </PageHeader>

      {editing && (
        <form className="card step-in" onSubmit={submit} key={editing.id ?? 'new'}>
          <h2>{editing.id ? editing.name : t('addBuyer')}</h2>
          <div className="field-row">
            <Field label={t('name')} name="name" required maxLength={150} defaultValue={editing.name ?? ''} />
            <Field label={t('mobile')} name="phone" type="tel" defaultValue={editing.phone ?? ''} />
          </div>
          <div className="field-row">
            <Field label="GSTIN" name="gstin" maxLength={15} defaultValue={editing.gstin ?? ''} />
            <Select label={t('language')} name="language" defaultValue={editing.language ?? 'en'} options={[['en', 'English'], ['hi', 'हिन्दी']]} />
          </div>
          <label className="check"><input type="checkbox" name="writtenAgreement" defaultChecked={editing.writtenAgreement} />{t('written')}</label>
          <Field label={t('days')} name="paymentDays" type="number" min="0" max="365" defaultValue={editing.paymentDays ?? ''} />
          <label className="check"><input type="checkbox" name="noReminders" defaultChecked={editing.noReminders} />{t('mute')}</label>
          <div className="row">
            <button disabled={busy}>{t('save')}</button>
            <button type="button" className="secondary" onClick={() => setEditing(null)}>{t('back')}</button>
          </div>
          <Errors message={error} />
        </form>
      )}

      {data.length === 0 ? (
        <section className="card"><EmptyState icon={Users}><p>{t('noBuyers')}</p></EmptyState></section>
      ) : (
        <ul className="buyer-grid">
          {data.map((b, i) => {
            const known = facts.get(b.id);
            return (
              <Reveal as="li" key={b.id} delay={i} className="card buyer-card">
                <span className="avatar" aria-hidden="true">{initials(b.name)}</span>
                <button type="button" className="link" onClick={() => setEditing(b)}>{b.name}</button>
                <span className="muted">
                  {b.phone || '—'}
                  {b.paymentDays != null && ` · ${fill('daysTerms', { n: b.paymentDays })}`}
                </span>
                <div className="facts">
                  {known ? (
                    <>
                      <span className="badge OPEN">{fill('openCount', { n: known.open })}</span>
                      {known.overdue > 0 && <span className="badge OVERDUE">{fill('overdueCount', { n: known.overdue })}</span>}
                      <span className="badge">{money(known.owed / 100)}</span>
                    </>
                  ) : invoices && <span className="badge PAID">{t('allPaid')}</span>}
                </div>
                {known?.latest > 0 && <p className="muted behaviour">{fill('longestLate', { n: known.latest })}</p>}
                <PaymentRecord record={b.paymentRecord} />
              </Reveal>
            );
          })}
        </ul>
      )}
    </>
  );
}

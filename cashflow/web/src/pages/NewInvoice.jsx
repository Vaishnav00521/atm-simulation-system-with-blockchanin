import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Save, UserPlus } from 'lucide-react';
import { api } from '../api';
import { date, money, t, todayIso } from '../i18n';
import { EmptyState, Errors, Field, Loading, PageHeader, Select, Tilt, formValues, useAction, useLoad } from '../ui';

/** Whole paise from what was typed ("1234.5" is 123450), so the preview adds without rounding. */
const paise = (value) => {
  const match = /^\s*(\d+)(?:\.(\d{0,2}))?/.exec(String(value ?? ''));
  return match ? Number(match[1]) * 100 + Number((match[2] ?? '').padEnd(2, '0')) : 0;
};

/**
 * A new invoice. The three parts of the form light up in the stepper as they are filled, and on
 * wide screens the invoice is drawn as paper beside the form while the owner types.
 */
export default function NewInvoice({ business }) {
  const base = `/api/businesses/${business.id}`;
  const { data: buyers, error: loadError } = useLoad(`${base}/buyers`);
  const { busy, error, run } = useAction();
  const navigate = useNavigate();
  const [values, setValues] = useState({ invoiceDate: todayIso() });

  const submit = (event) => {
    event.preventDefault();
    const entered = formValues(event.target);
    const body = { ...entered, buyerId: Number(entered.buyerId), deliveryDate: entered.deliveryDate || null, tax: entered.tax || '0' };
    run(async () => {
      const created = await api(`${base}/invoices`, { method: 'POST', body });
      navigate(`/invoices/${created.id}`);
    });
  };

  if (!buyers) return <Loading error={loadError} />;
  if (buyers.length === 0) {
    return (
      <section className="card">
        <EmptyState icon={UserPlus}><p>{t('noBuyers')} <Link to="/buyers">{t('addBuyer')}</Link></p></EmptyState>
      </section>
    );
  }

  const buyer = buyers.find((b) => String(b.id) === String(values.buyerId ?? buyers[0].id));
  const steps = [
    ['stepBuyer', Boolean(buyer)],
    ['stepInvoice', Boolean(values.number?.trim() && values.invoiceDate)],
    ['stepAmount', paise(values.subtotal) > 0],
  ];
  const current = steps.findIndex(([, done]) => !done);
  const done = steps.filter(([, ok]) => ok).length;
  const total = paise(values.subtotal) + paise(values.tax);

  return (
    <>
      <PageHeader eyebrow={t('invoices')} title={t('newInvoice')} />
      <div className="compose">
        <form className="card" onSubmit={submit} onInput={(e) => setValues(formValues(e.currentTarget))}>
          <ol className="stepper" aria-hidden="true">
            {steps.map(([key, ok], i) => <li key={key} className={ok ? 'done' : i === current ? 'current' : ''}>{t(key)}</li>)}
          </ol>
          <div className="progress" aria-hidden="true"><span style={{ '--done': done / steps.length }} /></div>

          <fieldset className="form-section">
            <legend>{t('stepBuyer')}</legend>
            <Select label={t('buyer')} name="buyerId" options={buyers.map((b) => [b.id, b.name])} />
          </fieldset>
          <fieldset className="form-section">
            <legend>{t('stepInvoice')}</legend>
            <Field label={t('number')} name="number" required maxLength={40} />
            <div className="field-row">
              <Field label={t('invoiceDate')} name="invoiceDate" type="date" required max={todayIso()} defaultValue={todayIso()} />
              <Field label={t('deliveryDate')} name="deliveryDate" type="date" max={todayIso()} />
            </div>
            <Field label={t('description')} name="description" maxLength={500} />
          </fieldset>
          <fieldset className="form-section">
            <legend>{t('stepAmount')}</legend>
            <div className="field-row">
              <Field label={t('amount')} name="subtotal" type="number" min="0.01" step="0.01" inputMode="decimal" required />
              <Field label={t('tax')} name="tax" type="number" min="0" step="0.01" inputMode="decimal" />
            </div>
          </fieldset>
          <button disabled={busy}><Save aria-hidden="true" />{t('save')}</button>
          <Errors message={error} />
        </form>

        {/* A drawing of what is typed; the form beside it is what screen readers use */}
        <div className="preview" aria-hidden="true">
          <span className="eyebrow">{t('preview')}</span>
          <Tilt className="paper paper-preview">
            <div className="pp-head">
              <div>
                <div className="pp-title">{t('invoiceWord')}</div>
                <div className="muted">{values.number?.trim() || '—'}</div>
              </div>
              <div style={{ textAlign: 'right' }}>
                <b>{business.legalName}</b>
                <div className="muted">→ {buyer?.name}</div>
              </div>
            </div>
            <dl>
              <dt>{t('invoiceDate')}</dt><dd>{date(values.invoiceDate)}</dd>
              <dt>{t('deliveryDate')}</dt><dd>{date(values.deliveryDate)}</dd>
              <dt>{t('description')}</dt><dd>{values.description?.trim() || <span className="pp-blank">—</span>}</dd>
              <dt>{t('amount')}</dt><dd>{money(paise(values.subtotal) / 100)}</dd>
              <dt>{t('tax')}</dt><dd>{money(paise(values.tax) / 100)}</dd>
            </dl>
            <div className="pp-total"><span>{t('total')}</span><span className="numerals">{money(total / 100)}</span></div>
            <p className="muted" style={{ marginTop: '0.9rem', marginBottom: 0 }}>{t('due')}: {t('dueAfterSave')}</p>
          </Tilt>
        </div>
      </div>
    </>
  );
}

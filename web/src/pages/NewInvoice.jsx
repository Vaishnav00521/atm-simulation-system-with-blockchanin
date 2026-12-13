import { Link, useNavigate } from 'react-router-dom';
import { api } from '../api';
import { t, todayIso } from '../i18n';
import { Errors, Field, Loading, Select, formValues, useAction, useLoad } from '../ui';

export default function NewInvoice({ business }) {
  const base = `/api/businesses/${business.id}`;
  const { data: buyers, error: loadError } = useLoad(`${base}/buyers`);
  const { busy, error, run } = useAction();
  const navigate = useNavigate();

  const submit = (event) => {
    event.preventDefault();
    const values = formValues(event.target);
    const body = { ...values, buyerId: Number(values.buyerId), deliveryDate: values.deliveryDate || null, tax: values.tax || '0' };
    run(async () => {
      const created = await api(`${base}/invoices`, { method: 'POST', body });
      navigate(`/invoices/${created.id}`);
    });
  };

  if (!buyers) return <Loading error={loadError} />;
  if (buyers.length === 0) {
    return <p>{t('noBuyers')} <Link to="/buyers">{t('addBuyer')}</Link></p>;
  }
  return (
    <form className="card" onSubmit={submit}>
      <h2>{t('newInvoice')}</h2>
      <Select label={t('buyer')} name="buyerId" options={buyers.map((b) => [b.id, b.name])} />
      <Field label={t('number')} name="number" required maxLength={40} />
      <Field label={t('invoiceDate')} name="invoiceDate" type="date" required max={todayIso()} defaultValue={todayIso()} />
      <Field label={t('deliveryDate')} name="deliveryDate" type="date" max={todayIso()} />
      <Field label={t('description')} name="description" maxLength={500} />
      <Field label={t('amount')} name="subtotal" type="number" min="0.01" step="0.01" inputMode="decimal" required />
      <Field label={t('tax')} name="tax" type="number" min="0" step="0.01" inputMode="decimal" />
      <button disabled={busy}>{t('save')}</button>
      <Errors message={error} />
    </form>
  );
}

import { useState } from 'react';
import { api } from '../api';
import { t } from '../i18n';
import { Errors, Field, Select, formValues, useAction } from '../ui';

/** Creates a business, or with `business` edits it. */
export default function BusinessForm({ business, onSaved }) {
  const { busy, error, run } = useAction();
  const [saved, setSaved] = useState(false);

  const submit = (event) => {
    event.preventDefault();
    const body = formValues(event.target);
    setSaved(false);
    run(async () => {
      await api(business ? `/api/businesses/${business.id}` : '/api/businesses', { method: business ? 'PUT' : 'POST', body });
      setSaved(true);
      onSaved();
    });
  };

  return (
    <form className="card" onSubmit={submit}>
      <h2>{business ? t('settings') : t('setUp')}</h2>
      <Field label={t('legalName')} name="legalName" required maxLength={150} defaultValue={business?.legalName ?? ''} />
      <Field label={t('udyam')} name="udyamNumber" maxLength={30} placeholder="UDYAM-XX-00-0000000" defaultValue={business?.udyamNumber ?? ''} />
      <Select label={t('category')} name="udyamCategory" defaultValue={business?.udyamCategory ?? 'MICRO'} options={['MICRO', 'SMALL', 'MEDIUM'].map((v) => [v, t(v)])} />
      <Select label={t('activity')} name="activity" defaultValue={business?.activity ?? 'MANUFACTURING'} options={['MANUFACTURING', 'SERVICES', 'TRADING'].map((v) => [v, t(v)])} />
      <Field label={t('gstin')} name="gstin" maxLength={15} defaultValue={business?.gstin ?? ''} />
      <Field label={t('upi')} name="upiId" maxLength={100} placeholder="name@bank" defaultValue={business?.upiId ?? ''} />
      <button disabled={busy}>{t('save')}</button>
      {saved && !error && <span role="status"> {t('saved')}</span>}
      <Errors message={error} />
    </form>
  );
}

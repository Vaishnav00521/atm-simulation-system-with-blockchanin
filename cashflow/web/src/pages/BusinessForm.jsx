import { useState } from 'react';
import { Building2, Check } from 'lucide-react';
import { api } from '../api';
import { fill, t } from '../i18n';
import { Errors, Field, Select, formValues, useAction } from '../ui';

/**
 * Creates a business, or with `business` edits it. The three parts light up in the stepper as
 * they are filled; everything stays on one page so nothing is hidden behind a "Next".
 */
export default function BusinessForm({ business, onSaved }) {
  const { busy, error, run } = useAction();
  const [saved, setSaved] = useState(false);
  const [values, setValues] = useState(() => ({
    legalName: business?.legalName ?? '', udyamNumber: business?.udyamNumber ?? '', upiId: business?.upiId ?? '',
  }));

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

  const steps = [
    ['stepAbout', Boolean(values.legalName?.trim())],
    ['stepRegistration', Boolean(values.udyamNumber?.trim())],
    ['stepPayments', Boolean(values.upiId?.trim())],
  ];
  const done = steps.filter(([, ok]) => ok).length;
  const current = steps.findIndex(([, ok]) => !ok);

  return (
    <form className="card" onSubmit={submit} onInput={(e) => setValues(formValues(e.currentTarget))}>
      <div className="card-head">
        <h2>{business ? t('businessDetails') : t('setUp')}</h2>
        <span className="icon-badge" aria-hidden="true"><Building2 /></span>
      </div>
      {!business && <p className="muted">{t('setUpLead')}</p>}
      <ol className="stepper" aria-hidden="true">
        {steps.map(([key, ok], i) => <li key={key} className={ok ? 'done' : i === current ? 'current' : ''}>{t(key)}</li>)}
      </ol>
      <div className="progress" aria-hidden="true"><span style={{ '--done': done / steps.length }} /></div>
      <p className="muted">{fill('filledOf', { done, total: steps.length })}</p>

      <fieldset className="form-section">
        <legend>{t('stepAbout')}</legend>
        <Field label={t('legalName')} name="legalName" required maxLength={150} defaultValue={business?.legalName ?? ''} />
        <div className="field-row">
          <Select label={t('category')} name="udyamCategory" defaultValue={business?.udyamCategory ?? 'MICRO'} options={['MICRO', 'SMALL', 'MEDIUM'].map((v) => [v, t(v)])} />
          <Select label={t('activity')} name="activity" defaultValue={business?.activity ?? 'MANUFACTURING'} options={['MANUFACTURING', 'SERVICES', 'TRADING'].map((v) => [v, t(v)])} />
        </div>
      </fieldset>
      <fieldset className="form-section">
        <legend>{t('stepRegistration')}</legend>
        <Field label={t('udyam')} name="udyamNumber" maxLength={30} placeholder="UDYAM-XX-00-0000000" defaultValue={business?.udyamNumber ?? ''} />
        <Field label={t('gstin')} name="gstin" maxLength={15} defaultValue={business?.gstin ?? ''} />
      </fieldset>
      <fieldset className="form-section">
        <legend>{t('stepPayments')}</legend>
        <Field label={t('upi')} name="upiId" maxLength={100} placeholder="name@bank" defaultValue={business?.upiId ?? ''} />
      </fieldset>
      <div className="row">
        <button disabled={busy}>{t('save')}</button>
        {saved && !error && <span role="status" className="saved-note"><Check aria-hidden="true" /> {t('saved')}</span>}
      </div>
      <Errors message={error} />
    </form>
  );
}

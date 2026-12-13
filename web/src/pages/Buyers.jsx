import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { t } from '../i18n';
import { Errors, Field, Loading, Select, formValues, useAction, useLoad } from '../ui';

export default function Buyers({ business }) {
  const path = `/api/businesses/${business.id}/buyers`;
  const { data, error: loadError, reload } = useLoad(path);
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
  return (
    <>
      <h1>{t('buyers')}</h1>
      {editing ? (
        <form className="card" onSubmit={submit} key={editing.id ?? 'new'}>
          <Field label={t('name')} name="name" required maxLength={150} defaultValue={editing.name ?? ''} />
          <Field label={t('mobile')} name="phone" type="tel" defaultValue={editing.phone ?? ''} />
          <Field label="GSTIN" name="gstin" maxLength={15} defaultValue={editing.gstin ?? ''} />
          <Select label={t('language')} name="language" defaultValue={editing.language ?? 'en'} options={[['en', 'English'], ['hi', 'हिन्दी']]} />
          <label><input type="checkbox" name="writtenAgreement" defaultChecked={editing.writtenAgreement} />{t('written')}</label>
          <Field label={t('days')} name="paymentDays" type="number" min="0" max="365" defaultValue={editing.paymentDays ?? ''} />
          <label><input type="checkbox" name="noReminders" defaultChecked={editing.noReminders} />{t('mute')}</label>
          <div className="row">
            <button disabled={busy}>{t('save')}</button>
            <button type="button" className="secondary" onClick={() => setEditing(null)}>{t('back')}</button>
          </div>
          <Errors message={error} />
        </form>
      ) : (
        <p className="row">
          <button type="button" onClick={() => setEditing({})}>{t('addBuyer')}</button>
          <Link className="button secondary" to="/import">{t('importExcel')}</Link>
        </p>
      )}
      <section className="card">
        {data.length === 0 ? <p className="muted">{t('noBuyers')}</p> : (
          <ul className="list">
            {data.map((b) => (
              <li key={b.id}>
                <button type="button" className="link" onClick={() => setEditing(b)}>{b.name}</button>
                <span className="muted">{b.phone}{b.paymentDays != null && ` · ${b.paymentDays} d`}</span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}

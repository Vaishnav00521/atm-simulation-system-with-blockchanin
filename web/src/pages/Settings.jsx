import { api } from '../api';
import { t } from '../i18n';
import { Errors, Field, Loading, Select, formValues, useAction, useLoad } from '../ui';
import BusinessForm from './BusinessForm';

export default function Settings({ business, onChanged }) {
  const base = `/api/businesses/${business.id}`;
  const { data, error, reload } = useLoad(base);
  if (!data) return <Loading error={error} />;
  if (data.role !== 'OWNER') return <p className="muted">{t(data.role)}</p>;
  return (
    <>
      <h1>{t('settings')}</h1>
      <BusinessForm business={data} onSaved={() => { reload(); onChanged(); }} />
      <Team base={base} />
    </>
  );
}

function Team({ base }) {
  const { data, error: loadError, reload } = useLoad(`${base}/members`);
  const { busy, error, run } = useAction();

  const add = (event) => {
    event.preventDefault();
    const form = event.target;
    run(async () => {
      await api(`${base}/members`, { method: 'POST', body: formValues(form) });
      form.reset();
      reload();
    });
  };
  const remove = (userId) => run(async () => {
    await api(`${base}/members/${userId}`, { method: 'DELETE' });
    reload();
  });
  const download = () => run(async () => {
    const all = await api(`${base}/export`);
    const url = URL.createObjectURL(new Blob([JSON.stringify(all, null, 2)], { type: 'application/json' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = 'my-business-data.json';
    link.click();
    URL.revokeObjectURL(url);
  });

  if (!data) return <Loading error={loadError} />;
  return (
    <section className="card">
      <h2>{t('team')}</h2>
      <ul className="list">
        {data.map((m) => (
          <li key={m.userId}>
            <span>{m.phone} · {t(m.role)}</span>
            {m.role !== 'OWNER' && <button type="button" className="link" disabled={busy} onClick={() => remove(m.userId)}>{t('remove')}</button>}
          </li>
        ))}
      </ul>
      <form onSubmit={add}>
        <Field label={t('mobile')} name="phone" type="tel" required />
        <Select label={t('role')} name="role" options={[['STAFF', t('STAFF')], ['VIEWER', t('VIEWER')]]} />
        <button disabled={busy}>{t('add')}</button>
      </form>
      <p><button type="button" className="secondary" disabled={busy} onClick={download}>{t('download')}</button></p>
      <Errors message={error} />
    </section>
  );
}

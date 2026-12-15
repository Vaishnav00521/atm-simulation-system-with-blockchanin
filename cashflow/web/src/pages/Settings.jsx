import { useState } from 'react';
import { DatabaseBackup, Landmark, ShieldAlert, UserRound, UsersRound } from 'lucide-react';
import { api, signOut } from '../api';
import { date, t } from '../i18n';
import { Errors, Field, Loading, PageHeader, Select, formValues, useAction, useLoad } from '../ui';
import BusinessForm from './BusinessForm';

const CardHead = ({ title, icon: Icon }) => (
  <div className="card-head">
    <h2>{title}</h2>
    <span className="icon-badge" aria-hidden="true"><Icon /></span>
  </div>
);

export default function Settings({ business, onChanged }) {
  const base = `/api/businesses/${business.id}`;
  const { data, error, reload } = useLoad(base);
  if (!data) return <Loading error={error} />;
  if (data.role !== 'OWNER') {
    return (
      <>
        <PageHeader eyebrow={business.legalName} title={t('settings')} />
        <p className="muted">{t(data.role)}</p>
        <section className="card danger-zone">
          <CardHead title={t('leaveOrDelete')} icon={ShieldAlert} />
          <Leave base={base} onChanged={onChanged} />
        </section>
        <Account />
      </>
    );
  }
  return (
    <>
      <PageHeader eyebrow={business.legalName} title={t('settings')} />
      <div className="grid-2">
        <BusinessForm business={data} onSaved={() => { reload(); onChanged(); }} />
        <div className="stack">
          <Team base={base} />
          <BankLink business={business.id} />
          <YourData base={base} />
        </div>
      </div>
      <section className="card danger-zone" style={{ marginTop: '1rem' }}>
        <CardHead title={t('leaveOrDelete')} icon={ShieldAlert} />
        <Leave base={base} onChanged={onChanged} />
        <DeleteBusiness base={base} onChanged={onChanged} />
      </section>
      <Account />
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

  if (!data) return <Loading error={loadError} rows={2} />;
  return (
    <section className="card">
      <CardHead title={t('team')} icon={UsersRound} />
      <ul className="list">
        {data.map((m) => (
          <li key={m.userId}>
            <span className="numerals">{m.phone} · {t(m.role)}{!m.accepted && ` · ${t('waiting')}`}</span>
            {m.role !== 'OWNER' && <button type="button" className="link" disabled={busy} onClick={() => remove(m.userId)}>{t('remove')}</button>}
          </li>
        ))}
      </ul>
      <form onSubmit={add} className="form-section">
        <div className="field-row">
          <Field label={t('mobile')} name="phone" type="tel" required />
          <Select label={t('role')} name="role" options={[['STAFF', t('STAFF')], ['VIEWER', t('VIEWER')]]} />
        </div>
        <button disabled={busy} className="secondary">{t('add')}</button>
      </form>
      <Errors message={error} />
    </section>
  );
}

/**
 * Where the owner types the code made in the Demo Bank. The bank never sends us a person's
 * login; this one-time code is the only thing that joins the two.
 */
function BankLink({ business }) {
  const path = `/api/v1/businesses/${business}/bank-link`;
  const { data, error: loadError, reload } = useLoad(path);
  const { busy, error, run } = useAction();

  // Not set up on this server: say nothing rather than offer a form that cannot work
  if (!data) return loadError ? null : <Loading rows={2} />;

  const connect = (event) => {
    event.preventDefault();
    const form = event.target;
    run(async () => {
      await api(path, { method: 'POST', body: { code: String(new FormData(form).get('code')).trim().toUpperCase() } });
      form.reset();
      reload();
    });
  };
  const disconnect = () => run(async () => {
    await api(path, { method: 'DELETE' });
    reload();
  });

  return (
    <section className="card" aria-labelledby="bank-link-title">
      <div className="card-head">
        <h2 id="bank-link-title">{t('bankLink')}</h2>
        <span className="icon-badge" aria-hidden="true"><Landmark /></span>
      </div>
      {data.linked ? (
        <>
          <p><span className="badge PAID">{t('bankLinked')}</span></p>
          <p className="muted">
            {t('bankLinkedText')}
            {data.lastEventAt ? ` ${t('bankLastPayment')} ${date(data.lastEventAt)}.` : ` ${t('bankNoPayment')}`}
          </p>
          <button type="button" className="secondary" disabled={busy} onClick={disconnect}>{t('bankDisconnect')}</button>
        </>
      ) : (
        <form onSubmit={connect}>
          <p className="muted">{t('bankLinkText')}</p>
          <Field
            label={t('bankCode')} name="code" required minLength={8} maxLength={8}
            autoComplete="off" autoCapitalize="characters" spellCheck="false"
            hint={t('bankCodeHint')}
          />
          <button disabled={busy}>{t('bankConnect')}</button>
        </form>
      )}
      <Errors message={error} />
    </section>
  );
}

function YourData({ base }) {
  const { busy, error, run } = useAction();
  const download = () => run(async () => {
    const all = await api(`${base}/export`);
    const url = URL.createObjectURL(new Blob([JSON.stringify(all, null, 2)], { type: 'application/json' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = 'my-business-data.json';
    link.click();
    URL.revokeObjectURL(url);
  });
  return (
    <section className="card">
      <CardHead title={t('yourData')} icon={DatabaseBackup} />
      <p className="muted">{t('yourDataText')}</p>
      <button type="button" className="secondary" disabled={busy} onClick={download}>{t('download')}</button>
      <Errors message={error} />
    </section>
  );
}

function Leave({ base, onChanged }) {
  const { busy, error, run } = useAction();
  const leave = () => run(async () => {
    await api(`${base}/membership`, { method: 'DELETE' });
    onChanged();
  });
  return (
    <div>
      <p><button type="button" className="link" disabled={busy} onClick={leave}>{t('leave')}</button></p>
      <Errors message={error} />
    </div>
  );
}

function DeleteBusiness({ base, onChanged }) {
  const { busy, error, run } = useAction();
  const submit = (event) => {
    event.preventDefault();
    const body = formValues(event.target);
    run(async () => {
      await api(base, { method: 'DELETE', body });
      onChanged();
    });
  };
  return (
    <details>
      <summary>{t('deleteBusiness')}</summary>
      <p className="notice">{t('deleteBusinessWarn')}</p>
      <form onSubmit={submit}>
        <Field label={t('businessName2')} name="legalName" required />
        <button disabled={busy} className="danger">{t('deleteBusiness')}</button>
      </form>
      <Errors message={error} />
    </details>
  );
}

function Account() {
  const { busy, error, run } = useAction();
  const [asked, setAsked] = useState(false);
  const remove = () => run(async () => {
    await api('/api/account', { method: 'DELETE' });
    await signOut();
  });
  return (
    <section className="card">
      <CardHead title={t('yourAccount')} icon={UserRound} />
      <button type="button" className="danger" onClick={() => setAsked(true)}>{t('deleteAccount')}</button>
      {asked && (
        <div className="step-in" style={{ marginTop: '1rem' }}>
          <p className="notice">{t('deleteAccountWarn')}</p>
          <button type="button" className="danger" disabled={busy} onClick={remove}>{t('confirmDelete')}</button>
        </div>
      )}
      <Errors message={error} />
    </section>
  );
}

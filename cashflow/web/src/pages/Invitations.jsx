import { MailOpen } from 'lucide-react';
import { api } from '../api';
import { t } from '../i18n';
import { Errors, useAction, useLoad } from '../ui';

/** Businesses someone has asked you into. Nothing of theirs shows until you accept. */
export default function Invitations({ onChanged }) {
  const { data, reload } = useLoad('/api/businesses/invitations');
  const { busy, error, run } = useAction();
  if (!data?.length) return null;
  const answer = (id, accept) => run(async () => {
    if (accept) await api(`/api/businesses/${id}/accept`, { method: 'POST' });
    else await api(`/api/businesses/${id}/membership`, { method: 'DELETE' });
    reload();
    onChanged();
  });
  return (
    <section className="card invitation step-in">
      <div className="card-head">
        <h2>{t('invitations')}</h2>
        <span className="icon-badge" aria-hidden="true"><MailOpen /></span>
      </div>
      <ul className="list">
        {data.map((i) => (
          <li key={i.id}>
            <span>{i.legalName} {t('invitedAs')} {t(i.role)}</span>
            <span className="row">
              <button type="button" disabled={busy} onClick={() => answer(i.id, true)}>{t('accept')}</button>
              <button type="button" className="link" disabled={busy} onClick={() => answer(i.id, false)}>{t('decline')}</button>
            </span>
          </li>
        ))}
      </ul>
      <Errors message={error} />
    </section>
  );
}

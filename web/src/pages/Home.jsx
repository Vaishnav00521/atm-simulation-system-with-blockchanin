import { Link } from 'react-router-dom';
import { money, t } from '../i18n';
import { Loading, useLoad } from '../ui';

export default function Home({ business }) {
  const { data, error } = useLoad(`/api/businesses/${business.id}/dashboard`);
  if (!data) return <Loading error={error} />;
  return (
    <>
      <div className="stats">
        <div className="stat">{t('owed')}<b data-testid="owed">{money(data.owed)}</b></div>
        <div className="stat">{t('overdue')}<b data-testid="overdue">{money(data.overdue)}</b></div>
        <div className="stat">{t('dueWeek')}<b>{money(data.dueWithin7Days)}</b></div>
      </div>

      <section className="card">
        <h2>{t('remindToday')}</h2>
        {data.reminders.length === 0 ? <p className="muted">{t('nothingToSend')}</p> : (
          <ul className="list">
            {data.reminders.map((r) => (
              <li key={r.id}>
                <Link to={`/invoices/${r.id}`}>{r.buyerName} · {r.number}</Link>
                <span>{money(r.balance)}{r.daysOverdue > 0 && <span className="muted"> · {r.daysOverdue} {t('daysLate')}</span>}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <div className="row no-print" style={{ marginBottom: '1rem' }}>
        <Link className="button" to="/invoices/new">{t('newInvoice')}</Link>
        <Link className="button secondary" to="/buyers">{t('addBuyer')}</Link>
      </div>

      <section className="card">
        <h2>{t('ageing')}</h2>
        <ul className="list">
          {Object.entries(data.ageing).map(([bucket, amount]) => <li key={bucket}><span>{t(bucket)}</span><span>{money(amount)}</span></li>)}
        </ul>
      </section>

      {data.topBuyers.length > 0 && (
        <section className="card">
          <h2>{t('topBuyers')}</h2>
          <ul className="list">
            {data.topBuyers.map((b) => <li key={b.buyerName}><span>{b.buyerName}</span><span>{money(b.balance)}</span></li>)}
          </ul>
        </section>
      )}
    </>
  );
}

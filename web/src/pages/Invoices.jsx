import { Link } from 'react-router-dom';
import { date, money, t } from '../i18n';
import { Badge, Loading, useLoad } from '../ui';

export default function Invoices({ business }) {
  const { data, error } = useLoad(`/api/businesses/${business.id}/invoices`);
  if (!data) return <Loading error={error} />;
  return (
    <>
      <h1>{t('invoices')}</h1>
      <p className="row">
        <Link className="button" to="/invoices/new">{t('newInvoice')}</Link>
        <Link className="button secondary" to="/import">{t('importExcel')}</Link>
      </p>
      <section className="card">
        {data.length === 0 ? <p className="muted">{t('noInvoices')}</p> : (
          <ul className="list">
            {data.map((i) => (
              <li key={i.id}>
                <span>
                  <Link to={`/invoices/${i.id}`}>{i.buyerName} · {i.number}</Link>
                  <br /><span className="muted">{t('due')}: {date(i.dueDate)}</span>
                </span>
                <span style={{ textAlign: 'right' }}>{money(i.balance)}<br /><Badge status={i.status} /></span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </>
  );
}
